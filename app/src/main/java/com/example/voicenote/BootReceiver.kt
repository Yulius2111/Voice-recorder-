package com.example.voicenote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Setelah HP restart / app di-update: tampilkan lagi tombol Rekam & lanjutkan antrean transkrip. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        Notif.showQuick(app)
        val pending = goAsync()
        Thread {
            try {
                Store.flushTemp(app)
                if (Prefs(app).autoTranscribe) Transcriber.enqueue(app)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
