package com.example.voicenote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.voicenote.ui.components.AppIcons
import com.example.voicenote.ui.theme.RecordingRed
import com.example.voicenote.ui.theme.SuccessGreen
import com.example.voicenote.ui.theme.VoiceNote2Theme
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoiceNote2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Root()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = applicationContext
        Notif.showQuick(app)
        Thread {
            Store.flushTemp(app)
            Store.cleanup(app)
        }.start()
        if (Prefs(app).autoTranscribe) Transcriber.enqueue(app)
    }
}

// ---------------- helper izin & kontrol ----------------
fun hasMic(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

fun hasNotif(ctx: Context) =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

fun ignoringBattery(ctx: Context) =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

fun startRec(ctx: Context) {
    ContextCompat.startForegroundService(
        ctx, Intent(ctx, RecorderService::class.java).setAction(RecorderService.ACTION_START)
    )
}

fun stopRec(ctx: Context) {
    ctx.startService(Intent(ctx, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

/** SATU tombol untuk semua izin: mikrofon + notifikasi -> lalu bebas-baterai. */
@Composable
fun rememberGrantAll(onDone: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { done() }

    fun askBattery() {
        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        try {
            battery.launch(i)
        } catch (_: Exception) {
            try {
                battery.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) { done() }
        }
    }

    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!ignoringBattery(ctx)) askBattery() else done()
    }
    return {
        val need = buildList {
            if (!hasMic(ctx)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && !hasNotif(ctx)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) runtime.launch(need.toTypedArray())
        else if (!ignoringBattery(ctx)) askBattery()
        else done()
    }
}

private data class NavDest(val label: String, val icon: ImageVector)

// ---------------- root + tab bawah ----------------
@Composable
fun Root() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val destinations = remember {
        listOf(
            NavDest("Rekam", AppIcons.Mic),
            NavDest("Berkas", AppIcons.Folder),
            NavDest("Setelan", AppIcons.Settings),
            NavDest("Panduan", AppIcons.Book)
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp
            ) {
                destinations.forEachIndexed { i, dest ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { pad ->
        AnimatedContent(
            targetState = tab,
            modifier = Modifier
                .padding(pad)
                .fillMaxSize(),
            transitionSpec = {
                fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(140))
            },
            label = "TabContent"
        ) { currentTab ->
            when (currentTab) {
                0 -> RecordTab(onOpenSettings = { tab = 2 })
                1 -> FilesTab()
                2 -> SettingsTab()
                else -> GuideTab()
            }
        }
    }
}

@Composable
fun SettingsGroupCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
fun SwitchRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RecordingVisualizer(recording: Boolean) {
    val transition = rememberInfiniteTransition(label = "Visualizer")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )
    val barCount = 19
    Row(
        modifier = Modifier
            .height(40.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until barCount) {
            val centerDist = 1f - (kotlin.math.abs(i - barCount / 2f) / (barCount / 2f))
            val fraction = if (recording) {
                val wave = (sin(phase + i * 0.55f) + 1f) / 2f
                0.22f + wave * 0.78f * (0.4f + 0.6f * centerDist)
            } else {
                0.16f + 0.08f * centerDist
            }
            val heightDp = (36f * fraction).dp
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(heightDp)
                    .clip(CircleShape)
                    .background(
                        if (recording) RecordingRed.copy(alpha = 0.55f + 0.45f * centerDist)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
            )
        }
    }
}

// ---------------- TAB REKAM ----------------
@Composable
fun RecordTab(onOpenSettings: () -> Unit = {}) {
    val ctx = LocalContext.current
    val st by RecorderService.state.collectAsStateWithLifecycle()
    val status by TranscribeState.status.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    var pendingStart by remember { mutableStateOf(false) }
    val grantAll = rememberGrantAll {
        tick++
        Notif.showQuick(ctx)
        if (pendingStart && hasMic(ctx)) { pendingStart = false; startRec(ctx) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val allOk = remember(tick) { hasMic(ctx) && hasNotif(ctx) && ignoringBattery(ctx) }
    val hasKey = remember(tick) { Prefs(ctx).effectiveKey.isNotBlank() }
    val bitrateKbps = remember(tick) { Prefs(ctx).bitrate / 1000 }

    val pulse = rememberInfiniteTransition(label = "Pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RingScale"
    )
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RingAlpha"
    )

    val btnColor by animateColorAsState(
        targetValue = if (st.recording) RecordingRed else MaterialTheme.colorScheme.primary,
        animationSpec = tween(250),
        label = "BtnColor"
    )
    val btnCorner by animateDpAsState(
        targetValue = if (st.recording) 28.dp else 56.dp,
        animationSpec = tween(250),
        label = "BtnCorner"
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    "Voice Note 2",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "Perekam & transkrip AI",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    "Opus · $bitrateKbps kbps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(36.dp))

        // Status pill
        Surface(
            shape = CircleShape,
            color = if (st.recording) RecordingRed.copy(alpha = 0.14f)
            else MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (st.recording) RecordingRed
                            else SuccessGreen
                        )
                        .alpha(if (st.recording) 0.55f + 0.45f * (1f - ringAlpha / 0.42f) else 1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (st.recording) "Merekam · 16 kHz mono" else "Siap merekam",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (st.recording) RecordingRed else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Stopwatch
        Text(
            formatElapsed(st.elapsedSec),
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(20.dp))

        // Audio bars
        RecordingVisualizer(recording = st.recording)

        Spacer(Modifier.height(28.dp))

        // Primary Record/Stop morphing button with pulse halo
        Box(
            modifier = Modifier.size(168.dp),
            contentAlignment = Alignment.Center
        ) {
            if (st.recording) {
                Box(
                    Modifier
                        .size(112.dp)
                        .scale(ringScale)
                        .clip(CircleShape)
                        .background(RecordingRed.copy(alpha = ringAlpha))
                )
            } else {
                Box(
                    Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                )
            }
            Surface(
                modifier = Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(btnCorner))
                    .clickable {
                        when {
                            st.recording -> stopRec(ctx)
                            !hasMic(ctx) -> { pendingStart = true; grantAll() }
                            else -> startRec(ctx)
                        }
                    },
                shape = RoundedCornerShape(btnCorner),
                color = btnColor,
                shadowElevation = 6.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (st.recording) AppIcons.Stop else AppIcons.Mic,
                        contentDescription = if (st.recording) "Stop dan simpan" else "Mulai rekam",
                        tint = Color.White,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (st.recording) "Ketuk untuk berhenti & simpan" else "Ketuk mikrofon untuk mulai merekam",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(28.dp))

        // Permission banner
        AnimatedVisibility(visible = !allOk) {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Izin belum lengkap",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Aktifkan mikrofon, notifikasi, dan baterai tanpa batasan agar rekaman panjang aman.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { grantAll() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) { Text("Izinkan semua") }
                }
            }
        }

        // Missing Gemini API key banner
        AnimatedVisibility(visible = !hasKey) {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "API key Gemini belum diisi",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Rekaman tetap tersimpan dan akan ditranskrip otomatis setelah key diisi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.height(8.dp))
                    KeySetupButtons { tick++ }
                }
            }
        }

        // Transcription status card
        AnimatedVisibility(visible = status.isNotEmpty()) {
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
                            AppIcons.Sparkle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Antrean transkripsi (${status.size})",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (status.values.any { it.contains("Mengirim") }) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    status.entries.forEachIndexed { idx, (name, msg) ->
                        if (idx > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) AppIcons.CheckCircle else AppIcons.ErrorCircle,
            contentDescription = null,
            tint = if (granted) SuccessGreen else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            if (granted) "Aktif" else "Belum",
            style = MaterialTheme.typography.labelMedium,
            color = if (granted) SuccessGreen else MaterialTheme.colorScheme.error
        )
    }
}

