package com.example.voicenote

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.voicenote.ui.components.AppIcons
import com.example.voicenote.ui.theme.RecordingRed
import com.example.voicenote.ui.theme.SuccessGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun mb(bytes: Long) = "%.2f MB".format(bytes / 1048576.0)

// ---------------- TAB BERKAS ----------------
@Composable
fun FilesTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    val st by RecorderService.state.collectAsStateWithLifecycle()
    val status by TranscribeState.status.collectAsStateWithLifecycle()

    var entries by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var label by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf(0 to 0L) }
    var playing by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    var texts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirm by remember { mutableStateOf<Entry?>(null) }
    var confirmBulk by remember { mutableStateOf(false) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()) }

    fun refresh() {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                Store.flushTemp(ctx)
                Triple(Store.entries(ctx), Store.rootLabel(ctx), Store.tempInfo(ctx))
            }
            entries = r.first
            label = r.second
            temp = r.third
        }
    }

    fun stopPlay() {
        player[0]?.release()
        player[0] = null
        playing = null
    }

    fun togglePlay(e: Entry) {
        val same = playing == e.name
        stopPlay()
        if (same) return
        try {
            val mp = MediaPlayer()
            mp.setDataSource(ctx, e.audio.uri)
            mp.prepare()
            mp.setOnCompletionListener { stopPlay() }
            mp.start()
            player[0] = mp
            playing = e.name
        } catch (ex: Exception) {
            stopPlay()
            toast(ctx, "Tidak bisa memutar: ${ex.message}")
        }
    }

    fun loadText(e: Entry, then: (String) -> Unit) {
        val t = e.transcript ?: return
        scope.launch {
            val s = withContext(Dispatchers.IO) { Store.readText(ctx, t.uri) }
            texts = texts + (e.base to s)
            then(s)
        }
    }

    fun shareText(e: Entry) = loadText(e) { s ->
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, s)
        }
        ctx.startActivity(Intent.createChooser(i, "Kirim teks"))
    }

    fun shareAudio(e: Entry) {
        scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Store.copyToCache(ctx, e.audio.uri, e.name) }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/ogg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(i, "Kirim audio"))
            } catch (ex: Exception) {
                toast(ctx, "Gagal membagikan: ${ex.message}")
            }
        }
    }

    fun copyText(e: Entry) = loadText(e) { s ->
        ctx.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("transkrip", s))
        toast(ctx, "Teks disalin")
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            prefs.treeUri = uri.toString()
            refresh()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    LaunchedEffect(st.recording, status) { refresh() }
    DisposableEffect(Unit) { onDispose { player[0]?.release(); player[0] = null } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Berkas", style = MaterialTheme.typography.headlineMedium)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        "${entries.size} file · ${mb(entries.sumOf { it.size })}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        item {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Lokasi simpan", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { pick.launch(null) }) { Text("Pilih folder") }
                        OutlinedButton(onClick = { prefs.treeUri = null; refresh() }) { Text("Bawaan") }
                    }

                    HorizontalDivider(Modifier.padding(vertical = 12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (Prefs(ctx).effectiveKey.isBlank()) toast(ctx, "Isi API key dulu di Setelan")
                                else Transcriber.enqueue(ctx, all = true)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Transkrip semua", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        OutlinedButton(
                            onClick = { confirmBulk = true },
                            modifier = Modifier.weight(1f)
                        ) { Text("Hapus ber-teks", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }

                    if (temp.first > 0) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    "Temp (rekaman terputus): ${temp.first} file · ${mb(temp.second)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        scope.launch(Dispatchers.IO) { Store.flushTemp(ctx) }
                                        refresh()
                                    }) { Text("Pindahkan temp") }
                                    TextButton(onClick = {
                                        scope.launch(Dispatchers.IO) { Store.clearTemp(ctx) }
                                        refresh()
                                    }) { Text("Hapus temp") }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (entries.isEmpty()) {
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    AppIcons.AudioFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Belum ada rekaman", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Rekaman yang kamu buat akan muncul di sini beserta transkripnya.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(entries, key = { it.name }) { e ->
            val active = st.recording && st.tmpName == e.name
            val s = status[e.name]
            val isPlaying = playing == e.name
            val hasText = e.transcript != null

            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isPlaying) RecordingRed.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (hasText) AppIcons.TextDoc else AppIcons.AudioFile,
                                    contentDescription = null,
                                    tint = if (isPlaying) RecordingRed
                                    else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                e.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${mb(e.size)} · ${dateFmt.format(Date(e.modified))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Status pill
                    val statusLabel = when {
                        active -> "Sedang merekam…"
                        hasText -> "Transkrip tersedia"
                        s != null -> s
                        else -> "Belum ditranskrip"
                    }
                    val statusColor = when {
                        active -> RecordingRed
                        hasText -> SuccessGreen
                        s != null -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = CircleShape,
                        color = statusColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    if (!active) {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { togglePlay(e) }) {
                                Icon(
                                    if (isPlaying) AppIcons.Stop else AppIcons.Play,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPlaying) "Stop" else "Putar")
                            }
                            if (!hasText) {
                                TextButton(onClick = {
                                    if (Prefs(ctx).effectiveKey.isBlank()) toast(ctx, "Isi API key dulu di Setelan")
                                    else {
                                        TranscribeState.set(e.name, "Antre…")
                                        Transcriber.enqueue(ctx, only = e.name)
                                    }
                                }) {
                                    Icon(AppIcons.Sparkle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Transkrip")
                                }
                            } else {
                                TextButton(onClick = {
                                    if (opened == e.base) opened = null
                                    else {
                                        opened = e.base
                                        if (!texts.containsKey(e.base)) loadText(e) {}
                                    }
                                }) {
                                    Text(if (opened == e.base) "Tutup teks" else "Lihat teks")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (hasText) {
                                IconButton(onClick = { copyText(e) }) {
                                    Icon(AppIcons.Copy, contentDescription = "Salin teks", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { shareText(e) }) {
                                    Icon(AppIcons.TextDoc, contentDescription = "Kirim teks", modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { shareAudio(e) }) {
                                Icon(AppIcons.Share, contentDescription = "Kirim audio", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { confirm = e }) {
                                Icon(
                                    AppIcons.Delete,
                                    contentDescription = "Hapus",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = opened == e.base) {
                        val t = texts[e.base]
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            SelectionContainer {
                                Text(
                                    when {
                                        t == null -> "Memuat transkrip…"
                                        t.isBlank() -> "(tidak ada ucapan terdeteksi)"
                                        else -> t
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            icon = { Icon(AppIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Hapus rekaman?") },
            text = { Text("${e.name}\n(audio dan teks transkripnya akan dihapus permanen)") },
            confirmButton = {
                TextButton(onClick = {
                    if (playing == e.name) stopPlay()
                    confirm = null
                    scope.launch { withContext(Dispatchers.IO) { Store.delete(e) }; refresh() }
                }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Batal") } }
        )
    }

    if (confirmBulk) {
        AlertDialog(
            onDismissRequest = { confirmBulk = false },
            icon = { Icon(AppIcons.Delete, contentDescription = null) },
            title = { Text("Hapus audio ber-teks?") },
            text = { Text("Hanya file audio .ogg yang sudah punya transkrip yang dihapus. Teks tetap disimpan.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBulk = false
                    stopPlay()
                    val snapshot = entries
                    scope.launch {
                        val n = withContext(Dispatchers.IO) { Store.deleteTranscribedAudio(snapshot) }
                        toast(ctx, "$n audio dihapus")
                        refresh()
                    }
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { confirmBulk = false }) { Text("Batal") } }
        )
    }
}

// ---------------- TAB PANDUAN (buku manual, per bab) ----------------
private val GUIDE: List<Pair<String, String>> = listOf(
    "Mulai" to """
Voice Note 2 merekam suara langsung ke format Opus (.ogg) yang sangat kecil, lalu mengirimnya ke Gemini untuk diubah jadi teks polos.

LANGKAH CEPAT
1. Ketuk "Ambil API key" (di tab Rekam atau Setelan), buat key di Google AI Studio, salin, lalu kembali ke app. Key tersimpan otomatis. Jika tidak, ketuk "Tempel key".
2. Ketuk "Izinkan semua" (satu tombol untuk mikrofon, notifikasi, dan baterai).
3. Kembali ke tab Rekam, ketuk tombol mikrofon untuk mulai. Ketuk lagi untuk berhenti & simpan.
4. Transkrip muncul otomatis di tab Berkas (butuh internet; jika offline akan menunggu).
""",
    "Izin" to """
Semua izin diminta lewat SATU tombol "Izinkan semua" (tab Rekam atau Setelan):

- Mikrofon: untuk merekam.
- Notifikasi: agar tombol REKAM/STOP di notifikasi muncul (Android 13+).
- Baterai tanpa batasan: agar HP tidak mematikan rekaman panjang saat layar mati.

Jika kamu menolak berkali-kali, Android berhenti menampilkan dialog. Solusi: Setelan > "Info app (HiOS)" > Izin, aktifkan manual.
""",
    "Rekam" to """
TOMBOL
- Tab Rekam: tombol mikrofon besar untuk REKAM / STOP & SIMPAN.
- Notifikasi: saat standby ada tombol "REKAM"; saat merekam berubah jadi "STOP" lengkap dengan stopwatch. Itulah on/off dari notifikasi, tanpa membuka app.
- Tombol notifikasi standby bisa dimatikan di Setelan > Notifikasi.

CARA KERJA
- Rekaman jalan sebagai layanan latar depan + WakeLock sehingga tetap hidup saat layar mati.
- Format: Opus 16 kHz mono, sumber mikrofon VOICE_RECOGNITION (tanpa pemrosesan suara berlebihan, terbaik untuk transkrip).
- Selama merekam file ditulis ke folder temp internal (aman), lalu dipindah ke folder tujuanmu setelah STOP.
- Jika app dimatikan paksa saat merekam, rekaman terakhir tetap bisa dipulihkan otomatis (file Ogg tidak rusak walau terputus).
- Penyimpanan tersisa < 30 MB: rekaman dihentikan & disimpan otomatis.
- Panggilan telepon atau app lain yang memakai mikrofon dapat membisukan rekaman.
""",
    "Transkrip" to """
- Setelah STOP, rekaman masuk antrean transkripsi. Jalan hanya saat ada internet; offline = menunggu, begitu online langsung lanjut.
- Jika jaringan putus atau kena batas kuota (429/5xx), dicoba ulang otomatis dengan jeda yang makin lama (2s, 4s, 8s ... lalu diulang oleh sistem).
- Hasil: file .txt dengan nama sama di folder yang sama; teks polos tanpa ringkasan, markdown, atau timestamp.
- File kecil dikirim langsung (base64); file besar (di atas sekitar 14 MB, kira-kira 90 menit) lewat Gemini File API.
- Model bisa diganti di Setelan (default gemini-3.5-flash-lite). Isi "Bahasa ucapan" jika auto-deteksi salah.
- Jika Gemini menolak format Ogg/Opus, app otomatis mengubahnya ke WAV lalu mengirim ulang (bisa dimatikan di Setelan).
- Privasi: audio dikirim ke server Google untuk diproses. Jangan rekam hal yang tidak boleh keluar dari HP.
- API key tersimpan lokal di HP. Jika APK dibuild dengan GitHub Secret GEMINI_API_KEY, key itu jadi bawaan (anggap APK bersifat pribadi).
""",
    "Berkas" to """
Tab Berkas = pusat manajemen file.

LOKASI SIMPAN
- "Pilih folder": pilih folder mana saja (memori internal / SD card) lewat pemilih sistem. Audio dan teks disimpan di sana.
- "Bawaan": kembali ke folder privat app (Android/data/com.example.voicenote/files/VoiceNotes; terhapus jika app di-uninstall).
- Android 11+ tidak mengizinkan memilih akar penyimpanan atau folder Download secara langsung; buat subfolder dulu (mis. Documents/VoiceNote).
- Mengganti folder tidak memindahkan file lama; file lama tetap di folder sebelumnya.

TEMP
- Temp = rekaman yang belum selesai dipindah (mis. app terputus). Panel temp muncul otomatis di atas daftar jika ada file sisa.

PEMBERSIHAN
- Setelan > Penyimpanan Otomatis: hapus audio setelah transkrip berhasil, atau hapus audio yang sudah punya teks setelah 7/30/90 hari. Teks tidak pernah dihapus otomatis.
- Tombol "Hapus ber-teks" membersihkan sekarang juga.
- Per berkas: Putar, Transkrip, Lihat teks, Salin, Kirim teks, Kirim audio, Hapus.
""",
    "HiOS" to """
HP Tecno (HiOS) agresif mematikan app di latar belakang. Lakukan semua ini sekali:

1. Ketuk "Izinkan semua" > pilih Izinkan pada dialog baterai.
2. Setelan HP > Aplikasi > Voice Note 2 > Penggunaan baterai > pilih "Tanpa batasan".
3. Phone Master / Pengelola Telepon > Manajemen daya (atau Auto-start) > izinkan Voice Note 2 memulai sendiri & berjalan di latar.
4. Buka layar recent apps, tahan kartu Voice Note 2, pilih ikon gembok (kunci) supaya tidak ikut dibersihkan.
5. Matikan penghemat daya / mode ultra hemat saat rekaman panjang.
6. Setelan > Notifikasi: pastikan notifikasi Voice Note 2 diizinkan.

Catatan: Android 14 hanya mengizinkan mulai merekam dari layar app atau dari ketukan tombol notifikasi. Rekaman tidak bisa dimulai otomatis oleh sistem di latar belakang.
""",
    "Tips audio" to """
KUALITAS (untuk transkrip paling akurat)
- Jarak mulut ke mikrofon bawah HP sekitar 15-25 cm, jangan menutup lubang mik dengan jari/casing.
- Hindari angin dan ruangan bergema; ruang kecil dengan benda lunak lebih jernih.
- Bicara jelas dengan kecepatan normal; satu pembicara dalam satu waktu.
- 20 kbps sudah cukup untuk suara. Jika lingkungan berisik atau banyak pembicara, naikkan ke 24-32 kbps di Setelan.

UKURAN (Opus 16 kHz mono)
- 16 kbps: sekitar 7 MB per jam
- 20 kbps: sekitar 9 MB per jam
- 24 kbps: sekitar 11 MB per jam
- 32 kbps: sekitar 14 MB per jam
Sebagai pembanding, WAV 16 kHz mono sekitar 115 MB per jam.

TENTANG GAMBAR DI BAWAH
Gambar ini perbandingan format secara umum (contoh 48 kHz). App ini merekam langsung ke Opus 16 kHz mono, tanpa tahap WAV atau FLAC. Ketuk gambar untuk memperbesar.
""",
    "Masalah" to """
- "API key not valid" / 400: key salah, perbaiki di Setelan lalu ketuk Transkrip lagi.
- 403: key belum punya akses ke Gemini API, atau wilayah/kuota dibatasi.
- 404: nama model salah; samakan dengan nama model di Google AI Studio.
- 429: kuota/limit tercapai; app mengulang sendiri dengan jeda, atau coba lagi nanti.
- Tombol REKAM di notifikasi tidak jalan: buka app sekali, tekan Rekam, dan pastikan izin baterai & auto-start HiOS sudah diatur (bab HiOS).
- Rekaman putus: cek bab HiOS; rekaman terakhir ada di Berkas atau temp.
- Notifikasi tidak muncul: izinkan notifikasi di info aplikasi.
- Tidak bisa memutar: file terlalu pendek (di bawah 1 KB dibuang otomatis) atau terhapus.
- Update APK: pasang APK versi baru langsung di atas yang lama; data dan setelan tetap karena tanda tangan sama.
"""
)

@Composable
fun GuideTab() {
    var idx by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Text(
            "Panduan",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
        )
        ScrollableTabRow(
            selectedTabIndex = idx,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            GUIDE.forEachIndexed { i, (title, _) ->
                Tab(
                    selected = idx == i,
                    onClick = { idx = i },
                    text = { Text(title) }
                )
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text(GUIDE[idx].first, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        GUIDE[idx].second.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (GUIDE[idx].first == "Tips audio") {
                        Spacer(Modifier.height(12.dp))
                        GuideImage()
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideImage() {
    var zoom by rememberSaveable { mutableStateOf(false) }
    val desc = "Perbandingan format: mikrofon, WAV, FLAC, Opus/AAC"
    Image(
        painterResource(R.drawable.guide_audio),
        contentDescription = desc,
        contentScale = ContentScale.FillWidth,
        modifier = Modifier.fillMaxWidth().clickable { zoom = true }
    )
    if (zoom) Dialog(
        onDismissRequest = { zoom = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.horizontalScroll(rememberScrollState()).clickable { zoom = false }) {
            Image(
                painterResource(R.drawable.guide_audio),
                contentDescription = desc,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.width(900.dp)
            )
        }
    }
}
