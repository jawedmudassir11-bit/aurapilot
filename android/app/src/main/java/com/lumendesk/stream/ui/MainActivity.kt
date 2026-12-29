package com.lumendesk.stream.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lumendesk.stream.BuildConfig
import com.lumendesk.stream.R
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.KeyHealth
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.data.StreamSettings
import com.lumendesk.stream.gaming.GameProfiles
import com.lumendesk.stream.gaming.ShizukuHelper
import com.lumendesk.stream.gaming.UniversalGameEngine
import com.lumendesk.stream.security.CostAndScopeEngine
import com.lumendesk.stream.security.PermissionScope
import com.lumendesk.stream.security.SafetyGateAndTimeline
import com.lumendesk.stream.privacy.BankDiagnostics
import com.lumendesk.stream.privacy.BankSafeManager
import com.lumendesk.stream.privacy.SecureAccessibilityToggle
import com.lumendesk.stream.notifications.LumenNotificationService
import com.lumendesk.stream.service.StreamForegroundService
import com.lumendesk.stream.update.AppUpdater
import com.lumendesk.stream.update.UpdateInfo
import com.lumendesk.stream.voice.WakeWordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Apple-style Liquid Glass Obsidian Palette (matches LumenDesk logo exactly)
private val Obsidian = Color(0xFF121620)
private val GlassTintTop = Color(0x1CFFFFFF)
private val GlassTintBot = Color(0x07FFFFFF)
private val SpecularRim = Brush.linearGradient(listOf(Color(0x5AFFFFFF), Color(0x2889C9F8), Color(0x10FFFFFF)))
private val DeepBg = Color(0xAA0C1018)
private val Hairline = Color(0x2E89C9F8)
private val Sky = Color(0xFF89C9F8)
private val Blue = Color(0xFF1894F5)
private val Indigo = Color(0xFF3861E8)
private val Cyan = Color(0xFF21D8F7)
private val DangerRed = Color(0xFFD9384E)
private val LumenGrad = Brush.linearGradient(listOf(Indigo, Blue, Cyan))

private fun Modifier.liquidGlass(radius: Dp = 24.dp): Modifier = this
    .clip(RoundedCornerShape(radius))
    .background(Brush.verticalGradient(listOf(GlassTintTop, GlassTintBot)))
    .border(0.9.dp, SpecularRim, RoundedCornerShape(radius))

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_WAKE_TRIGGER = "wake_trigger"
        const val EXTRA_DRIVING_TRIGGER = "driving_trigger"
    }

    private var wakeTriggerState = mutableStateOf(false)
    private var drivingTriggerState = mutableStateOf(false)

    private fun inspectLaunchIntent(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra(EXTRA_WAKE_TRIGGER, false)) wakeTriggerState.value = true
        val isDrivingDeepLink = i.data?.scheme == "lumendesk" && i.data?.host == "mode" && i.data?.path?.contains("driving") == true
        val isAssist = i.action == Intent.ACTION_ASSIST || i.action == Intent.ACTION_VOICE_COMMAND
        if (i.getBooleanExtra(EXTRA_DRIVING_TRIGGER, false) || isDrivingDeepLink || isAssist) {
            drivingTriggerState.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Crash guard: save last uncaught stack trace locally so any crash is instantly diagnosable!
        val crashFile = java.io.File(filesDir, "last_crash.txt")
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, ex ->
            try {
                crashFile.writeText("${java.util.Date()}\n${ex.stackTraceToString().take(1800)}")
            } catch (_: Throwable) {}
            prevHandler?.uncaughtException(thread, ex)
        }
        refreshPermissions(this)
        if (crashFile.exists()) {
            val summary = try { crashFile.readText().lines().take(3).joinToString(" · ") } catch (_: Throwable) { "Previous crash logged." }
            StreamState.addMessage(MsgRole.ERROR, "Recovered from crash: $summary")
            try { crashFile.delete() } catch (_: Throwable) {}
        }
        inspectLaunchIntent(intent)
        setContent {
            LumenDeskStreamApp(
                wakeTriggered = wakeTriggerState.value,
                drivingTriggered = drivingTriggerState.value,
                onWakeHandled = { wakeTriggerState.value = false },
                onDrivingHandled = { drivingTriggerState.value = false },
                onStartCapture = { serviceIntent -> startServiceSafe(serviceIntent) }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        inspectLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions(this)
    }

    private fun startServiceSafe(serviceIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
        else startService(serviceIntent)
    }
}

