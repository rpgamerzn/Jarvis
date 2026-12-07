package com.jarvis.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.core.AssistantBus
import com.jarvis.assistant.core.FlixAccessibilityService
import com.jarvis.assistant.core.JarvisEngine
import com.jarvis.assistant.core.Prefs
import com.jarvis.assistant.service.JarvisService
import com.jarvis.assistant.ui.theme.JarvisAmber
import com.jarvis.assistant.ui.theme.JarvisBg
import com.jarvis.assistant.ui.theme.JarvisBgDeep
import com.jarvis.assistant.ui.theme.JarvisBlue
import com.jarvis.assistant.ui.theme.JarvisCyan
import com.jarvis.assistant.ui.theme.JarvisGreen
import com.jarvis.assistant.ui.theme.JarvisLine
import com.jarvis.assistant.ui.theme.JarvisMuted
import com.jarvis.assistant.ui.theme.JarvisPanel
import com.jarvis.assistant.ui.theme.JarvisPanelHi
import com.jarvis.assistant.ui.theme.JarvisText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun JarvisScreen() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val state by AssistantBus.state.collectAsStateWithLifecycle()
    val status by AssistantBus.status.collectAsStateWithLifecycle()
    val messages by AssistantBus.messages.collectAsStateWithLifecycle()
    val level by AssistantBus.micLevel.collectAsStateWithLifecycle()
    val running by AssistantBus.serviceRunning.collectAsStateWithLifecycle()

    var micGranted by remember { mutableStateOf(hasMicrophone(context)) }
    var accessibility by remember { mutableStateOf(FlixAccessibilityService.isEnabled(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var startedOnce by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        micGranted = result[Manifest.permission.RECORD_AUDIO] == true || hasMicrophone(context)
        if (micGranted) {
            prefs.alwaysOn = true
            JarvisService.start(context)
        }
    }

    fun requestOrStart() {
        if (hasMicrophone(context)) {
            micGranted = true
            prefs.alwaysOn = true
            JarvisService.start(context)
        } else {
            permissionLauncher.launch(requiredPermissions())
        }
    }

    LaunchedEffect(Unit) {
        JarvisEngine.init(context)
        if (!startedOnce) {
            startedOnce = true
            if (!micGranted) {
                permissionLauncher.launch(requiredPermissions())
            } else if (prefs.alwaysOn) {
                JarvisService.start(context)
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        micGranted = hasMicrophone(context)
        accessibility = FlixAccessibilityService.isEnabled(context)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(JarvisBgDeep, JarvisBg, Color(0xFF03080F))
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .imePadding()
        ) {
            Header(
                running = running,
                state = state,
                onSettings = { showSettings = true }
            )

            ArcReactor(
                state = state,
                level = level,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 2.dp)
            )

            StatusLine(state = state, text = status)
            Spacer(Modifier.height(4.dp))

            val listState = rememberLazyListState()
            LaunchedEffect(messages.size) {
                if (messages.isNotEmpty()) {
                    runCatching { listState.animateScrollToItem(messages.lastIndex) }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    ChatBubble(message)
                }
            }

            QuickActions(
                onPick = { command ->
                    input = ""
                    JarvisEngine.submit(command)
                }
            )

            if (!micGranted) {
                PermissionCard(
                    onGrant = { permissionLauncher.launch(requiredPermissions()) },
                    onAppSettings = { openAppSettings(context) }
                )
            }

            Spacer(Modifier.height(4.dp))
            InputBar(
                value = input,
                running = running,
                onValueChange = { input = it },
                onSend = {
                    val text = input.trim()
                    if (text.isNotEmpty()) {
                        input = ""
                        JarvisEngine.submit(text)
                    }
                },
                onMicClick = {
                    if (running) {
                        JarvisService.stop(context)
                    } else {
                        requestOrStart()
                    }
                }
            )
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = prefs,
            accessibility = accessibility,
            onDismiss = { showSettings = false },
            onAlwaysOnChange = { enabled ->
                prefs.alwaysOn = enabled
                if (enabled) requestOrStart() else JarvisService.stop(context)
            },
            onSpeechChange = { prefs.speechEnabled = it },
            onRateChange = {
                prefs.speechRate = it
                JarvisEngine.updateSpeechRate()
            },
            onAccessibility = { openAccessibilitySettings(context) },
            onBatteryOptimization = { requestBatteryExemption(context) },
            onNotifications = { openNotificationSettings(context) },
            onClear = {
                AssistantBus.clear()
                AssistantBus.addJarvis(
                    "Conversation cleared, ${prefs.userName.ifBlank { "sir" }}. " +
                        "I'm still listening."
                )
            }
        )
    }
}

@Composable
private fun Header(
    running: Boolean,
    state: AssistantBus.State,
    onSettings: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 10.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "J.A.R.V.I.S.",
                color = JarvisText,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 5.sp
            )
            Text(
                "JUST A RATHER VERY INTELLIGENT SYSTEM",
                color = JarvisMuted,
                fontSize = 7.sp,
                letterSpacing = 1.8.sp
            )
        }
        StatusPill(running, state)
        IconButton(onClick = onSettings) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = "Settings",
                tint = JarvisMuted
            )
        }
    }
}

