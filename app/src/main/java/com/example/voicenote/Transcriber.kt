package com.example.voicenote

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Status transkrip per file (di memori) untuk ditampilkan di tab Berkas. */
object TranscribeState {
    private val _status = MutableStateFlow<Map<String, String>>(emptyMap())
    val status: StateFlow<Map<String, String>> = _status

    /** File yang gagal permanen (mis. API key salah) tidak diulang otomatis sampai user menekan Transkrip. */
    val failedPerm: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    fun set(name: String, msg: String) { _status.value = _status.value + (name to msg) }
    fun clear(name: String) { _status.value = _status.value - name }
}

object Transcriber {
    /**
     * Antrekan transkripsi. Jalan hanya saat ada internet; jika offline akan menunggu,
     * jika gagal sementara (jaringan/limit) diulang dengan backoff eksponensial.
     */
    fun enqueue(ctx: Context, only: String? = null, all: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<TranscribeWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf("only" to only, "all" to all))
            .build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniqueWork("transcribe", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
}

class TranscribeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val prefs = Prefs(app)
        if (prefs.effectiveKey.isBlank()) return@withContext Result.failure()

        Store.flushTemp(app)
        val only = inputData.getString("only")
        val all = inputData.getBoolean("all", false)
        if (only != null) TranscribeState.failedPerm.remove(only)
        if (all) TranscribeState.failedPerm.clear()

        val pending = Store.entries(app).filter { it.transcript == null }
        val targets = when {
            only != null -> pending.filter { it.name == only }
            all -> pending
            prefs.autoTranscribe -> pending.filter { it.name !in TranscribeState.failedPerm }
            else -> emptyList()
        }

        var again = false
        for (e in targets) {
            TranscribeState.set(e.name, "Mengirim ke Gemini\u2026")
            try {
                val text = Gemini.transcribe(app, e.audio.uri, e.size, e.name, prefs)
                if (Store.writeText(app, e.base, text)) {
                    TranscribeState.clear(e.name)
                    if (prefs.deleteAudioAfter) e.audio.delete()
                } else {
                    TranscribeState.set(e.name, "Gagal menyimpan teks ke folder")
                }
            } catch (ex: CancellationException) {
                TranscribeState.clear(e.name)
                throw ex
            } catch (ex: GeminiException) {
                if (ex.retryable) {
                    again = true
                    TranscribeState.set(e.name, "Menunggu (${ex.message}) \u2013 diulang otomatis")
                } else {
                    TranscribeState.failedPerm.add(e.name)
                    TranscribeState.set(e.name, "Gagal: ${ex.message}")
                }
            } catch (ex: IOException) {
                again = true
                TranscribeState.set(e.name, "Menunggu jaringan \u2013 diulang otomatis")
            } catch (ex: Exception) {
                TranscribeState.failedPerm.add(e.name)
                TranscribeState.set(e.name, "Gagal: ${ex.message}")
            }
        }
        Store.cleanup(app)
        if (again) Result.retry() else Result.success()
    }
}
