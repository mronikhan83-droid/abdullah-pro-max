package com.replypilot.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.replypilot.ai.data.AppSettings
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.model.SupportedPlatform
import com.replypilot.ai.service.ActivityFeed
import kotlinx.coroutines.launch

private val Crimson = androidx.compose.ui.graphics.Color(0xFFFF3948)
private val Dark = androidx.compose.ui.graphics.Color(0xFF090909)
private val Panel = androidx.compose.ui.graphics.Color(0xFF171113)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = SettingsRepository(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Crimson, background = Dark, surface = Panel)) {
                ReplyPilotDashboard(repository)
            }
        }
    }
}

@Composable
private fun ReplyPilotDashboard(repository: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState(initial = AppSettings())
    var draft by remember { mutableStateOf(settings) }
    var logs by remember { mutableStateOf(ActivityFeed.snapshot()) }
    var saveMessage by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        saveMessage = if (granted) "Notification permission granted" else "Notification permission denied"
    }
    LaunchedEffect(settings) { draft = settings }
    DisposableEffect(Unit) {
        ActivityFeed.listener = { logs = it }
        onDispose { ActivityFeed.listener = null }
    }
    val listenerEnabled = remember { mutableStateOf(false) }
    fun refreshListenerStatus() {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        listenerEnabled.value = enabled.contains(context.packageName)
    }
    LaunchedEffect(Unit) { refreshListenerStatus() }

    Surface(modifier = Modifier.fillMaxSize(), color = Dark) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text("REPLYPILOT AI", style = MaterialTheme.typography.headlineMedium, color = Crimson)
                    Text("MULTI-PLATFORM AUTO-REPLY AGENT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard("PERMISSIONS") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Notification access")
                            Text(if (listenerEnabled.value) "Enabled" else "Not enabled", color = if (listenerEnabled.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Open settings") }
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        OutlinedButton(onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (granted) "Notification permission granted" else "Grant notification permission")
                        }
                    }
                    OutlinedButton(onClick = { refreshListenerStatus() }, modifier = Modifier.fillMaxWidth()) { Text("Refresh permission status") }
                }
            }
            item {
                SectionCard("AUTOMATION CONTROLS") {
                    SettingSwitch("Master automation", draft.masterEnabled) { draft = draft.copy(masterEnabled = it) }
                    HorizontalDivider()
                    PlatformSwitch("WhatsApp", draft.whatsappEnabled) { draft = draft.copy(whatsappEnabled = it) }
                    PlatformSwitch("WhatsApp Business", draft.whatsappBusinessEnabled) { draft = draft.copy(whatsappBusinessEnabled = it) }
                    PlatformSwitch("Facebook Messenger", draft.messengerEnabled) { draft = draft.copy(messengerEnabled = it) }
                    PlatformSwitch("Telegram", draft.telegramEnabled) { draft = draft.copy(telegramEnabled = it) }
                    PlatformSwitch("TikTok", draft.tiktokEnabled) { draft = draft.copy(tiktokEnabled = it) }
                    HorizontalDivider()
                    SettingSwitch("WhatsApp group chats", draft.whatsappGroupChatsEnabled) { draft = draft.copy(whatsappGroupChatsEnabled = it) }
                    Text("Group reply behavior", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = draft.groupReplyMode == "ALL_MESSAGES", onClick = { draft = draft.copy(groupReplyMode = "ALL_MESSAGES") })
                        Text("All messages", modifier = Modifier.weight(1f))
                        RadioButton(selected = draft.groupReplyMode == "ONLY_WHEN_MENTIONED", onClick = { draft = draft.copy(groupReplyMode = "ONLY_WHEN_MENTIONED") })
                        Text("Mention only", modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = draft.groupTriggerKeyword, onValueChange = { draft = draft.copy(groupTriggerKeyword = it) }, label = { Text("Group trigger keyword (optional)") }, modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                SectionCard("AI CONFIGURATION") {
                    ConfigField("API Base URL", draft.apiBaseUrl) { draft = draft.copy(apiBaseUrl = it) }
                    OutlinedTextField(value = draft.apiKey, onValueChange = { draft = draft.copy(apiKey = it) }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                    ConfigField("Model name", draft.modelName) { draft = draft.copy(modelName = it) }
                    OutlinedTextField(value = draft.systemPrompt, onValueChange = { draft = draft.copy(systemPrompt = it) }, label = { Text("System prompt") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    ConfigField("Reply delay (milliseconds)", draft.replyDelayMs.toString()) { value -> draft = draft.copy(replyDelayMs = value.toLongOrNull()?.coerceIn(0L, 60_000L) ?: draft.replyDelayMs) }
                    OutlinedTextField(value = draft.ignoredContactsCsv, onValueChange = { draft = draft.copy(ignoredContactsCsv = it) }, label = { Text("Ignored contacts/groups (comma-separated)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            repository.update { draft }
                            saveMessage = "Settings saved"
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Save Settings") }
                    if (saveMessage.isNotBlank()) Text(saveMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    Text("API keys are stored locally in app Preferences. Do not share device backups or debug logs containing private data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard("LIVE ACTIVITY LOG") {
                    Text("Recent notification processing events", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (logs.isEmpty()) Text("No activity yet. Enable automation and grant notification access.")
                    else logs.take(60).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 3.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    OutlinedButton(onClick = { logs = emptyList() }, modifier = Modifier.fillMaxWidth()) { Text("Clear visible log") }
                }
            }
            item { Text("ReplyPilot AI · v1.0.0 · Android 8.0+", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Crimson, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PlatformSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = SettingSwitch(label, checked, onChange)

@Composable
private fun ConfigField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}