// ---------------- TAB SETELAN ----------------
@Composable
fun SettingsTab() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    val grantAll = rememberGrantAll { tick++; Notif.showQuick(ctx) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }

    var key by remember { mutableStateOf(prefs.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(prefs.model) }
    var lang by remember { mutableStateOf(prefs.lang) }
    var auto by remember { mutableStateOf(prefs.autoTranscribe) }
    var wav by remember { mutableStateOf(prefs.wavFallback) }
    var bitrate by remember { mutableStateOf(prefs.bitrate) }
    var quick by remember { mutableStateOf(prefs.quickNotif) }
    var delAudio by remember { mutableStateOf(prefs.deleteAudioAfter) }
    var keepDays by remember { mutableStateOf(prefs.keepDays) }

    val mic = remember(tick) { hasMic(ctx) }
    val notif = remember(tick) { hasNotif(ctx) }
    val batt = remember(tick) { ignoringBattery(ctx) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            "Setelan",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )

        SettingsGroupCard("Izin Aplikasi", AppIcons.Shield) {
            PermissionStatusRow("Mikrofon", mic)
            PermissionStatusRow("Notifikasi", notif)
            PermissionStatusRow("Baterai tanpa batasan", batt)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { grantAll() }) { Text("Izinkan semua") }
                OutlinedButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    )
                }) { Text("Info app (HiOS)") }
            }
        }

        SettingsGroupCard("Transkripsi Gemini", AppIcons.Sparkle) {
            KeySetupButtons { key = it }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; prefs.apiKey = it },
                label = { Text("API key Gemini") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) AppIcons.VisibilityOff else AppIcons.Visibility,
                            contentDescription = if (showKey) "Sembunyikan key" else "Tampilkan key"
                        )
                    }
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; prefs.model = it },
                label = { Text("Model (default ${Prefs.DEFAULT_MODEL})") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = lang,
                onValueChange = { lang = it; prefs.lang = it },
                label = { Text("Bahasa ucapan (kosong = otomatis)") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            SwitchRow(
                label = "Transkrip otomatis",
                subtitle = "Masuk antrean saat offline, lanjut otomatis saat online",
                checked = auto
            ) {
                auto = it; prefs.autoTranscribe = it
                if (it) Transcriber.enqueue(ctx)
            }
            HorizontalDivider(Modifier.padding(vertical = 2.dp))
            SwitchRow(
                label = "Cadangan WAV",
                subtitle = "Kirim ulang sebagai WAV jika Gemini menolak Ogg",
                checked = wav
            ) { wav = it; prefs.wavFallback = it }
        }

        SettingsGroupCard("Kualitas Rekaman", AppIcons.Mic) {
            Text(
                "Bitrate Opus (16 kHz mono)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(16000, 20000, 24000, 32000).forEach { b ->
                    FilterChip(
                        selected = bitrate == b,
                        onClick = { bitrate = b; prefs.bitrate = b },
                        label = { Text("${b / 1000} kbps") }
                    )
                }
            }
            val mbPerHour = when (bitrate) {
                16000 -> "~7 MB/jam"
                20000 -> "~9 MB/jam"
                24000 -> "~11 MB/jam"
                else -> "~14 MB/jam"
            }
            Text(
                "Estimasi ukuran: $mbPerHour",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        SettingsGroupCard("Notifikasi", AppIcons.Notifications) {
            SwitchRow(
                label = "Tombol Rekam/Stop di notifikasi",
                subtitle = "Mulai atau hentikan rekaman tanpa membuka aplikasi",
                checked = quick
            ) {
                quick = it; prefs.quickNotif = it
                if (it) Notif.showQuick(ctx) else Notif.hideQuick(ctx)
            }
        }

        SettingsGroupCard("Penyimpanan Otomatis", AppIcons.Storage) {
            SwitchRow(
                label = "Hapus audio setelah transkrip",
                subtitle = "File teks .txt tetap disimpan",
                checked = delAudio
            ) { delAudio = it; prefs.deleteAudioAfter = it }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text(
                "Hapus audio lama yang sudah ada transkripnya:",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Mati", 7 to "7 hr", 30 to "30 hr", 90 to "90 hr").forEach { (d, l) ->
                    FilterChip(
                        selected = keepDays == d,
                        onClick = { keepDays = d; prefs.keepDays = d },
                        label = { Text(l) }
                    )
                }
            }
            Text(
                "Folder tujuan & temp diatur di tab Berkas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "Voice Note 2 · v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        )
    }
}
