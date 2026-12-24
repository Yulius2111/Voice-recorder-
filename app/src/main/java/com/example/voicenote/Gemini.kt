package com.example.voicenote

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Base64
import android.util.Base64OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class GeminiException(val code: Int, message: String, val retryable: Boolean) : Exception(message)

class Src(val name: String, val mime: String, val size: Long, val open: () -> InputStream)

object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com"

    /** Base64 menambah ~33%; batas request inline 20 MB -> file mentah maks ~14 MB (+/- 90 menit @20kbps). */
    const val INLINE_LIMIT = 14L * 1024 * 1024

    private fun prompt(lang: String): String {
        var p = "Transcribe the speech in this audio verbatim. " +
            "Output ONLY the plain-text transcription. " +
            "Rules: no summary, no title, no markdown or any formatting, no timestamps, " +
            "no speaker labels, no commentary or notes. " +
            "Keep the original spoken language(s); do not translate. " +
            "Use natural punctuation and a blank line between topics. " +
            "If there is no intelligible speech, output nothing."
        if (lang.isNotBlank()) p += " The speech language is: $lang."
        return p
    }

    // ---------- retry dengan exponential backoff + jitter ----------
    private suspend fun <T> retry(times: Int = 5, block: suspend () -> T): T {
        var wait = 2_000L
        var last: Exception? = null
        for (i in 1..times) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiException) {
                if (!e.retryable) throw e
                last = e
            } catch (e: IOException) {
                last = e
            }
            if (i < times) {
                delay(wait + Random.nextLong(0, 700))
                wait = minOf(wait * 2, 60_000L)
            }
        }
        throw last ?: IllegalStateException("retry gagal")
    }

    /** Transkripsi satu file audio. Lempar GeminiException/IOException jika gagal setelah retry. */
    suspend fun transcribe(ctx: Context, audio: Uri, size: Long, displayName: String, prefs: Prefs): String =
        withContext(Dispatchers.IO) {
            val key = prefs.effectiveKey
            val model = prefs.model
            val lang = prefs.lang
            val ogg = Src(displayName, "audio/ogg", size) {
                ctx.contentResolver.openInputStream(audio) ?: throw IOException("Tidak bisa membuka audio")
            }
            try {
                retry { run(ogg, key, model, lang) }
            } catch (e: GeminiException) {
                val keyProblem = e.message?.contains("API key", ignoreCase = true) == true
                if (e.code == 400 && !keyProblem && prefs.wavFallback) {
                    // Opus-in-Ogg ditolak -> dekode ke WAV lalu kirim ulang lewat File API.
                    val wav = File(ctx.cacheDir, displayName.removeSuffix(".ogg") + ".wav")
                    try {
                        AudioConvert.toWav(ctx, audio, wav)
                        val src = Src(wav.name, "audio/wav", wav.length()) { wav.inputStream() }
                        retry { run(src, key, model, lang) }
                    } finally {
                        wav.delete()
                    }
                } else throw e
            }
        }

    private fun run(src: Src, key: String, model: String, lang: String): String {
        if (src.size <= INLINE_LIMIT) return generateInline(src, key, model, lang)
        val (fileUri, fileName) = uploadFile(src, key)
        try {
            return generateWithFile(fileUri, src.mime, key, model, lang)
        } finally {
            deleteRemote(fileName, key)
        }
    }

    // ---------- HTTP helpers ----------
    private fun conn(url: String, key: String?, method: String = "POST"): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 30_000
        c.readTimeout = 300_000
        if (key != null) c.setRequestProperty("x-goog-api-key", key)
        return c
    }

    private fun body(c: HttpURLConnection): String {
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code in 200..299) return text
        var msg = "HTTP $code"
        try {
            msg = JSONObject(text).getJSONObject("error").optString("message", msg)
        } catch (_: Exception) {}
        throw GeminiException(code, msg, code == 429 || code == 408 || code >= 500)
    }

    // ---------- inline base64 (streaming, hemat RAM) ----------
    private fun generateInline(src: Src, key: String, model: String, lang: String): String {
        val c = conn("$BASE/v1beta/models/$model:generateContent", key)
        try {
            c.doOutput = true
            c.setChunkedStreamingMode(0)
            c.setRequestProperty("Content-Type", "application/json")
            val prefix = "{\"contents\":[{\"parts\":[{\"text\":" + JSONObject.quote(prompt(lang)) +
                "},{\"inline_data\":{\"mime_type\":\"" + src.mime + "\",\"data\":\""
            val suffix = "\"}}]}]}"
            c.outputStream.use { os ->
                os.write(prefix.toByteArray())
                val nonClosing = object : FilterOutputStream(os) {
                    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
                    override fun close() { flush() }
                }
                val b64 = Base64OutputStream(nonClosing, Base64.NO_WRAP)
                src.open().use { it.copyTo(b64) }
                b64.close()
                os.write(suffix.toByteArray())
            }
            return parseText(body(c))
        } finally {
            c.disconnect()
        }
    }

    // ---------- File API (resumable upload) untuk file besar ----------
    private fun uploadFile(src: Src, key: String): Pair<String, String> {
        val start = conn("$BASE/upload/v1beta/files", key)
        val uploadUrl: String
        try {
            start.doOutput = true
            start.setRequestProperty("X-Goog-Upload-Protocol", "resumable")
            start.setRequestProperty("X-Goog-Upload-Command", "start")
            start.setRequestProperty("X-Goog-Upload-Header-Content-Length", src.size.toString())
            start.setRequestProperty("X-Goog-Upload-Header-Content-Type", src.mime)
            start.setRequestProperty("Content-Type", "application/json")
            start.outputStream.use {
                it.write(("{\"file\":{\"display_name\":" + JSONObject.quote(src.name) + "}}").toByteArray())
            }
            body(start)
            uploadUrl = start.getHeaderField("X-Goog-Upload-URL")
                ?: throw GeminiException(0, "Server tidak memberi URL upload", true)
        } finally {
            start.disconnect()
        }

        val up = URL(uploadUrl).openConnection() as HttpURLConnection
        val resp: String
        try {
            up.requestMethod = "POST"
            up.connectTimeout = 30_000
            up.readTimeout = 600_000
            up.doOutput = true
            up.setFixedLengthStreamingMode(src.size)
            up.setRequestProperty("X-Goog-Upload-Offset", "0")
            up.setRequestProperty("X-Goog-Upload-Command", "upload, finalize")
            up.outputStream.use { os -> src.open().use { it.copyTo(os) } }
            resp = body(up)
        } finally {
            up.disconnect()
        }

        val file = JSONObject(resp).getJSONObject("file")
        val name = file.getString("name")
        val uri = file.getString("uri")
        var state = file.optString("state", "ACTIVE")
        var tries = 0
        while (state == "PROCESSING" && tries < 45) {
            Thread.sleep(2000)
            tries++
            val g = conn("$BASE/v1beta/$name", key, "GET")
            try {
                state = JSONObject(body(g)).optString("state", "ACTIVE")
            } finally {
                g.disconnect()
            }
        }
        if (state == "FAILED") throw GeminiException(400, "Gemini gagal memproses file audio", false)
        return uri to name
    }

    private fun generateWithFile(fileUri: String, mime: String, key: String, model: String, lang: String): String {
        val json = "{\"contents\":[{\"parts\":[{\"text\":" + JSONObject.quote(prompt(lang)) +
            "},{\"file_data\":{\"mime_type\":\"" + mime + "\",\"file_uri\":" + JSONObject.quote(fileUri) +
            "}}]}]}"
        val c = conn("$BASE/v1beta/models/$model:generateContent", key)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
            return parseText(body(c))
        } finally {
            c.disconnect()
        }
    }

    private fun deleteRemote(name: String, key: String) {
        try {
            val d = conn("$BASE/v1beta/$name", key, "DELETE")
            d.responseCode
            d.disconnect()
        } catch (_: Exception) {}
    }

    // ---------- parsing ----------
    private fun parseText(json: String): String {
        val o = JSONObject(json)
        val cands = o.optJSONArray("candidates")
        if (cands == null || cands.length() == 0) {
            val reason = o.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw GeminiException(0, "Tidak ada hasil" + if (reason.isNotEmpty()) " ($reason)" else "", false)
        }
        val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
        return clean(sb.toString())
    }

    private fun clean(s: String): String {
        var t = s.trim()
        if (t.startsWith("```")) {
            t = t.removePrefix("```").substringAfter("\n", t).removeSuffix("```")
        }
        return t.trim()
    }
}

/** Dekode Opus/Ogg -> WAV PCM 16-bit (hanya dipakai sebagai cadangan jika Gemini menolak Ogg). */
object AudioConvert {
    fun toWav(ctx: Context, uri: Uri, out: File) {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith("audio/")) { track = i; break }
        }
        if (track < 0) { ex.release(); throw IOException("Tidak ada track audio") }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val raf = RandomAccessFile(out, "rw")
        raf.setLength(0)
        raf.write(ByteArray(44))
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        var total = 0L
        try {
            while (!outDone) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    val b = codec.getOutputBuffer(o)!!
                    val arr = ByteArray(info.size)
                    b.position(info.offset)
                    b.get(arr)
                    raf.write(arr)
                    total += info.size
                    codec.releaseOutputBuffer(o, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt((36 + total).toInt())
            h.put("WAVE".toByteArray()); h.put("fmt ".toByteArray()); h.putInt(16)
            h.putShort(1); h.putShort(ch.toShort()); h.putInt(sr)
            h.putInt(sr * ch * 2); h.putShort((ch * 2).toShort()); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(total.toInt())
            raf.seek(0)
            raf.write(h.array())
        } finally {
            raf.close()
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            ex.release()
        }
    }
}
