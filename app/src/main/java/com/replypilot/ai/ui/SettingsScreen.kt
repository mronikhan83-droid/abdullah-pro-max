package com.replypilot.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.replypilot.ai.data.AppSettings
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.data.TrainedAnswer
import com.replypilot.ai.data.TrainingRepository
import com.replypilot.ai.service.KeepAliveService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * v1.4.0: ALL settings live here now, on their own screen — opened from the
 * gear icon in the top header. Home is a dashboard only (stats, listener
 * status, live log, test reply). The draft / Save behaviour is unchanged:
 * toggles and fields edit a local draft; nothing is saved until "Save Settings"
 * is pressed. Same SettingsRepository.update, same DataStore keys — the service
 * keeps reading exactly what it read before.
 */
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    trainingRepository: TrainingRepository,
    scope: CoroutineScope,
    onBack: () -> Unit
) {
    val settings by settingsRepository.settings.collectAsState(initial = AppSettings())
    var draft by remember { mutableStateOf(settings) }
    var draftDirty by remember { mutableStateOf(false) }
    fun setDraft(next: AppSettings) { draft = next; draftDirty = true }
    // Initialise the draft from saved settings only until the user starts editing.
    LaunchedEffect(settings) { if (!draftDirty) draft = settings }
    var saveMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        saveMessage = if (granted) "Notification permission granted" else "Notification permission denied"
    }
    val listenerEnabled = remember { mutableStateOf(false) }
    fun refreshListenerStatus() {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        listenerEnabled.value = enabled.contains(context.packageName)
    }
    LaunchedEffect(Unit) { refreshListenerStatus() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Silver) }
                // v1.4.1: weight + one-line subtitle with ellipsis — the subtitle
                // used to wrap into two lines on narrow screens.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("সেটিংস", style = MaterialTheme.typography.headlineSmall.copy(brush = TitleGradient), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("অটোমেশন, AI আর ট্রেনিং — সব এক জায়গায়", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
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
                SettingSwitch("Master automation", draft.masterEnabled) { setDraft(draft.copy(masterEnabled = it)) }
                HorizontalDivider()
                // v1.5.1: keep the bot alive in the background. ON = a quiet
                // persistent notification ("ReplyPilot চালু আছে") stays up and
                // the phone cannot silently kill the listener — the app keeps
                // answering even after being swiped away or the phone resting
                // for hours. OFF = no foreground service; the old behaviour
                // (listener revived only when the app is opened) returns.
                SettingSwitch("ব্যাকগ্রাউন্ডে সবসময় চালু রাখুন", draft.keepAliveEnabled) { setDraft(draft.copy(keepAliveEnabled = it)) }
                Text("চালু থাকলে উপরে একটা ছোট নোটিফিকেশন সবসময় থাকবে (\"ReplyPilot চালু আছে\") — এটা থাকলেই বট জীবিত আছে। অ্যাপ বন্ধ করে দিলেও, ফোন রিস্টার্টের পরেও অটো-রিপ্লাই চলবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider()
                SettingSwitch("WhatsApp", draft.whatsappEnabled) { setDraft(draft.copy(whatsappEnabled = it)) }
                SettingSwitch("WhatsApp Business", draft.whatsappBusinessEnabled) { setDraft(draft.copy(whatsappBusinessEnabled = it)) }
                SettingSwitch("Facebook Messenger", draft.messengerEnabled) { setDraft(draft.copy(messengerEnabled = it)) }
                SettingSwitch("Telegram", draft.telegramEnabled) { setDraft(draft.copy(telegramEnabled = it)) }
                SettingSwitch("TikTok", draft.tiktokEnabled) { setDraft(draft.copy(tiktokEnabled = it)) }
                HorizontalDivider()
                SettingSwitch("WhatsApp group chats", draft.whatsappGroupChatsEnabled) { setDraft(draft.copy(whatsappGroupChatsEnabled = it)) }
                Text("Group reply behavior", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = draft.groupReplyMode == "ALL_MESSAGES", onClick = { setDraft(draft.copy(groupReplyMode = "ALL_MESSAGES")) })
                    Text("All messages", modifier = Modifier.weight(1f))
                    RadioButton(selected = draft.groupReplyMode == "ONLY_WHEN_MENTIONED", onClick = { setDraft(draft.copy(groupReplyMode = "ONLY_WHEN_MENTIONED")) })
                    Text("Mention only", modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = draft.groupTriggerKeyword, onValueChange = { setDraft(draft.copy(groupTriggerKeyword = it)) }, label = { Text("Group trigger keyword (optional)") }, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            SectionCard("AI CONFIGURATION") {
                ConfigField("API Base URL", draft.apiBaseUrl) { setDraft(draft.copy(apiBaseUrl = it)) }
                OutlinedTextField(value = draft.apiKey, onValueChange = { setDraft(draft.copy(apiKey = it)) }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                ConfigField("Model name", draft.modelName) { setDraft(draft.copy(modelName = it)) }
                OutlinedTextField(value = draft.systemPrompt, onValueChange = { setDraft(draft.copy(systemPrompt = it)) }, label = { Text("System prompt (extra instructions — shop data comes from Products/Shop tabs)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                ConfigField("Reply delay (milliseconds)", draft.replyDelayMs.toString()) { value -> setDraft(draft.copy(replyDelayMs = value.toLongOrNull()?.coerceIn(0L, 60_000L) ?: draft.replyDelayMs)) }
                OutlinedTextField(value = draft.ignoredContactsCsv, onValueChange = { setDraft(draft.copy(ignoredContactsCsv = it)) }, label = { Text("Ignored contacts/groups (comma-separated)") }, modifier = Modifier.fillMaxWidth())
                GradientButton("Save Settings", onClick = {
                    scope.launch {
                        settingsRepository.update { draft }
                        draftDirty = false
                        // v1.5.1: apply the keep-alive toggle right away — start
                        // the foreground service when it is ON, stop it when OFF.
                        if (draft.keepAliveEnabled) KeepAliveService.start(context) else KeepAliveService.stop(context)
                        saveMessage = "Settings saved"
                    }
                }, modifier = Modifier.fillMaxWidth())
                if (saveMessage.isNotBlank()) Text(saveMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                Text("API keys are stored locally in app Preferences. Do not share device backups or debug logs containing private data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SupabaseSection(scope)
        }
        item {
            TrainingSection(trainingRepository, scope)
        }
        item { Text("ReplyPilot AI · v1.5.1 · Android 8.0+", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

/**
 * v1.4.0: AI Training — the owner teaches the bot exact question → answer
 * pairs. When a customer asks a matching question, the bot sends the trained
 * answer directly (no AI call, no waiting, always the same exact words). The
 * trained answers are also appended to the AI prompt, so paraphrased versions
 * of the question are answered from them too.
 */
@Composable
fun TrainingSection(trainingRepository: TrainingRepository, scope: CoroutineScope) {
    val trainings by trainingRepository.entries.collectAsState(initial = emptyList())
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var editTarget by remember { mutableStateOf<TrainedAnswer?>(null) }
    var message by remember { mutableStateOf("") }

    SectionCard("AI ট্রেনিং — প্রশ্ন ও উত্তর") {
        Text("এখানে প্রশ্ন-উত্তর শেখালে কাস্টমার সেই প্রশ্ন করলে বট AI-এর বদলে এই উত্তরটাই পাঠাবে — সাথে সাথে, প্রতিবার একই উত্তর।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("মোট ${trainings.size}টি উত্তর শেখানো আছে", style = MaterialTheme.typography.titleSmall, color = Silver)
        OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("প্রশ্ন (যেমন: দোকান কখন খোলে?)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = answer, onValueChange = { answer = it }, label = { Text("উত্তর (যেমন: সকাল ১০টা থেকে রাত ১০টা পর্যন্ত খোলা।)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        GradientButton("যোগ করুন", onClick = {
            if (question.isBlank() || answer.isBlank()) {
                message = "প্রশ্ন আর উত্তর দুটোই লিখুন।"
                return@GradientButton
            }
            scope.launch {
                trainingRepository.add(TrainedAnswer(question = question.trim(), answer = answer.trim()))
                message = "শেখানো হয়েছে ✓ — এখন টেস্ট রিপ্লাই দিয়ে দেখুন।"
            }
            question = ""
            answer = ""
        }, modifier = Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        trainings.forEach { entry ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(PanelSoft, RoundedCornerShape(16.dp))
                    .border(1.dp, Silver.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("প্রশ্ন: ${entry.question}", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    Text("উত্তর: ${entry.answer}", style = MaterialTheme.typography.bodyMedium, color = SilverMid)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editTarget = entry }) { Text("এডিট") }
                        OutlinedButton(onClick = { scope.launch { trainingRepository.delete(entry.id) } }) { Text("মুছুন") }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    trainingRepository.resetToDefaults()
                    message = "ডিফল্ট উত্তরগুলো ফিরিয়ে আনা হয়েছে।"
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("ডিফল্টে ফিরিয়ে নিন") }
    }

    editTarget?.let { target ->
        TrainingDialog(
            initial = target,
            onDismiss = { editTarget = null },
            onSave = { q, a ->
                scope.launch { trainingRepository.update(target.copy(question = q, answer = a)) }
                editTarget = null
            }
        )
    }
}

@Composable
private fun TrainingDialog(initial: TrainedAnswer, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var question by remember(initial) { mutableStateOf(initial.question) }
    var answer by remember(initial) { mutableStateOf(initial.answer) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("উত্তর এডিট") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("প্রশ্ন") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = answer, onValueChange = { answer = it }, label = { Text("উত্তর") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (question.isNotBlank() && answer.isNotBlank()) onSave(question.trim(), answer.trim())
            }) { Text("সেভ করুন") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("বাতিল") } }
    )
}
