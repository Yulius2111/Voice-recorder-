package com.example.voicenote

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class Entry(
    val audio: DocumentFile,
    val name: String,
    val base: String,
    val size: Long,
    val modified: Long,
    val transcript: DocumentFile?
)

/**
 * Alur file:
 *  1. Saat merekam -> ditulis ke folder TEMP internal app (aman dari korup).
 *  2. Setelah Stop -> dipindah ke folder tujuan (bawaan app atau folder pilihan user via SAF).
 *  3. Transkrip .txt disimpan di folder yang sama dengan audionya.
 */
object Store {
    private fun base(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    fun tmpDir(ctx: Context): File = File(base(ctx), "tmp").apply { mkdirs() }
    fun defaultDir(ctx: Context): File = File(base(ctx), "VoiceNotes").apply { mkdirs() }

    fun root(ctx: Context): DocumentFile {
        val s = Prefs(ctx).treeUri
        if (s != null) {
            try {
                val d = DocumentFile.fromTreeUri(ctx, Uri.parse(s))
                if (d != null && d.exists() && d.canWrite()) return d
            } catch (_: Exception) {}
        }
        return DocumentFile.fromFile(defaultDir(ctx))
    }

    fun usingCustomFolder(ctx: Context): Boolean = root(ctx).uri.scheme == "content"

    fun rootLabel(ctx: Context): String {
        val r = root(ctx)
        return if (r.uri.scheme == "content") {
            val seg = r.uri.lastPathSegment ?: r.uri.toString()
            "Folder pilihan: " + seg.replace(":", "/")
        } else "Folder bawaan app: " + defaultDir(ctx).absolutePath
    }

    /** Dipanggil di thread IO (listing SAF bisa lambat). */
    fun entries(ctx: Context): List<Entry> {
        val named = root(ctx).listFiles().mapNotNull { f -> f.name?.let { it to f } }
        val byName = named.toMap()
        return named.filter { it.first.endsWith(".ogg") }.map { (n, f) ->
            val b = n.removeSuffix(".ogg")
            Entry(f, n, b, f.length(), f.lastModified(), byName["$b.txt"])
        }.sortedByDescending { it.name }
    }

    fun create(ctx: Context, name: String, mime: String): Uri? {
        val r = root(ctx)
        if (r.uri.scheme == "content") {
            r.findFile(name)?.delete()
            return r.createFile(mime, name)?.uri
        }
        val f = File(defaultDir(ctx), name)
        if (f.exists()) f.delete()
        f.createNewFile()
        return Uri.fromFile(f)
    }

    fun writeText(ctx: Context, base: String, text: String): Boolean {
        val uri = create(ctx, "$base.txt", "text/plain") ?: return false
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: return false
        return true
    }

    fun readText(ctx: Context, uri: Uri): String =
        ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""

    /** Pindahkan sisa file temp (termasuk rekaman yang terputus karena app dimatikan sistem). */
    @Synchronized
    fun flushTemp(ctx: Context): Int {
        var moved = 0
        val active = RecorderService.state.value.tmpName
        tmpDir(ctx).listFiles()?.filter { it.extension == "ogg" && it.name != active }?.forEach { f ->
            if (f.length() < 1024) { f.delete(); return@forEach }
            val dest = create(ctx, f.name, "audio/ogg") ?: return@forEach
            try {
                ctx.contentResolver.openOutputStream(dest)?.use { out ->
                    f.inputStream().use { it.copyTo(out) }
                } ?: return@forEach
                f.delete()
                moved++
            } catch (_: Exception) { /* biarkan di temp, coba lagi nanti */ }
        }
        return moved
    }

    fun tempInfo(ctx: Context): Pair<Int, Long> {
        val fs = tmpDir(ctx).listFiles()?.toList() ?: emptyList()
        return fs.size to fs.sumOf { it.length() }
    }

    fun clearTemp(ctx: Context) {
        val active = RecorderService.state.value.tmpName
        tmpDir(ctx).listFiles()?.filter { it.name != active }?.forEach { it.delete() }
    }

    fun delete(e: Entry) {
        e.audio.delete()
        e.transcript?.delete()
    }

    /** Hapus audio (bukan teks) yang sudah ditranskrip. */
    fun deleteTranscribedAudio(entries: List<Entry>): Int {
        var n = 0
        entries.filter { it.transcript != null }.forEach { if (it.audio.delete()) n++ }
        return n
    }

    /** Retensi otomatis: hapus audio yang sudah punya transkrip dan lebih tua dari N hari. */
    fun cleanup(ctx: Context) {
        val days = Prefs(ctx).keepDays
        if (days <= 0) return
        val limit = System.currentTimeMillis() - days * 86_400_000L
        entries(ctx).filter { it.transcript != null && it.modified in 1 until limit }.forEach { it.audio.delete() }
    }

    fun copyToCache(ctx: Context, uri: Uri, name: String): File {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, name)
        ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }
}
