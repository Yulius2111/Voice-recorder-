package com.example.voicenote

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// AQ. = auth key (format baru), AIza = format lama.
private val KEY_PATTERN = Regex("""AQ\.[A-Za-z0-9_\-]{20,}|AIza[A-Za-z0-9_\-]{35}""")

private fun clipboardKey(ctx: Context): String? {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx) ?: return null
    return KEY_PATTERN.find(text)?.value
}

/** Tombol "Ambil key" + "Tempel key". Sepulang dari AI Studio, key di clipboard disimpan otomatis. */
@Composable
fun KeySetupButtons(onSaved: (String) -> Unit) {
    val ctx = LocalContext.current
    val focused = LocalWindowInfo.current.isWindowFocused
    var waiting by rememberSaveable { mutableStateOf(false) }

    fun save(key: String) {
        val prefs = Prefs(ctx)
        prefs.apiKey = key
        waiting = false
        Toast.makeText(ctx, "API key tersimpan", Toast.LENGTH_SHORT).show()
        if (prefs.autoTranscribe) Transcriber.enqueue(ctx)
        onSaved(key)
    }

    // Android hanya mengizinkan baca clipboard saat jendela app sedang fokus.
    LaunchedEffect(focused) {
        if (focused && waiting) clipboardKey(ctx)?.let { if (it != Prefs(ctx).apiKey) save(it) }
    }

    Row {
        Button(onClick = {
            waiting = true
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            } catch (_: Exception) {
                Toast.makeText(ctx, "Tidak ada browser", Toast.LENGTH_SHORT).show()
            }
        }) { Text("Ambil API key") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = {
            val key = clipboardKey(ctx)
            if (key != null) save(key)
            else Toast.makeText(ctx, "Clipboard tidak berisi API key", Toast.LENGTH_SHORT).show()
        }) { Text("Tempel key") }
    }
}