@Composable
private fun StatusPill(running: Boolean, state: AssistantBus.State) {
    val dot = when {
        state == AssistantBus.State.THINKING -> JarvisAmber
        state == AssistantBus.State.SPEAKING -> JarvisBlue
        state == AssistantBus.State.AWAKE -> JarvisGreen
        running -> JarvisCyan
        else -> JarvisMuted
    }
    Row(
        Modifier
            .background(JarvisPanel.copy(alpha = 0.7f), RoundedCornerShape(50))
            .border(1.dp, JarvisLine, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(dot, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (running) "ONLINE" else "OFFLINE",
            color = if (running) JarvisCyan else JarvisMuted,
            fontSize = 8.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun StatusLine(state: AssistantBus.State, text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val color = when (state) {
            AssistantBus.State.THINKING -> JarvisAmber
            AssistantBus.State.SPEAKING -> JarvisBlue
            AssistantBus.State.AWAKE -> JarvisGreen
            AssistantBus.State.LISTENING -> JarvisCyan
            AssistantBus.State.OFF -> JarvisMuted
        }
        Box(
            Modifier
                .size(5.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text,
            color = JarvisMuted,
            fontSize = 11.sp,
            letterSpacing = 0.4.sp
        )
    }
}

@Composable
private fun ChatBubble(message: AssistantBus.Msg) {
    val isUser = message.fromUser
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            Modifier.widthIn(max = 330.dp),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
        ) {
            Text(
                if (isUser) "YOU" else "J.A.R.V.I.S.",
                color = if (isUser) JarvisCyan else JarvisMuted,
                fontSize = 8.sp,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Surface(
                color = if (isUser) JarvisCyan.copy(alpha = 0.12f) else JarvisPanel,
                shape = if (isUser) {
                    RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                } else {
                    RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                },
                border = BorderStroke(
                    1.dp,
                    if (isUser) JarvisCyan.copy(alpha = 0.35f) else JarvisLine
                )
            ) {
                Text(
                    message.text,
                    color = JarvisText,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                )
            }
            Text(
                timeLabel(message.at),
                color = JarvisMuted.copy(alpha = 0.65f),
                fontSize = 8.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun QuickActions(onPick: (String) -> Unit) {
    val actions = listOf(
        "What can you do?",
        "Open FlixPlay",
        "Battery status",
        "Weather in London",
        "Tell me a joke"
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 6.dp)
    ) {
        items(actions) { action ->
            Surface(
                color = JarvisPanel.copy(alpha = 0.65f),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, JarvisLine),
                modifier = Modifier.clickable { onPick(action) }
            ) {
                Text(
                    action,
                    color = JarvisMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit, onAppSettings: () -> Unit) {
    Surface(
        color = JarvisPanelHi,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, JarvisAmber.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.MicOff, contentDescription = null, tint = JarvisAmber)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Voice is off",
                    color = JarvisText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Microphone access is needed for “Hey Jarvis”.",
                    color = JarvisMuted,
                    fontSize = 11.sp
                )
            }
            TextButton(onClick = onGrant) {
                Text("Grant", color = JarvisCyan, fontSize = 12.sp)
            }
            TextButton(onClick = onAppSettings) {
                Text("Settings", color = JarvisMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun InputBar(
    value: String,
    running: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onMicClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = if (running) JarvisCyan.copy(alpha = 0.14f) else JarvisPanel,
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                if (running) JarvisCyan.copy(alpha = 0.55f) else JarvisLine
            ),
            modifier = Modifier
                .size(52.dp)
                .clickable { onMicClick() }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    if (running) Icons.Filled.Mic else Icons.Filled.MicOff,
                    contentDescription = if (running) "Stop listening" else "Start listening",
                    tint = if (running) JarvisCyan else JarvisMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Row(
            Modifier
                .weight(1f)
                .background(JarvisPanel, RoundedCornerShape(26.dp))
                .border(1.dp, JarvisLine, RoundedCornerShape(26.dp))
                .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        "Ask me anything…",
                        color = JarvisMuted,
                        fontSize = 14.sp
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = TextStyle(
                        color = JarvisText,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(JarvisCyan),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IconButton(
                onClick = onSend,
                enabled = value.isNotBlank()
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (value.isNotBlank()) JarvisCyan else JarvisMuted
                )
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    prefs: Prefs,
    accessibility: Boolean,
    onDismiss: () -> Unit,
    onAlwaysOnChange: (Boolean) -> Unit,
    onSpeechChange: (Boolean) -> Unit,
    onRateChange: (Float) -> Unit,
    onAccessibility: () -> Unit,
    onBatteryOptimization: () -> Unit,
    onNotifications: () -> Unit,
    onClear: () -> Unit
) {
    var alwaysOn by remember { mutableStateOf(prefs.alwaysOn) }
    var speech by remember { mutableStateOf(prefs.speechEnabled) }
    var rate by remember { mutableStateOf(prefs.speechRate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisPanel,
        titleContentColor = JarvisText,
        textContentColor = JarvisMuted,
        title = {
            Text(
                "SYSTEM CONTROLS",
                fontSize = 14.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisCyan
            )
        },
        text = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingSwitch(
                    title = "Always-on listening",
                    subtitle = "Keep the microphone open for “Hey Jarvis”.",
                    checked = alwaysOn,
                    onChange = {
                        alwaysOn = it
                        onAlwaysOnChange(it)
                    }
                )
                SettingSwitch(
                    title = "Speak replies",
                    subtitle = "Read answers out loud with Android text-to-speech.",
                    checked = speech,
                    onChange = {
                        speech = it
                        onSpeechChange(it)
                    }
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VolumeUp, contentDescription = null, tint = JarvisMuted)
                    Spacer(Modifier.width(8.dp))
                    Text("Speech rate", color = JarvisText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        String.format(Locale.US, "%.1f×", rate),
                        color = JarvisCyan,
                        fontSize = 12.sp
                    )
                }
                Slider(
                    value = rate,
                    onValueChange = {
                        rate = it
                        onRateChange(it)
                    },
                    valueRange = 0.7f..1.4f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = JarvisCyan,
                        activeTrackColor = JarvisCyan,
                        inactiveTrackColor = JarvisLine
                    )
                )

                HorizontalDivider(color = JarvisLine)

                Text(
                    "FLIXPLAY CONTROL",
                    color = JarvisMuted,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (accessibility) {
                        "Accessibility access is on. I can search FlixPlay and press its player controls."
                    } else {
                        "Enable Accessibility access so I can search FlixPlay and press play, pause, forward or rewind for you."
                    },
                    color = if (accessibility) JarvisGreen else JarvisMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                TextButton(onClick = onAccessibility) {
                    Text(
                        if (accessibility) "Accessibility settings" else "Enable Accessibility access",
                        color = JarvisCyan,
                        fontSize = 12.sp
                    )
                }

                HorizontalDivider(color = JarvisLine)

                Text(
                    "BACKGROUND",
                    color = JarvisMuted,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Android may pause the microphone to save battery. Allow JARVIS to ignore battery optimisation for reliable listening.",
                    color = JarvisMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
                Row {
                    TextButton(onClick = onBatteryOptimization) {
                        Icon(Icons.Filled.BatterySaver, contentDescription = null, tint = JarvisMuted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Battery", color = JarvisMuted, fontSize = 12.sp)
                    }
                    TextButton(onClick = onNotifications) {
                        Text("Notifications", color = JarvisMuted, fontSize = 12.sp)
                    }
                }

                HorizontalDivider(color = JarvisLine)

                Text(
                    "J.A.R.V.I.S. 1.0\nOn-device voice assistant. Commands and questions stay on your phone unless a web lookup is needed.",
                    color = JarvisMuted,
                    fontSize = 10.sp,
                    lineHeight = 15.sp
                )
                TextButton(onClick = onClear) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = JarvisMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear conversation", color = JarvisMuted, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("DONE", color = JarvisCyan, fontSize = 12.sp, letterSpacing = 1.sp)
            }
        }
    )
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = JarvisText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = JarvisMuted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = JarvisBg,
                checkedTrackColor = JarvisCyan,
                uncheckedThumbColor = JarvisMuted,
                uncheckedTrackColor = JarvisLine
            )
        )
    }
}

private fun hasMicrophone(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private fun requiredPermissions(): Array<String> {
    val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
    return permissions.toTypedArray()
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openAccessibilitySettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun requestBatteryExemption(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun timeLabel(at: Long): String {
    return DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(at))
}
