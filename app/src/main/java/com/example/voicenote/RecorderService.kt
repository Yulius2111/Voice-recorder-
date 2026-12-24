package com.example.voicenote

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class RecState(
    val recording: Boolean = false,
    val elapsedSec: Long = 0,
    val tmpName: String? = null
)

fun formatElapsed(sec: Long): String =
    "%02d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)

class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.example.voicenote.START"
        const val ACTION_STOP = "com.example.voicenote.STOP"
        private const val WAKELOCK_MS = 3 * 60 * 60 * 1000L
        private const val MIN_FREE = 30L * 1024 * 1024

        private val _state = MutableStateFlow(RecState())
        val state: StateFlow<RecState> = _state
    }

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var recorder: MediaRecorder? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var startedElapsed = 0L
    private var startedWall = 0L
    private var ticks = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopAndSave()
            else -> startRecording()
        }
        // Rekaman yang terputus karena sistem membunuh app akan dipulihkan dari folder temp.
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (_state.value.recording) return
        Notif.channels(this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Notif.alert(this, "Izin mikrofon belum diberikan. Buka app lalu tekan \"Izinkan semua\".")
            stopSelf(); return
        }
        startedWall = System.currentTimeMillis()
        try {
            ServiceCompat.startForeground(
                this, Notif.ID_REC, Notif.recording(this, startedWall, false),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            )
        } catch (e: Exception) {
            Notif.alert(this, "Android menolak mulai merekam dari latar belakang. Buka app lalu tekan Rekam.")
            stopSelf(); return
        }
        Notif.hideQuick(this)
        acquireWakeLock()

        val name = "VN_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".ogg"
        val f = File(Store.tmpDir(this), name)
        if (!startRecorder(f)) {
            f.delete()
            Notif.alert(this, "Gagal memulai mikrofon (mungkin sedang dipakai app lain / panggilan).")
            finishService()
            return
        }
        startedElapsed = SystemClock.elapsedRealtime()
        ticks = 0
        _state.value = RecState(true, 0, name)
        handler.postDelayed(tick, 1000)
    }

    @Suppress("DEPRECATION")
    private fun startRecorder(f: File): Boolean {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(Prefs(this).bitrate)
            r.setOutputFile(f.absolutePath)
            r.setOnErrorListener { _, _, _ ->
                handler.post { if (_state.value.recording) stopAndSave() }
            }
            r.prepare()
            r.start()
            recorder = r
            true
        } catch (e: Exception) {
            try { r.release() } catch (_: Exception) {}
            false
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!_state.value.recording) return
            ticks++
            val el = (SystemClock.elapsedRealtime() - startedElapsed) / 1000
            _state.value = _state.value.copy(elapsedSec = el)
            if (ticks % 30 == 0L && Store.tmpDir(this@RecorderService).usableSpace < MIN_FREE) {
                Notif.alert(this@RecorderService, "Penyimpanan hampir penuh - rekaman dihentikan & disimpan.")
                stopAndSave(); return
            }
            if (ticks % 3600 == 0L) acquireWakeLock()
            handler.postDelayed(this, 1000)
        }
    }

    private fun stopAndSave() {
        if (!_state.value.recording) { finishService(); return }
        handler.removeCallbacks(tick)
        stopRecorder()
        _state.value = RecState()  // tmpName null -> file temp boleh dipindah
        getSystemService(NotificationManager::class.java)
            .notify(Notif.ID_REC, Notif.recording(this, startedWall, true))
        val app = applicationContext
        io.execute {
            try {
                Store.flushTemp(app)
                Store.cleanup(app)
            } catch (_: Exception) {}
            handler.post {
                if (Prefs(app).autoTranscribe) Transcriber.enqueue(app)
                finishService()
            }
        }
    }

    private fun finishService() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        Notif.showQuick(this)
        stopSelf()
    }

    private fun stopRecorder() {
        val r = recorder ?: return
        recorder = null
        try { r.stop() } catch (_: RuntimeException) { /* terlalu pendek */ }
        try { r.release() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        stopRecorder()
        releaseWakeLock()
        _state.value = RecState()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceNote2::rec")
            .apply { setReferenceCounted(false) }
        wakeLock = wl
        wl.acquire(WAKELOCK_MS)
    }

    private fun releaseWakeLock() {
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wakeLock = null
    }
}
