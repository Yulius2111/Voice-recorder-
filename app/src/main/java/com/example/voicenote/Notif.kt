package com.example.voicenote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object Notif {
    const val CH_REC = "rec"
    const val CH_QUICK = "quick"
    const val CH_ALERT = "alert"
    const val ID_REC = 42
    const val ID_QUICK = 43
    const val ID_ALERT = 44

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REC, "Sedang merekam", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_QUICK, "Tombol cepat Rekam", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Peringatan", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(ctx: Context) =
        PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), FLAGS)

    /** Notifikasi saat merekam: stopwatch jalan sendiri + tombol Stop. */
    fun recording(ctx: Context, startWall: Long, saving: Boolean): Notification {
        val b = NotificationCompat.Builder(ctx, CH_REC)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (saving) {
            b.setContentTitle("Menyimpan rekaman\u2026")
        } else {
            val stop = PendingIntent.getService(
                ctx, 1,
                Intent(ctx, RecorderService::class.java).setAction(RecorderService.ACTION_STOP), FLAGS
            )
            b.setContentTitle("Merekam\u2026")
                .setContentText("Tekan Stop untuk menyimpan")
                .setUsesChronometer(true)
                .setWhen(startWall)
                .addAction(0, "\u25A0  STOP", stop)
        }
        return b.build()
    }

    /** Notifikasi standby dengan tombol Rekam (saat tidak merekam). */
    fun showQuick(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!Prefs(ctx).quickNotif) { nm.cancel(ID_QUICK); return }
        if (RecorderService.state.value.recording) return
        if (!nm.areNotificationsEnabled()) return
        channels(ctx)
        val start = PendingIntent.getForegroundService(
            ctx, 10,
            Intent(ctx, RecorderService::class.java).setAction(RecorderService.ACTION_START), FLAGS
        )
        val n = NotificationCompat.Builder(ctx, CH_QUICK)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Note 2 siap")
            .setContentText("Ketuk REKAM untuk mulai")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .addAction(0, "\u25CF  REKAM", start)
            .build()
        nm.notify(ID_QUICK, n)
    }

    fun hideQuick(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_QUICK)
    }

    fun alert(ctx: Context, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Voice Note 2")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        nm.notify(ID_ALERT, n)
    }
}
