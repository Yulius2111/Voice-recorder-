package com.example.voicenote

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("vn", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("key", "") ?: ""
        set(v) { sp.edit().putString("key", v.trim()).apply() }

    /** Key yang dipakai: isian user, atau key bawaan dari GitHub Secret (jika ada). */
    val effectiveKey: String get() = apiKey.ifBlank { BuildConfig.GEMINI_KEY }

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL)
            ?.takeUnless { it.isBlank() || it == "gemini-2.5-flash" } ?: DEFAULT_MODEL
        set(v) { sp.edit().putString("model", v.trim()).apply() }

    /** Petunjuk bahasa ucapan, kosong = otomatis. */
    var lang: String
        get() = sp.getString("lang", "") ?: ""
        set(v) { sp.edit().putString("lang", v.trim()).apply() }

    var treeUri: String?
        get() = sp.getString("tree", null)
        set(v) { sp.edit().putString("tree", v).apply() }

    var autoTranscribe: Boolean
        get() = sp.getBoolean("auto", true)
        set(v) { sp.edit().putBoolean("auto", v).apply() }

    var deleteAudioAfter: Boolean
        get() = sp.getBoolean("delAudio", false)
        set(v) { sp.edit().putBoolean("delAudio", v).apply() }

    /** Hapus audio yang SUDAH punya transkrip setelah N hari. 0 = mati. */
    var keepDays: Int
        get() = sp.getInt("keepDays", 0)
        set(v) { sp.edit().putInt("keepDays", v).apply() }

    var bitrate: Int
        get() = sp.getInt("bitrate", 20000)
        set(v) { sp.edit().putInt("bitrate", v).apply() }

    var quickNotif: Boolean
        get() = sp.getBoolean("quick", true)
        set(v) { sp.edit().putBoolean("quick", v).apply() }

    /** Jika Gemini menolak Opus-in-Ogg, otomatis kirim ulang sebagai WAV. */
    var wavFallback: Boolean
        get() = sp.getBoolean("wav", true)
        set(v) { sp.edit().putBoolean("wav", v).apply() }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    }
}
