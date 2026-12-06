package com.replypilot.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.replypilot.ai.data.AppSettings
import com.replypilot.ai.data.HistoryEntry
import com.replypilot.ai.data.HistoryRepository
import com.replypilot.ai.data.OrdersRepository
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.data.ShopRepository
import com.replypilot.ai.service.ActivityFeed
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = SettingsRepository(applicationContext)
        val shopRepository = ShopRepository(applicationContext)
        val historyRepository = HistoryRepository(applicationContext)
        val ordersRepository = OrdersRepository(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Crimson, background = Dark, surface = Panel)) {
                ReplyPilotDashboard(repository, shopRepository, historyRepository, ordersRepository)
            }
        }
    }
}

@Composable
private fun ReplyPilotDashboard(
    repository: SettingsRepository,
    shopRepository: ShopRepository,
    historyRepository: HistoryRepository,
    ordersRepository: OrdersRepository
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var orderPrefill by remember { mutableStateOf<HistoryEntry?>(null) }
    val tabs = listOf("Home", "Products", "Orders", "History", "Shop")

    Surface(modifier = Modifier.fillMaxSize(), color = Dark) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                Text("REPLYPILOT AI", style = MaterialTheme.typography.headlineMedium, color = Crimson)
                Text("JDH FASHION · v1.1.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                }
            }
            when (tab) {
                0 -> HomeTab(repository, historyRepository, ordersRepository)
                1 -> ProductsScreen(shopRepository, scope)
                2 -> OrdersScreen(ordersRepository, shopRepository, scope, orderPrefill) { orderPrefill = null }
                3 -> HistoryScreen(historyRepository, scope) { entry ->
                    orderPrefill = entry
                    tab = 2
                }
                4 -> ShopInfoScreen(shopRepository, scope)
            }
        }
    }
}

@Composable
private fun HomeTab(
    repository: SettingsRepository,
    historyRepository: HistoryRepository,
    ordersRepository: OrdersRepository
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState(initial = AppSettings())
    val history by historyRepository.entries.collectAsState(initial = emptyList())
    val orders by ordersRepository.orders.collectAsState(initial = emptyList())
    var draft by remember { mutableStateOf(settings) }
    var logs by remember { mutableStateOf(ActivityFeed.snapshot()) }
    var saveMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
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

    val todayHistory = history.filter { isToday(it.timeMillis) }
    val todaySent = todayHistory.count { it.status == "SENT" }
    val todayErrors = todayHistory.count { it.status == "ERROR" }
    val newOrders = orders.count { it.status == "NEW" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard("আজকের হিসাব") {
                Text("আজ মেসেজ: ${todayHistory.size} · উত্তর পাঠানো: $todaySent · ভুল: $todayErrors")
                Text("অর্ডার: মোট ${orders.size} · নতুন: $newOrders")
                Text("স্টক শেষ পণ্য দেখতে Products ট্যাব খুলুন।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                SettingSwitch("WhatsApp", draft.whatsappEnabled) { draft = draft.copy(whatsappEnabled = it) }
                SettingSwitch("WhatsApp Business", draft.whatsappBusinessEnabled) { draft = draft.copy(whatsappBusinessEnabled = it) }
                SettingSwitch("Facebook Messenger", draft.messengerEnabled) { draft = draft.copy(messengerEnabled = it) }
                SettingSwitch("Telegram", draft.telegramEnabled) { draft = draft.copy(telegramEnabled = it) }
                SettingSwitch("TikTok", draft.tiktokEnabled) { draft = draft.copy(tiktokEnabled = it) }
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
                OutlinedTextField(value = draft.systemPrompt, onValueChange = { draft = draft.copy(systemPrompt = it) }, label = { Text("System prompt (extra instructions — shop data comes from Products/Shop tabs)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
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
        item { Text("ReplyPilot AI · v1.1.0 · Android 8.0+", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