private fun refreshPermissions(context: Context) {
    val overlay = Settings.canDrawOverlays(context)
    val a11y = LumenAccessibilityService.isConnected()
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    val bright = Settings.System.canWrite(context)
    val notifAcc = LumenNotificationService.isConnected()
    val callOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
    StreamState.update {
        it.copy(
            isOverlayReady = overlay,
            isAccessibilityReady = a11y,
            isMicReady = mic,
            isNotificationReady = notif,
            isBrightnessReady = bright,
            isNotifAccessReady = notifAcc,
            isCallReady = callOk
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LumenDeskStreamApp(
    wakeTriggered: Boolean,
    drivingTriggered: Boolean,
    onWakeHandled: () -> Unit,
    onDrivingHandled: () -> Unit,
    onStartCapture: (Intent) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SettingsStore(ctx) }
    var settings by remember { mutableStateOf(store.load()) }
    var quickKey by remember { mutableStateOf("") }
    var chatInput by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var keyRefreshTick by remember { mutableStateOf(0) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateProgress by remember { mutableStateOf(-1) }
    var updateStatus by remember { mutableStateOf("") }
    val ui by StreamState.state.collectAsState()
    val listState = rememberLazyListState()

    val saveSettings: (StreamSettings) -> Unit = { next ->
        settings = next
        store.save(next)
        StreamForegroundService.applyLiveAudio(
            next.assistantVolume,
            next.loudnessBoost,
            next.echoGuardEnabled,
            next.hardwareAecMode,
            next.allowVoiceInterrupt
        )
        keyRefreshTick++
    }

    val mediaProjLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            onStartCapture(
                Intent(ctx, StreamForegroundService::class.java).apply {
                    action = StreamForegroundService.ACTION_START
                    putExtra(StreamForegroundService.EXTRA_RESULT_CODE, res.resultCode)
                    putExtra(StreamForegroundService.EXTRA_RESULT_DATA, res.data)
                }
            )
        } else {
            StreamState.addMessage(MsgRole.ERROR, "Screen capture consent cancelled.")
        }
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissions(ctx)
        if (settings.wakeWordEnabled && ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            WakeWordService.start(ctx)
        }
    }

    val startStream: () -> Unit = {
        val pasted = ApiKeyPool.parseBulkKeys(quickKey)
        if (pasted.isNotEmpty()) {
            saveSettings(settings.copy(apiKeys = (settings.apiKeys + pasted).distinct()))
            quickKey = ""
        }
        if (ApiKeyPool.size() == 0) {
            StreamState.addMessage(MsgRole.ERROR, "Add at least one Google AI Studio API key first.")
        } else {
            val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    val startDriving: () -> Unit = {
        val pasted = ApiKeyPool.parseBulkKeys(quickKey)
        if (pasted.isNotEmpty()) {
            saveSettings(settings.copy(apiKeys = (settings.apiKeys + pasted).distinct()))
            quickKey = ""
        }
        if (ApiKeyPool.size() == 0) {
            StreamState.addMessage(MsgRole.ERROR, "Add at least one Google AI Studio API key first.")
        } else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runtimePermLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE))
        } else {
            StreamForegroundService.startDriving(ctx)
        }
    }

    // Check in-place updates once on launch
    LaunchedEffect(Unit) {
        updateInfo = AppUpdater.checkForUpdate()
        if (settings.wakeWordEnabled && ui.isMicReady) WakeWordService.start(ctx)
    }

    // Auto-launch screen consent when "Hey Lumen" wake word fires!
    LaunchedEffect(wakeTriggered) {
        if (wakeTriggered) {
            onWakeHandled()
            if (ui.phase != ConnectionPhase.LIVE && ApiKeyPool.size() > 0) {
                startStream()
            }
        }
    }

    // Auto-launch Voice-Only Hands-Free Driving Mode (Quick Settings tile / NFC / Digital Assistant / "Hey Lumen, driving mode")!
    LaunchedEffect(drivingTriggered) {
        if (drivingTriggered) {
            onDrivingHandled()
            if (!ui.drivingMode && ApiKeyPool.size() > 0) {
                startDriving()
            }
        }
    }

    // Keep screen awake ONLY while Driving Mode HUD is active
    val activity = ctx as? Activity
    DisposableEffect(ui.drivingMode) {
        if (ui.drivingMode) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    LaunchedEffect(ui.messages.size) {
        if (ui.messages.isNotEmpty()) listState.animateScrollToItem(ui.messages.lastIndex)
    }

    val isLive = ui.phase == ConnectionPhase.LIVE || ui.phase == ConnectionPhase.CONNECTING
    val allPerms = ui.isOverlayReady && ui.isAccessibilityReady && ui.isMicReady && ui.isNotificationReady && ui.isBrightnessReady && ui.isCallReady
    val pulse by rememberInfiniteTransition(label = "orb").animateFloat(
        initialValue = 1f,
        targetValue = if (isLive) 1.07f else 1.02f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )

    // Layered Apple-style ambient obsidian glass canvas
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1D2C49), Obsidian, Color(0xFF0A0D14)),
                    radius = 1200f
                )
            )
    ) {
        Scaffold(containerColor = Color.Transparent) { pad ->
            if (ui.drivingMode) {
                DrivingModeHud(
                    ui = ui,
                    pulse = pulse,
                    onAnswer = {
                        val r = StreamForegroundService.answerCall(ctx)
                        if (!r.optBoolean("ok")) StreamState.addMessage(MsgRole.ERROR, r.optString("error", "Answer failed"))
                    },
                    onEndCall = {
                        val r = StreamForegroundService.endCall(ctx)
                        if (!r.optBoolean("ok")) StreamState.addMessage(MsgRole.ERROR, r.optString("error", "End call failed"))
                    },
                    onSpeaker = { StreamForegroundService.toggleSpeaker(ctx) },
                    onMaps = { StreamForegroundService.navigate(ctx, "home") },
                    onInterrupt = { StreamForegroundService.interruptNow() },
                    onMute = { StreamForegroundService.toggleMute() },
                    onExit = { StreamForegroundService.exitDriving(ctx) },
                    modifier = Modifier.fillMaxSize().padding(pad)
                )
            } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Liquid Glass Top Navigation Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(99.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_lumendesk_mark),
                        contentDescription = "LumenDesk",
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Lumen", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Desk", color = Sky, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(7.dp))
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when (ui.phase) {
                                    ConnectionPhase.LIVE -> Cyan
                                    ConnectionPhase.CONNECTING -> Color(0xFFFFD056)
                                    ConnectionPhase.ERROR -> DangerRed
                                    else -> Color(0x55FFFFFF)
                                }
                            )
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "v${BuildConfig.VERSION_NAME}",
                        color = Color(0x99E2ECFA),
                        fontSize = 10.5.sp
                    )
                    Spacer(Modifier.width(6.dp))
                    // Wake-word quick pill
                    IconButton(
                        onClick = {
                            val next = !settings.wakeWordEnabled
                            saveSettings(settings.copy(wakeWordEnabled = next))
                            if (next && ui.isMicReady) WakeWordService.start(ctx) else WakeWordService.stop(ctx)
                        },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (settings.wakeWordEnabled) Color(0x3321D8F7) else Color.Transparent)
                    ) {
                        Icon(
                            Icons.Rounded.Hearing,
                            contentDescription = "Hey Lumen Wake Word",
                            tint = if (settings.wakeWordEnabled) Cyan else Color(0x99E2ECFA),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = { showSettings = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }

                // In-Place Update Banner (zero reinstall!)
                updateInfo?.let { info ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .liquidGlass(20.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Cyan, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Update v${info.versionName} ready (in-place — keeps keys!)",
                                color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    updateProgress = 0
                                    updateStatus = "Downloading…"
                                    scope.launch {
                                        val res = AppUpdater.downloadAndInstall(ctx, info) { pct -> updateProgress = pct }
                                        updateStatus = if (res.isSuccess) "Tap Install to update in-place" else (res.exceptionOrNull()?.message ?: "Update failed")
                                        updateProgress = -1
                                    }
                                }
                            ) { Text("Update", color = Cyan, fontWeight = FontWeight.Bold) }
                        }
                        if (updateProgress >= 0) {
                            LinearProgressIndicator(
                                progress = { updateProgress / 100f },
                                color = Cyan,
                                trackColor = Color(0x28FFFFFF),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp))
                            )
                        }
                        if (updateStatus.isNotBlank()) {
                            Text(updateStatus, color = Sky, fontSize = 11.sp)
                        }
                    }
                }

                // Hero Liquid Glass Control Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(26.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .scale(pulse)
                                .clip(CircleShape)
                                .background(DeepBg)
                                .border(2.dp, LumenGrad, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_lumendesk_mark),
                                contentDescription = null,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (ui.phase == ConnectionPhase.LIVE) "Stream Live · ${settings.captureProfile.uppercase()}" else "LumenDesk Stream ${BuildConfig.VERSION_NAME}",
                                color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold
                            )
                            Text(ui.statusText, color = Color(0xC2E2ECFA), fontSize = 11.5.sp)
                        }
                    }

                    // Separate Loud Assistant Voice Volume Slider (0%..150% + Boost pill!)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Cyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Voice ${(settings.assistantVolume * 100).roundToInt()}%", color = Sky, fontSize = 11.sp, modifier = Modifier.width(64.dp))
                        Slider(
                            value = settings.assistantVolume,
                            onValueChange = { saveSettings(settings.copy(assistantVolume = it)) },
                            valueRange = 0f..1.5f,
                            colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Blue, inactiveTrackColor = Color(0x33FFFFFF)),
                            modifier = Modifier.weight(1f).height(28.dp)
                        )
                        Text(
                            if (settings.loudnessBoost) "+11dB" else "Boost",
                            color = if (settings.loudnessBoost) Color.White else Color(0x99E2ECFA),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (settings.loudnessBoost) Brush.linearGradient(listOf(Indigo, Blue)) else Brush.linearGradient(listOf(Color(0x18FFFFFF), Color(0x18FFFFFF))))
                                .clickable { saveSettings(settings.copy(loudnessBoost = !settings.loudnessBoost)) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (settings.apiKeys.isEmpty()) {
                        OutlinedTextField(
                            value = quickKey,
                            onValueChange = { quickKey = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            placeholder = { Text("Paste 1 or multiple AI Studio keys…", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = textFieldColors()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isLive) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(LumenGrad)
                                    .clickable { startStream() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Start Stream", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color(0x2E21D8F7))
                                    .border(1.dp, Cyan, RoundedCornerShape(99.dp))
                                    .clickable { startDriving() }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Rounded.DirectionsCar, contentDescription = "Driving Mode", tint = Cyan, modifier = Modifier.size(17.dp))
                                    Text("Drive", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                }
                            }
                            if (ui.isAccessibilityReady) {
                                Box(
                                    modifier = Modifier
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(Color(0x26D9384E))
                                        .border(1.dp, DangerRed, RoundedCornerShape(99.dp))
                                        .clickable { BankSafeManager.triggerZeroTraceShutdown(ctx) }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Bank Safe", color = Color(0xFFFFD6DC), fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                                }
                            }
                        } else {
                            Button(
                                onClick = { StreamForegroundService.stopStream(ctx) },
                                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                                shape = RoundedCornerShape(99.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) { Text("Stop", fontWeight = FontWeight.SemiBold) }
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color(0x3821D8F7))
                                    .border(0.9.dp, Cyan, RoundedCornerShape(99.dp))
                                    .clickable { StreamForegroundService.interruptNow() }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Interrupt", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (settings.apiKeys.size > 1) {
                                IconButton(
                                    onClick = { StreamForegroundService.switchKey() },
                                    modifier = Modifier.size(42.dp).liquidGlass(99.dp)
                                ) { Icon(Icons.Rounded.SwapHoriz, contentDescription = "Switch Key", tint = Sky) }
                            }
                            if (settings.plannerEnabled) {
                                IconButton(
                                    onClick = { StreamForegroundService.runDeepPlan("Analyze the screen carefully and execute the best next step.") },
                                    modifier = Modifier.size(42.dp).liquidGlass(99.dp)
                                ) { Icon(Icons.Rounded.AutoAwesome, contentDescription = "Deep Planner", tint = Cyan) }
                            }
                            IconButton(
                                onClick = { StreamForegroundService.toggleMute() },
                                modifier = Modifier.size(42.dp).liquidGlass(99.dp)
                            ) {
                                Icon(if (ui.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic, contentDescription = "Mic", tint = if (ui.isMuted) DangerRed else Cyan)
                            }
                        }
                        Text(
                            "${ui.framesSent}f · ${ui.detectedMarks}# · K${ui.activeKeyLabel}",
                            color = Sky, fontSize = 10.sp,
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(DeepBg).border(1.dp, Hairline, RoundedCornerShape(99.dp)).padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                    if (ui.lastTapInfo.isNotBlank()) {
                        Text("Last verify: ${ui.lastTapInfo}", color = Cyan, fontSize = 11.sp)
                    }
                    if (ui.privacyShieldActive || ui.thermalStatusText.isNotBlank() || ui.activeGameLabel.isNotBlank() || ui.activeGenreLabel.isNotBlank()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ui.privacyShieldActive) StatusChip("Privacy Shield ON", Color(0xFFFFB4B4))
                            if (ui.thermalStatusText.isNotBlank()) StatusChip(ui.thermalStatusText, Color(0xFFFFD056))
                            if (ui.activeGameLabel.isNotBlank()) StatusChip("Game: ${ui.activeGameLabel}", Cyan)
                            if (ui.activeGenreLabel.isNotBlank()) StatusChip("Brain: ${ui.activeGenreLabel}", Sky)
                        }
                    }
                    // Live AI Vision Preview Thumbnail (fast RGB_565 half-res decode — zero UI lag!)
                    ui.latestPreviewJpeg?.let { bytes ->
                        val previewBmp = remember(bytes) {
                            try {
                                val opts = BitmapFactory.Options().apply {
                                    inSampleSize = 2
                                    inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                                }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                            } catch (_: Throwable) { null }
                        }
                        if (previewBmp != null) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(104.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(0.8.dp, Hairline, RoundedCornerShape(14.dp))
                            ) {
                                Image(
                                    bitmap = previewBmp,
                                    contentDescription = "Exact AI Vision Frame",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Text(
                                    "AI Vision · ${ui.detectedMarks} #marks",
                                    color = Color.White,
                                    fontSize = 9.5.sp,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(Color(0xBB10141C))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // Compact guided permissions (auto-hides once all 5 granted)
                if (!allPerms) {
                    Column(
                        modifier = Modifier.fillMaxWidth().liquidGlass(20.dp).padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("One-Time Permissions", color = Sky, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        PermRow("Overlay Ring & Live Typing HUD", ui.isOverlayReady) {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                        }
                        PermRow("Accessibility (pixel clicks, games, typing)", ui.isAccessibilityReady) {
                            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        PermRow("Microphone & Notifications", ui.isMicReady && ui.isNotificationReady) {
                            val req = mutableListOf(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) req.add(Manifest.permission.POST_NOTIFICATIONS)
                            runtimePermLauncher.launch(req.toTypedArray())
                        }
                        PermRow("Modify Brightness (system settings)", ui.isBrightnessReady) {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                        }
                        PermRow("Notification Reader (WhatsApp/SMS reply)", ui.isNotifAccessReady) {
                            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                        PermRow("Phone Calls (hands-free Driving Mode)", ui.isCallReady) {
                            runtimePermLauncher.launch(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE))
                        }
                        Text("Android 13–15: if Accessibility says Restricted, open App Info → ⋮ → Allow restricted settings.", color = Color(0x90E2ECFA), fontSize = 10.5.sp)
                    }
                }

                // Glass Transcript & Input
                Column(modifier = Modifier.weight(1f).fillMaxWidth().liquidGlass(22.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (settings.wakeWordEnabled) "Listening for \"Hey Lumen\" · Conversation" else "Conversation",
                            color = Color(0xC0E2ECFA), fontSize = 11.5.sp, fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { StreamState.clearMessages() }) { Text("Clear", color = Sky, fontSize = 11.sp) }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(ui.messages, key = { it.id }) { m ->
                            val bg = when (m.role) {
                                MsgRole.USER -> Color(0x2E1894F5)
                                MsgRole.MODEL -> Color(0x16FFFFFF)
                                MsgRole.TOOL -> Color(0x1E21D8F7)
                                MsgRole.ERROR -> Color(0x30D9384E)
                                MsgRole.SYS -> Color(0x10FFFFFF)
                            }
                            Surface(color = bg, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    m.text,
                                    color = when (m.role) {
                                        MsgRole.ERROR -> Color(0xFFFFD0D6)
                                        MsgRole.TOOL -> Sky
                                        MsgRole.SYS -> Color(0xB8E2ECFA)
                                        else -> Color.White
                                    },
                                    fontSize = 12.2.sp, lineHeight = 17.sp,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                                )
                            }
                        }
                        item { Spacer(Modifier.height(4.dp)) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = chatInput,
                            onValueChange = { chatInput = it },
                            singleLine = true,
                            placeholder = { Text("Say \"Hey Lumen\" or type here…", fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(99.dp),
                            colors = textFieldColors()
                        )
                        IconButton(
                            onClick = {
                                val txt = chatInput.trim()
                                if (txt.isNotEmpty() && ui.phase == ConnectionPhase.LIVE) {
                                    chatInput = ""
                                    StreamForegroundService.sendText(ctx, txt)
                                }
                            },
                            modifier = Modifier.size(44.dp).clip(CircleShape).background(LumenGrad)
                        ) { Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.White) }
                    }
                }
            }
            }
        }
    }

    if (showSettings) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var newKeyText by remember { mutableStateOf("") }
        var customLive by remember(settings.liveModel) { mutableStateOf(settings.liveModel) }
        var customPlanner by remember(settings.plannerModel) { mutableStateOf(settings.plannerModel) }
        val poolStatuses = remember(settings.apiKeys, keyRefreshTick, ui.activeKeyLabel) { ApiKeyPool.statuses() }

        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            sheetState = sheetState,
            containerColor = Color(0xFF131823),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Stream ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Settings", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Sky)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        updateStatus = "Checking…"
                        scope.launch {
                            val res = AppUpdater.checkForUpdateResult()
                            res.onSuccess { info ->
                                updateInfo = info
                                updateStatus = if (info != null) "Update v${info.versionName} available!" else "Already on latest v${BuildConfig.VERSION_NAME}"
                            }.onFailure { err ->
                                updateStatus = err.message ?: "Update check failed"
                            }
                        }
                    }) { Text("Check Updates", color = Cyan, fontSize = 12.sp) }
                }
                if (updateStatus.isNotBlank()) {
                    Text(updateStatus, color = Sky, fontSize = 11.5.sp)
                }

                // Unlimited API Key Pool
                Text("API Key Pool (${settings.apiKeys.size} saved · auto-failover)", color = Sky, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newKeyText,
                        onValueChange = { newKeyText = it },
                        placeholder = { Text("Paste 1 or multiple keys", fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        maxLines = 3,
                        colors = textFieldColors()
                    )
                    Button(
                        onClick = {
                            val parsed = ApiKeyPool.parseBulkKeys(newKeyText)
                            if (parsed.isNotEmpty()) {
                                saveSettings(settings.copy(apiKeys = (settings.apiKeys + parsed).distinct()))
                                newKeyText = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Add") }
                }
                poolStatuses.forEachIndexed { idx, st ->
                    val c = when (st.health) {
                        KeyHealth.READY -> Cyan
                        KeyHealth.COOLDOWN -> Color(0xFFFFD056)
                        KeyHealth.INVALID -> DangerRed
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().liquidGlass(12.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("#${st.index} ${st.masked}", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(
                            when (st.health) {
                                KeyHealth.READY -> if (st.latencyMs > 0) "${st.latencyMs}ms" else if (st.isActive) "ACTIVE" else "READY"
                                KeyHealth.COOLDOWN -> "WAIT ${st.cooldownSecsLeft}s"
                                KeyHealth.INVALID -> "INVALID"
                            },
                            color = c, fontSize = 10.sp, fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                val next = settings.apiKeys.toMutableList()
                                if (idx in next.indices) { next.removeAt(idx); saveSettings(settings.copy(apiKeys = next)) }
                            },
                            modifier = Modifier.size(28.dp)
                        ) { Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = Color(0x99FFFFFF), modifier = Modifier.size(16.dp)) }
                    }
                }
                if (poolStatuses.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            scope.launch {
                                benchmarkAllKeys()
                                val sorted = ApiKeyPool.sortByLatency()
                                saveSettings(settings.copy(apiKeys = sorted))
                            }
                        }) { Text("Test All Keys", color = Cyan, fontSize = 11.5.sp) }
                        TextButton(onClick = { ApiKeyPool.resetHealth(); keyRefreshTick++ }) { Text("Reset Health", color = Sky, fontSize = 11.5.sp) }
                        if (isLive && poolStatuses.size > 1) {
                            TextButton(onClick = { StreamForegroundService.switchKey(); keyRefreshTick++ }) { Text("Next Key", color = Sky, fontSize = 11.5.sp) }
                        }
                    }
                }

                // Capture & Vision Quality (Native / 4K local buffer!)
                OptionRow(
                    "Capture Resolution (4K buffer for crisp 3× zoom!)",
                    listOf("720p", "1080p", "1440p", "native4k"),
                    settings.captureProfile
                ) { prof ->
                    val w = when (prof) { "native4k" -> 3840; "1440p" -> 1440; "1080p" -> 1080; else -> 720 }
                    val q = when (prof) { "native4k" -> 82; "1440p" -> 78; "1080p" -> 74; else -> 66 }
                    saveSettings(settings.copy(captureProfile = prof, maxWidth = w, jpegQuality = q))
                }
                OptionRow("AI Stream FPS (Gemini Live API max ~1–2 FPS)", listOf("0.5", "1", "2"), if (settings.fps == 0.5f) "0.5" else settings.fps.toInt().toString()) {
                    saveSettings(settings.copy(fps = it.toFloat()))
                }

                // Live & Planner Model Switchers
                OptionRow("Live Model", listOf("models/gemini-live-1", "models/gemini-4-live"), settings.liveModel) {
                    customLive = it; saveSettings(settings.copy(liveModel = it))
                }
                OutlinedTextField(
                    value = customLive, onValueChange = { customLive = it; saveSettings(settings.copy(liveModel = it)) },
                    singleLine = true, label = { Text("Custom Live Model ID") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = textFieldColors()
                )
                CheckLine("Pair Deep Reasoning Planner (dual-model brain)", settings.plannerEnabled) {
                    saveSettings(settings.copy(plannerEnabled = it))
                }
                if (settings.plannerEnabled) {
                    OptionRow("Deep Planner Model", listOf("gemini-4-carbon", "gemini-4-neon", "gemini-helium", "gemini-4-hydrogen"), settings.plannerModel) {
                        customPlanner = it; saveSettings(settings.copy(plannerModel = it))
                    }
                    OutlinedTextField(
                        value = customPlanner, onValueChange = { customPlanner = it; saveSettings(settings.copy(plannerModel = it)) },
                        singleLine = true, label = { Text("Custom Planner Model ID") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = textFieldColors()
                    )
                }

                OptionRow("Voice", listOf("Fola", "Puck", "Kore", "Aoede", "Charon"), settings.voice) { saveSettings(settings.copy(voice = it)) }
                OptionRow("Mode", listOf("AUDIO", "TEXT"), settings.modality) { saveSettings(settings.copy(modality = it)) }

                OptionRow(
                    "Pro Game Mode Playbook",
                    GameProfiles.ALL.map { it.id },
                    settings.gameProfileId
                ) { id ->
                    saveSettings(settings.copy(gameProfileId = id, minecraftPro = id == "minecraft"))
                }
                Text(
                    "Shizuku detected: ${if (ShizukuHelper.isInstalled(ctx)) "YES (fair-play mode)" else "No (optional)"} · COD Mobile runs coaching & menu mode only (no cheats).",
                    color = Color(0x90E2ECFA),
                    fontSize = 10.5.sp
                )
                OptionRow(
                    "Universal Genre Brain (95%+ of all games)",
                    listOf("auto") + UniversalGameEngine.GENRES.map { it.id },
                    settings.genreBrainId
                ) { gid -> saveSettings(settings.copy(genreBrainId = gid)) }
                CheckLine("Auto 2×2 Motion Strip (velocity vision for live games)", settings.motionStripAuto) { saveSettings(settings.copy(motionStripAuto = it)) }
                CheckLine("PC ↔ Phone Sync Bridge (loopback port 47922 / USB adb)", settings.phoneSyncEnabled) { saveSettings(settings.copy(phoneSyncEnabled = it)) }
                OptionRow(
                    "Per-AI Permission Scope (LumenDesk 5.0)",
                    PermissionScope.values().map { it.id },
                    settings.permissionScope
                ) { sc -> saveSettings(settings.copy(permissionScope = sc)) }
                OptionRow(
                    "Context-Aware Voice Style",
                    listOf("balanced", "gaming", "study"),
                    settings.voiceStyle
                ) { vs -> saveSettings(settings.copy(voiceStyle = vs)) }
                CheckLine("Safety Confirmation Gate (payments, deletes, calls)", settings.safetyGateEnabled) { saveSettings(settings.copy(safetyGateEnabled = it)) }
                CheckLine("Prefer Offline Router (zero-API reflexes first)", settings.preferOfflineRouter) { saveSettings(settings.copy(preferOfflineRouter = it)) }
                Text(
                    "5.0 Hub · Timeline: ${SafetyGateAndTimeline.timelineJson().optInt("count")} steps · Est. API calls: ${CostAndScopeEngine.costReportJson().optInt("calls")} · NFC: lumendesk://mode/gaming",
                    color = Color(0x99E2ECFA), fontSize = 10.5.sp
                )
                CheckLine("Self-healing auto-retry (zoom → Carbon → re-tap)", settings.selfHealEnabled) { saveSettings(settings.copy(selfHealEnabled = it)) }
                CheckLine("Privacy Shield (auto-pause password managers)", settings.privacyShieldEnabled) { saveSettings(settings.copy(privacyShieldEnabled = it)) }
                CheckLine("Bank Safe: Auto-turn OFF Accessibility on UPI/Bank apps", settings.autoDisableA11yForBanking) { saveSettings(settings.copy(autoDisableA11yForBanking = it)) }
                var bankDiagMsg by remember { mutableStateOf("") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        BankSafeManager.triggerZeroTraceShutdown(ctx)
                        bankDiagMsg = "Zero-Trace Bank Safe done! Swipe-close & reopen bank app if cached."
                    }) { Text("Bank Safe (OFF ALL)", color = Color(0xFFFF9FAA), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = {
                        val r = BankDiagnostics.inspect(ctx)
                        bankDiagMsg = r.summaryText()
                    }) { Text("4-Check Bank Diagnostics", color = Cyan, fontSize = 11.5.sp) }
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", SecureAccessibilityToggle.ADB_GRANT_CMD))
                        bankDiagMsg = "Copied ADB auto-restore grant command! (${ShizukuHelper.statusSummary(ctx)})"
                    }) { Text("Copy Auto-Restore ADB", color = Sky, fontSize = 11.5.sp) }
                    TextButton(onClick = {
                        try { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Throwable) {}
                    }) { Text("A11y Settings", color = Sky, fontSize = 11.5.sp) }
                    TextButton(onClick = {
                        try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) } catch (_: Throwable) {}
                    }) { Text("Dev Options", color = Sky, fontSize = 11.5.sp) }
                }
                if (bankDiagMsg.isNotBlank()) {
                    Text(bankDiagMsg, color = Color(0xFFFFD6DC), fontSize = 10.5.sp)
                }
                Text(
                    "Hard Banking Lock is ALWAYS ON — LumenDesk never reads, captures, announces OTPs, opens, or taps inside banking/UPI apps. 1 tap on 'Bank Safe' kills capture, overlay, mic, sync & Accessibility simultaneously.",
                    color = Color(0xA6FFD6DC), fontSize = 10.2.sp
                )
                if (settings.privacyShieldEnabled) {
                    OutlinedTextField(
                        value = settings.customPrivacyKeywords,
                        onValueChange = { saveSettings(settings.copy(customPrivacyKeywords = it)) },
                        singleLine = true,
                        label = { Text("Extra Privacy Shield package keywords (comma-sep)") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = textFieldColors()
                    )
                }
                CheckLine("Adaptive Thermal & Battery Guard (stay cool)", settings.thermalGuardEnabled) { saveSettings(settings.copy(thermalGuardEnabled = it)) }
                PermRow("Notification Reader (WhatsApp/SMS reply)", ui.isNotifAccessReady) {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                CheckLine("Wake word: Say \"Hey Lumen\" (+ offline reflexes)", settings.wakeWordEnabled) {
                    saveSettings(settings.copy(wakeWordEnabled = it))
                    if (it && ui.isMicReady) WakeWordService.start(ctx) else WakeWordService.stop(ctx)
                }
                CheckLine("Strict 2-word \"Hey Lumen\" (cuts false triggers)", settings.strictTwoWordWake) {
                    saveSettings(settings.copy(strictTwoWordWake = it))
                }
                CheckLine("Driving: Announce incoming calls & messages", settings.drivingAnnounceNotifs) {
                    saveSettings(settings.copy(drivingAnnounceNotifs = it))
                }
                CheckLine("Driving: Pause screen frames (cool voice-only)", settings.drivingPauseVideo) {
                    saveSettings(settings.copy(drivingPauseVideo = it))
                }
                CheckLine("Driving: Auto-prompt on Car Bluetooth connect", settings.carBtAutoPrompt) {
                    saveSettings(settings.copy(carBtAutoPrompt = it))
                    if (it && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runtimePermLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                    }
                }
                if (settings.carBtAutoPrompt) {
                    OutlinedTextField(
                        value = settings.carBtKeywords,
                        onValueChange = { saveSettings(settings.copy(carBtKeywords = it)) },
                        singleLine = true,
                        label = { Text("Custom car Bluetooth names (comma-sep)") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = textFieldColors()
                    )
                }
                var diagMsg by remember { mutableStateOf("") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val h = com.lumendesk.stream.device.DeviceControlEngine(ctx).deviceHealthReport()
                        diagMsg = "SDK ${h.optInt("sdkInt")} · A11y=${h.optBoolean("accessibility")} · Overlay=${h.optBoolean("overlay")} · Calls=${h.optBoolean("calls")} · BatteryUnrest=${h.optBoolean("unrestrictedBattery")} · BT=${h.optString("bluetoothDevice").ifBlank { "none" }} · ${h.optString("resolution")}"
                    }) { Text("Run Diagnostics", color = Cyan, fontSize = 11.5.sp) }
                    TextButton(onClick = {
                        diagMsg = "Importing playbooks…"
                        scope.launch {
                            diagMsg = importCommunityPlaybooks(ctx)
                        }
                    }) { Text("Import Playbooks", color = Sky, fontSize = 11.5.sp) }
                }
                if (diagMsg.isNotBlank()) {
                    Text(diagMsg, color = Sky, fontSize = 10.5.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        try {
                            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                            if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                            }
                        } catch (_: Throwable) {}
                    }) { Text("Allow Unrestricted Battery", color = Cyan, fontSize = 11.5.sp) }
                    TextButton(onClick = {
                        try { ctx.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                        catch (_: Throwable) {
                            try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Throwable) {}
                        }
                    }) { Text("Set Default Assistant", color = Sky, fontSize = 11.5.sp) }
                }
                Text(
                    "Note: Android reserves hardware DSP 'Hey Google' wake (no green mic dot) for pre-installed system apps only. For zero idle mic dot, use the 'Lumen Drive' Quick Settings tile, Default Digital Assistant button, or NFC tag lumendesk://mode/driving!",
                    color = Color(0xA0E2ECFA), fontSize = 10.5.sp
                )
                CheckLine("Loudness Boost (+11 dB speaker clarity)", settings.loudnessBoost) { saveSettings(settings.copy(loudnessBoost = it)) }
                CheckLine("Hardware AEC (voice-call chip + loudspeaker)", settings.hardwareAecMode) { saveSettings(settings.copy(hardwareAecMode = it)) }
                CheckLine("Interrupt Live responses (voice barge-in)", settings.allowVoiceInterrupt) { saveSettings(settings.copy(allowVoiceInterrupt = it)) }
                CheckLine("Echo Guard (stops AI voice looping back into mic!)", settings.echoGuardEnabled) { saveSettings(settings.copy(echoGuardEnabled = it)) }
                CheckLine("Show live typing HUD above keyboard", settings.showTypingHud) { saveSettings(settings.copy(showTypingHud = it)) }
                CheckLine("Set-of-Mark #IDs (pixel-exact buttons)", settings.somEnabled) { saveSettings(settings.copy(somEnabled = it)) }
                CheckLine("Show 10×10 Precision Grid to AI", settings.gridEnabled) { saveSettings(settings.copy(gridEnabled = it)) }
                CheckLine("Live tap ripple & crosshair overlay", settings.ripplesEnabled) { saveSettings(settings.copy(ripplesEnabled = it)) }
                CheckLine("Always glow curved blue perimeter ring", settings.ringEnabled) { saveSettings(settings.copy(ringEnabled = it)) }
                CheckLine("Remember API keys on device only", settings.rememberKeys) { saveSettings(settings.copy(rememberKeys = it)) }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun DrivingModeHud(
    ui: UiState,
    pulse: Float,
    onAnswer: () -> Unit,
    onEndCall: () -> Unit,
    onSpeaker: () -> Unit,
    onMaps: () -> Unit,
    onInterrupt: () -> Unit,
    onMute: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lastLine = ui.messages.lastOrNull { it.role == MsgRole.MODEL || it.role == MsgRole.SYS }?.text.orEmpty()
    Column(
        modifier = modifier.padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            StatusChip("DRIVING MODE · VOICE ONLY", Cyan)
            StatusChip(if (ui.phase == ConnectionPhase.LIVE) "LIVE · K${ui.activeKeyLabel}" else "CONNECTING", if (ui.phase == ConnectionPhase.LIVE) Cyan else Color(0xFFFFD056))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .scale(pulse)
                    .clip(CircleShape)
                    .background(DeepBg)
                    .border(4.dp, LumenGrad, CircleShape)
                    .clickable { onInterrupt() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = "Driving Voice Orb", tint = Cyan, modifier = Modifier.size(62.dp))
            }
            Text(
                if (ui.isMuted) "Mic Muted — tap Mute" else "Listening… eyes on the road",
                color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold
            )
            Text(
                lastLine.take(120).ifBlank { "Say: Answer call · Navigate to … · Read messages · Next song" },
                color = Color(0xCCE2ECFA), fontSize = 14.sp, lineHeight = 20.sp
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                BigDriveBtn("ANSWER", Color(0xFF1E8E5A), Icons.Rounded.Call, Modifier.weight(1f), onAnswer)
                BigDriveBtn("END CALL", DangerRed, Icons.Rounded.CallEnd, Modifier.weight(1f), onEndCall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                BigDriveBtn(if (ui.speakerOn) "SPEAKER ON" else "SPEAKER", if (ui.speakerOn) Blue else Color(0xFF23324D), Icons.Rounded.VolumeUp, Modifier.weight(1f), onSpeaker)
                BigDriveBtn("MAPS", Indigo, Icons.Rounded.Navigation, Modifier.weight(1f), onMaps)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                BigDriveBtn(if (ui.isMuted) "UNMUTE" else "MUTE", if (ui.isMuted) DangerRed else Color(0xFF23324D), if (ui.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic, Modifier.weight(1f), onMute)
                BigDriveBtn("EXIT DRIVE", Color(0xFF2C3444), Icons.Rounded.Close, Modifier.weight(1f), onExit)
            }
        }
    }
}

