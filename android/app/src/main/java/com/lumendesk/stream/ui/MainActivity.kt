package com.lumendesk.stream.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.KeyHealth
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.data.StreamSettings
import com.lumendesk.stream.service.StreamForegroundService

private val Obsidian = Color(0xFF171B24)
private val DeepBg = Color(0xFF10141C)
private val Glass = Color(0x0DFFFFFF)
private val Hairline = Color(0x2B89C9F8)
private val Sky = Color(0xFF89C9F8)
private val Blue = Color(0xFF1894F5)
private val Indigo = Color(0xFF3861E8)
private val Cyan = Color(0xFF21D8F7)
private val DangerRed = Color(0xFFD9384E)
private val LumenGrad = Brush.linearGradient(listOf(Indigo, Blue, Cyan))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshPermissions(this)
        setContent {
            LumenDeskStreamApp(
                onStartCapture = { intent -> startServiceSafe(intent) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions(this)
    }

    private fun startServiceSafe(serviceIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }
}

private fun refreshPermissions(context: Context) {
    val overlay = Settings.canDrawOverlays(context)
    val a11y = LumenAccessibilityService.isConnected()
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    StreamState.update {
        it.copy(
            isOverlayReady = overlay,
            isAccessibilityReady = a11y,
            isMicReady = mic,
            isNotificationReady = notif
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LumenDeskStreamApp(onStartCapture: (Intent) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { SettingsStore(ctx) }
    var settings by remember { mutableStateOf(store.load()) }
    var quickKey by remember { mutableStateOf("") }
    var chatInput by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var keyRefreshTick by remember { mutableStateOf(0) }
    val ui by StreamState.state.collectAsState()
    val listState = rememberLazyListState()

    val saveSettings: (StreamSettings) -> Unit = { next ->
        settings = next
        store.save(next)
        keyRefreshTick++
    }

    val mediaProjLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val intent = Intent(ctx, StreamForegroundService::class.java).apply {
                action = StreamForegroundService.ACTION_START
                putExtra(StreamForegroundService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(StreamForegroundService.EXTRA_RESULT_DATA, res.data)
            }
            onStartCapture(intent)
        } else {
            StreamState.addMessage(MsgRole.ERROR, "Screen capture consent cancelled.")
        }
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissions(ctx)
    }

    val startStream: () -> Unit = {
        val pasted = ApiKeyPool.parseBulkKeys(quickKey)
        if (pasted.isNotEmpty()) {
            saveSettings(settings.copy(apiKeys = (settings.apiKeys + pasted).distinct()))
            quickKey = ""
        }
        if (ApiKeyPool.size() == 0) {
            StreamState.addMessage(MsgRole.ERROR, "Add at least one Google AI Studio API key first (or bulk-paste multiple keys!).")
        } else {
            val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    LaunchedEffect(ui.messages.size) {
        if (ui.messages.isNotEmpty()) listState.animateScrollToItem(ui.messages.lastIndex)
    }

    val isLive = ui.phase == ConnectionPhase.LIVE || ui.phase == ConnectionPhase.CONNECTING
    val allPerms = ui.isOverlayReady && ui.isAccessibilityReady && ui.isMicReady && ui.isNotificationReady

    Scaffold(containerColor = Obsidian) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_lumendesk_mark),
                    contentDescription = "LumenDesk",
                    modifier = Modifier.size(26.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Lumen", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Desk", color = Sky, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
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
                if (settings.minecraftPro) {
                    Text(
                        "MC PRO",
                        color = Sky,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0x241894F5))
                            .border(1.dp, Hairline, RoundedCornerShape(99.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Color.White)
                }
            }

            // Hero Status + Start/Stop
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Glass)
                    .border(1.dp, Hairline, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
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
                            if (ui.phase == ConnectionPhase.LIVE) "Stream Live" else "LumenDesk Stream 4.2",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            ui.statusText,
                            color = Color(0xB8E2ECFA),
                            fontSize = 12.sp
                        )
                    }
                }

                // Inline quick key bar when pool is empty
                if (settings.apiKeys.isEmpty()) {
                    OutlinedTextField(
                        value = quickKey,
                        onValueChange = { quickKey = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text("Paste 1 or multiple AI Studio keys…", fontSize = 12.5.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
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
                            Text("Start Stream", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                        }
                    } else {
                        Button(
                            onClick = { StreamForegroundService.stopStream(ctx) },
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("Stop Stream", fontWeight = FontWeight.SemiBold)
                        }
                        if (settings.apiKeys.size > 1) {
                            IconButton(
                                onClick = { StreamForegroundService.switchKey() },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Glass)
                                    .border(1.dp, Hairline, CircleShape)
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Switch API Key", tint = Sky)
                            }
                        }
                        if (settings.plannerEnabled) {
                            IconButton(
                                onClick = { StreamForegroundService.runDeepPlan("Analyze the screen carefully and tell me the exact next step.") },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Glass)
                                    .border(1.dp, Hairline, CircleShape)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = "Deep Planner", tint = Cyan)
                            }
                        }
                        IconButton(
                            onClick = { StreamForegroundService.toggleMute() },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Glass)
                                .border(1.dp, Hairline, CircleShape)
                        ) {
                            Icon(
                                if (ui.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                contentDescription = "Toggle Mic",
                                tint = if (ui.isMuted) DangerRed else Cyan
                            )
                        }
                    }
                    Text(
                        "${ui.framesSent}f · ${ui.detectedMarks}# · K${ui.activeKeyLabel}",
                        color = Sky,
                        fontSize = 10.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(DeepBg)
                            .border(1.dp, Hairline, RoundedCornerShape(99.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
                if (ui.lastTapInfo.isNotBlank()) {
                    Text(
                        "Last verify: ${ui.lastTapInfo}",
                        color = Cyan,
                        fontSize = 11.sp
                    )
                }
            }

            // Guided permissions card (auto-collapses once all 4 are granted!)
            if (!allPerms) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Glass)
                        .border(1.dp, Hairline, RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Setup Permissions (one-time)", color = Sky, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    PermRow("Overlay Ring & Stop Pill", ui.isOverlayReady) {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                    }
                    PermRow("Accessibility Control (tap/swipe/UI tree)", ui.isAccessibilityReady) {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    PermRow("Microphone & Notifications", ui.isMicReady && ui.isNotificationReady) {
                        val req = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) req.add(Manifest.permission.POST_NOTIFICATIONS)
                        runtimePermLauncher.launch(req.toTypedArray())
                    }
                    Text(
                        "Android 13–15 tip: if Accessibility shows 'Restricted setting', open App Info → ⋮ → Allow restricted settings.",
                        color = Color(0x99E2ECFA),
                        fontSize = 11.sp
                    )
                }
            }

            // Transcript
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(DeepBg)
                    .border(1.dp, Hairline, RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Conversation", color = Color(0xB8E2ECFA), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { StreamState.clearMessages() }) {
                        Text("Clear", color = Sky, fontSize = 11.5.sp)
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ui.messages, key = { it.id }) { m ->
                        val bg = when (m.role) {
                            MsgRole.USER -> Color(0x2B1894F5)
                            MsgRole.MODEL -> Color(0x14FFFFFF)
                            MsgRole.TOOL -> Color(0x1F21D8F7)
                            MsgRole.ERROR -> Color(0x2DD9384E)
                            MsgRole.SYS -> Color(0x10FFFFFF)
                        }
                        val fg = when (m.role) {
                            MsgRole.ERROR -> Color(0xFFFFCFD5)
                            MsgRole.TOOL -> Sky
                            MsgRole.SYS -> Color(0xB8E2ECFA)
                            else -> Color.White
                        }
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                m.text,
                                color = fg,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                            )
                        }
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }

                // Compose input
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        singleLine = true,
                        placeholder = { Text("Ask or give a command…", fontSize = 12.5.sp) },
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
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(LumenGrad)
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.White)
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
            containerColor = Obsidian,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Stream ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Settings", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Sky)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                    }) { Text("Get Keys ↗", color = Sky, fontSize = 12.sp) }
                }

                // Unlimited API Key Pool
                Text("API Key Pool (${settings.apiKeys.size} saved · auto-failover)", color = Sky, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newKeyText,
                        onValueChange = { newKeyText = it },
                        placeholder = { Text("Paste 1 or multiple keys (space/newline separated)", fontSize = 11.5.sp) },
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
                if (poolStatuses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        poolStatuses.forEachIndexed { idx, st ->
                            val badgeColor = when (st.health) {
                                KeyHealth.READY -> Cyan
                                KeyHealth.COOLDOWN -> Color(0xFFFFD056)
                                KeyHealth.INVALID -> DangerRed
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (st.isActive) Color(0x221894F5) else DeepBg)
                                    .border(1.dp, if (st.isActive) Cyan else Hairline, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#${st.index} ${st.masked}", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(
                                    when (st.health) {
                                        KeyHealth.READY -> if (st.isActive) "ACTIVE" else "READY"
                                        KeyHealth.COOLDOWN -> "WAIT ${st.cooldownSecsLeft}s"
                                        KeyHealth.INVALID -> "INVALID"
                                    },
                                    color = badgeColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = {
                                        val next = settings.apiKeys.toMutableList()
                                        if (idx in next.indices) {
                                            next.removeAt(idx)
                                            saveSettings(settings.copy(apiKeys = next))
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove key", tint = Color(0x99FFFFFF), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { ApiKeyPool.resetHealth(); keyRefreshTick++ }) {
                                Text("Reset Key Health", color = Sky, fontSize = 11.5.sp)
                            }
                            if (settings.apiKeys.size > 1 && isLive) {
                                TextButton(onClick = { StreamForegroundService.switchKey(); keyRefreshTick++ }) {
                                    Text("Switch to Next Key", color = Cyan, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }

                // Live Model Switcher
                OptionRow(
                    "Live Model (Real-Time Voice + Vision)",
                    listOf("models/gemini-live-1", "models/gemini-4-live"),
                    settings.liveModel
                ) {
                    customLive = it
                    saveSettings(settings.copy(liveModel = it))
                }
                OutlinedTextField(
                    value = customLive,
                    onValueChange = {
                        customLive = it
                        saveSettings(settings.copy(liveModel = it))
                    },
                    singleLine = true,
                    label = { Text("Custom Live Model ID") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = textFieldColors()
                )

                // Deep Planner Model Switcher (Paired Frontier Brain!)
                CheckLine("Pair Deep Reasoning Planner (dual-model brain)", settings.plannerEnabled) {
                    saveSettings(settings.copy(plannerEnabled = it))
                }
                if (settings.plannerEnabled) {
                    OptionRow(
                        "Deep Planner Model",
                        listOf("gemini-4-carbon", "gemini-4-neon", "gemini-helium", "gemini-4-hydrogen"),
                        settings.plannerModel
                    ) {
                        customPlanner = it
                        saveSettings(settings.copy(plannerModel = it))
                    }
                    OutlinedTextField(
                        value = customPlanner,
                        onValueChange = {
                            customPlanner = it
                            saveSettings(settings.copy(plannerModel = it))
                        },
                        singleLine = true,
                        label = { Text("Custom Planner Model ID") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = textFieldColors()
                    )
                }

                OptionRow("Voice", listOf("Fola", "Puck", "Kore", "Aoede", "Charon"), settings.voice) {
                    saveSettings(settings.copy(voice = it))
                }
                OptionRow("AI Stream FPS", listOf("0.5", "1", "2"), if (settings.fps == 0.5f) "0.5" else settings.fps.toInt().toString()) {
                    saveSettings(settings.copy(fps = it.toFloat()))
                }
                OptionRow("Resolution", listOf("540p", "720p", "1080p"), "${settings.maxWidth}p") {
                    val w = it.removeSuffix("p").toInt()
                    saveSettings(settings.copy(maxWidth = w, jpegQuality = if (w >= 1080) 68 else 62))
                }
                OptionRow("Mode", listOf("AUDIO", "TEXT"), settings.modality) {
                    saveSettings(settings.copy(modality = it))
                }

                CheckLine("Remember API keys on device only", settings.rememberKeys) {
                    saveSettings(settings.copy(rememberKeys = it))
                }
                CheckLine("Set-of-Mark #IDs (pixel-exact button targeting)", settings.somEnabled) {
                    saveSettings(settings.copy(somEnabled = it))
                }
                CheckLine("Show 10×10 Precision Grid to AI", settings.gridEnabled) {
                    saveSettings(settings.copy(gridEnabled = it))
                }
                CheckLine("Live tap ripple & crosshair overlay", settings.ripplesEnabled) {
                    saveSettings(settings.copy(ripplesEnabled = it))
                }
                CheckLine("Always glow curved blue perimeter ring", settings.ringEnabled) {
                    saveSettings(settings.copy(ringEnabled = it))
                }
                CheckLine("Stream microphone audio (16 kHz PCM)", settings.micEnabled) {
                    saveSettings(settings.copy(micEnabled = it))
                }
                CheckLine("Allow tap, swipe, UI-tree & app tools", settings.toolsEnabled) {
                    saveSettings(settings.copy(toolsEnabled = it))
                }
                CheckLine("Minecraft Pro Mode (slash commands & survival)", settings.minecraftPro) {
                    saveSettings(settings.copy(minecraftPro = it))
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun PermRow(title: String, ok: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (ok) Color(0x1621D8F7) else DeepBg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (ok) Cyan else Color(0x88E2ECFA),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(9.dp))
        Text(title, color = Color.White, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        Text(if (ok) "Ready" else "Grant", color = if (ok) Cyan else Sky, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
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
                        .background(if (active) Brush.linearGradient(listOf(Indigo, Blue)) else Brush.linearGradient(listOf(Glass, Glass)))
                        .border(1.dp, if (active) Cyan else Hairline, RoundedCornerShape(99.dp))
                        .clickable { onSelect(opt) }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CheckLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(checkedColor = Blue, checkmarkColor = Color.White)
        )
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = Cyan,
    unfocusedBorderColor = Hairline,
    focusedContainerColor = DeepBg,
    unfocusedContainerColor = DeepBg,
    cursorColor = Cyan,
    focusedPlaceholderColor = Color(0x70E2ECFA),
    unfocusedPlaceholderColor = Color(0x70E2ECFA),
    focusedLabelColor = Sky,
    unfocusedLabelColor = Color(0x88E2ECFA)
)