@Composable
private fun BigDriveBtn(
    label: String,
    bg: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = bg),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier.height(66.dp)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(Color(0xAA0C1018))
            .border(0.8.dp, color.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** Imports community game playbook notes straight from GitHub Pages gallery.json into local memory. */
private suspend fun importCommunityPlaybooks(context: Context): String = withContext(Dispatchers.IO) {
    try {
        val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        val req = Request.Builder().url("https://jawedmudassir11-bit.github.io/aurapilot/playbooks/gallery.json?t=${System.currentTimeMillis()}").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext "Playbook fetch failed (HTTP ${resp.code})."
            val root = org.json.JSONObject(resp.body?.string().orEmpty())
            val packs = root.optJSONArray("packs") ?: return@withContext "No packs found in gallery.json."
            val mem = com.lumendesk.stream.data.MacroAndMemoryStore(context)
            var count = 0
            for (i in 0 until packs.length()) {
                val p = packs.optJSONObject(i) ?: continue
                val gameId = p.optString("gameId")
                val notes = p.optJSONArray("notes")
                if (gameId.isNotBlank() && notes != null) {
                    for (j in 0 until notes.length()) {
                        mem.rememberNote(gameId, notes.optString(j))
                    }
                    count++
                }
            }
            "Imported $count community playbook packs into local memory!"
        }
    } catch (e: Throwable) {
        "Playbook import failed: ${e.message ?: "network error"}"
    }
}

/** 1-Tap parallel API Key Pool latency tester against lightweight /v1beta/models endpoint. */
private suspend fun benchmarkAllKeys() = withContext(Dispatchers.IO) {
    val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    ApiKeyPool.snapshotKeys().map { key ->
        async {
            val t0 = System.currentTimeMillis()
            try {
                val enc = URLEncoder.encode(key, "UTF-8")
                val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1&key=$enc").build()
                http.newCall(req).execute().use { resp ->
                    val rtt = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
                    if (resp.isSuccessful) {
                        ApiKeyPool.markSuccess(key)
                        ApiKeyPool.recordLatency(key, rtt)
                    } else {
                        ApiKeyPool.markFailure(key, "HTTP ${resp.code}", httpCode = resp.code)
                    }
                }
            } catch (e: Throwable) {
                ApiKeyPool.markFailure(key, e.message ?: "Network error")
            }
        }
    }.awaitAll()
}

@Composable
private fun PermRow(title: String, ok: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (ok) Color(0x1821D8F7) else DeepBg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = null, tint = if (ok) Cyan else Color(0x88E2ECFA), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(if (ok) "Ready" else "Grant", color = if (ok) Cyan else Sky, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionRow(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Color(0xB8E2ECFA), fontSize = 11.5.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { opt ->
                val active = opt == selected
                Text(
                    opt.substringAfterLast('/'),
                    color = if (active) Color.White else Color(0xB8E2ECFA),
                    fontSize = 11.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (active) Brush.linearGradient(listOf(Indigo, Blue)) else Brush.linearGradient(listOf(GlassTintTop, GlassTintBot)))
                        .border(0.9.dp, if (active) Cyan else Hairline, RoundedCornerShape(99.dp))
                        .clickable { onSelect(opt) }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CheckLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, colors = CheckboxDefaults.colors(checkedColor = Blue, checkmarkColor = Color.White))
        Text(label, color = Color.White, fontSize = 12.5.sp)
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
    focusedBorderColor = Cyan, unfocusedBorderColor = Hairline,
    focusedContainerColor = DeepBg, unfocusedContainerColor = DeepBg,
    cursorColor = Cyan,
    focusedPlaceholderColor = Color(0x70E2ECFA), unfocusedPlaceholderColor = Color(0x70E2ECFA),
    focusedLabelColor = Sky, unfocusedLabelColor = Color(0x88E2ECFA)
)
