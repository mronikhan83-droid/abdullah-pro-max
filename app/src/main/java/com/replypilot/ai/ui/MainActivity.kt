package com.replypilot.ai.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.replypilot.ai.data.AppSettings
import com.replypilot.ai.data.GENERIC_SYSTEM_PROMPT
import com.replypilot.ai.data.ListenerStatus
import com.replypilot.ai.data.ListenerStatusRepository
import com.replypilot.ai.data.LogoData
import com.replypilot.ai.data.HistoryEntry
import com.replypilot.ai.data.HistoryRepository
import com.replypilot.ai.data.OrdersRepository
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.data.ShopRepository
import com.replypilot.ai.data.buildEffectivePrompt
import com.replypilot.ai.service.ActivityFeed
import com.replypilot.ai.service.MultiAppReplyListenerService
import com.replypilot.ai.model.SupportedPlatform
import com.replypilot.ai.network.AiReplyClient
import kotlinx.coroutines.launch

/**
 * v1.3.2: force the system to (re)bind the NotificationListenerService. This is
 * the documented recovery when the binding has died: on Xiaomi/MIUI the service
 * process can be killed and never rebound, while Settings still shows "Enabled"
 * and the last persisted "Connected" label goes stale — the phone evidence
 * (Connected 15:27, last notification 15:32 gallery, a real TikTok message at
 * 17:27 never seen) proved exactly that. requestRebind() exists since API 24;
 * minSdk is 26, so no version guard is needed. Returns false when notification
 * access is not enabled (nothing to rebind) or the call throws; never crashes.
 */
fun requestListenerRebind(context: android.content.Context): Boolean {
    return try {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        if (!enabled.contains(context.packageName)) return false
        NotificationListenerService.requestRebind(
            ComponentName(context, MultiAppReplyListenerService::class.java)
        )
        true
    } catch (e: Exception) {
        ActivityFeed.add("Listener rebind failed: ${e.message ?: e.javaClass.simpleName}")
        false
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = SettingsRepository(applicationContext)
        val shopRepository = ShopRepository(applicationContext)
        val historyRepository = HistoryRepository(applicationContext)
        val ordersRepository = OrdersRepository(applicationContext)
        val listenerStatusRepository = ListenerStatusRepository(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Silver, onPrimary = Color.Black, secondary = SilverDark,
                    background = Dark, surface = Panel, onSurface = Color.White,
                    onSurfaceVariant = SilverDark, error = Red
                )
            ) {
                ReplyPilotDashboard(repository, shopRepository, historyRepository, ordersRepository, listenerStatusRepository)
            }
        }
    }

    // v1.3.2: every time the app comes to the foreground, force a rebind if the
    // listener is enabled. If MIUI killed the service, this revives it; if it
    // is already bound, the call is harmless.
    override fun onResume() {
        super.onResume()
        requestListenerRebind(this)
    }
}

/** The real JDH Fashion logo, embedded as Base64 in LogoData.kt (the snapshot push
 *  carries UTF-8 text only, so no binary drawable can be pushed). Decoded once and
 *  shown in a circular frame with a thin silver ring. */
@Composable
private fun JdhLogoImage(modifier: Modifier) {
    val bitmap = remember {
        try {
            val bytes = android.util.Base64.decode(LogoData.base64, android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "JDH Fashion logo",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape).border(2.dp, Silver, CircleShape)
        )
    }
}

/** v1.3.1: bigger logo (96dp) with a soft silver glow shadow and a faint static
 *  outer ring, on top of the slow pulsing ring. One animated float drives the
 *  pulse scale + alpha. */
@Composable
private fun PulsingLogo(modifier: Modifier) {
    val pulse = rememberInfiniteTransition(label = "logoPulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f, targetValue = 1.22f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "ringScale"
    )
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.8f, targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "ringAlpha"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        // Soft glow halo behind the logo.
        Box(
            Modifier.size(96.dp)
                .background(LogoGlow, CircleShape)
        )
        // Faint static outer ring.
        Box(Modifier.size(104.dp).border(1.dp, Silver.copy(alpha = 0.25f), CircleShape))
        Box(
            Modifier.size(96.dp)
                .graphicsLayer { scaleX = ringScale; scaleY = ringScale }
                .border(2.dp, Silver.copy(alpha = ringAlpha), CircleShape)
        )
        // Silver drop-shadow glow around the (remembered, decoded-once) logo.
        Box(Modifier.size(96.dp).shadow(28.dp, CircleShape, spotColor = Silver.copy(alpha = 0.55f), ambientColor = Silver.copy(alpha = 0.2f))) {
            JdhLogoImage(Modifier.size(96.dp))
        }
    }
}

private data class TabItem(val title: String, val icon: ImageVector)

@Composable
private fun ReplyPilotDashboard(
    repository: SettingsRepository,
    shopRepository: ShopRepository,
    historyRepository: HistoryRepository,
    ordersRepository: OrdersRepository,
    listenerStatusRepository: ListenerStatusRepository
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var orderPrefill by remember { mutableStateOf<HistoryEntry?>(null) }
    val tabs = listOf(
        TabItem("Home", Icons.Filled.Home),
        TabItem("পণ্য", Icons.Filled.ShoppingBag),
        TabItem("অর্ডার", Icons.Filled.ReceiptLong),
        TabItem("ইতিহাস", Icons.Filled.History),
        TabItem("দোকান", Icons.Filled.Storefront)
    )

    Surface(modifier = Modifier.fillMaxSize(), color = Dark) {
        Column(modifier = Modifier.fillMaxSize()) {
            // v1.3.1: premium header — diagonal silver gradient, larger glowing
            // logo, generous spacing, letter-spaced title.
            Box(
                modifier = Modifier.fillMaxWidth().padding(16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(CardGradient)
                    .border(1.dp, Silver.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                    .padding(24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    PulsingLogo(Modifier.size(120.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("JDH Fashion", style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 1.5.sp), color = Color.White)
                        Text("ReplyPilot · AI অটো-রিপ্লাই এজেন্ট", style = MaterialTheme.typography.bodyMedium, color = SilverMid)
                    }
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                // v1.3.1: tabs cross-fade AND slide gently instead of snapping.
                // AnimatedContent keeps only the two screens involved alive for
                // 300ms; the scroll-hang fixes (lazy lists, capped log, IO flows)
                // are untouched.
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(300)) + slideInHorizontally(animationSpec = tween(300)) { it / 10 }) togetherWith
                            (fadeOut(animationSpec = tween(200)) + slideOutHorizontally(animationSpec = tween(200)) { -it / 10 })
                    },
                    label = "tabSwitch"
                ) { target ->
                    when (target) {
                        0 -> HomeTab(repository, shopRepository, historyRepository, ordersRepository, listenerStatusRepository)
                        1 -> ProductsScreen(shopRepository, scope)
                        2 -> OrdersScreen(ordersRepository, shopRepository, scope, orderPrefill) { orderPrefill = null }
                        3 -> HistoryScreen(historyRepository, listenerStatusRepository, scope) { entry ->
                            orderPrefill = entry
                            tab = 2
                        }
                        else -> ShopInfoScreen(shopRepository, scope)
                    }
                }
            }
            NavigationBar(containerColor = Panel) {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(item.icon, contentDescription = item.title) },
                        label = { Text(item.title) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTab(
    repository: SettingsRepository,
    shopRepository: ShopRepository,
    historyRepository: HistoryRepository,
    ordersRepository: OrdersRepository,
    listenerStatusRepository: ListenerStatusRepository
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState(initial = AppSettings())
    val history by historyRepository.entries.collectAsState(initial = emptyList())
    val orders by ordersRepository.orders.collectAsState(initial = emptyList())
    val listenerStatus by listenerStatusRepository.status.collectAsState(initial = ListenerStatus())
    // v1.3.1: Home now subscribes to the live log too — before, only the History
    // tab did, so "Service error" / skip lines were invisible while the owner was
    // on Home staring at all-zero stats. ActivityFeed supports several listeners.
    // v1.3.2: the in-memory feed is merged with the persisted log (last 30 lines
    // in the listener DataStore), so the log is no longer empty after a restart.
    var logLines by remember { mutableStateOf(ActivityFeed.snapshot()) }
    val persistedLog by listenerStatusRepository.logLines.collectAsState(initial = emptyList())
    val displayLog = remember(logLines, persistedLog) { (logLines + persistedLog).distinct().take(30) }
    var logVisible by remember { mutableStateOf(30) }
    DisposableEffect(Unit) {
        val feedListener: (List<String>) -> Unit = { snapshot -> scope.launch { logLines = snapshot } }
        ActivityFeed.addListener(feedListener)
        onDispose { ActivityFeed.removeListener(feedListener) }
    }
    var draft by remember { mutableStateOf(settings) }
    var draftDirty by remember { mutableStateOf(false) }
    fun setDraft(next: AppSettings) { draft = next; draftDirty = true }
    // Initialise the draft from saved settings only until the user starts editing.
    // Re-applying settings on every emission reset the form while typing.
    LaunchedEffect(settings) { if (!draftDirty) draft = settings }
    var saveMessage by remember { mutableStateOf("") }
    // v1.3.2: result line for the manual "Reconnect" button on the Listener
    // Status card (auto-rebind already happens on every app open / resume).
    var rebindMessage by remember { mutableStateOf("") }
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

    val todayHistory = history.filter { isToday(it.timeMillis) }
    val todaySent = todayHistory.count { it.status == "SENT" }
    val todayErrors = todayHistory.count { it.status == "ERROR" }
    val newOrders = orders.count { it.status == "NEW" }

    var testMessage by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf("") }
    var testLoading by remember { mutableStateOf(false) }
    val aiClient = remember { AiReplyClient() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("আজকের হিসাব", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { StatCard("আজ মেসেজ", todayHistory.size.toString(), Silver) }
                    Box(Modifier.weight(1f)) { StatCard("উত্তর পাঠানো", todaySent.toString(), Green) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { StatCard("ভুল", todayErrors.toString(), Red) }
                    Box(Modifier.weight(1f)) { StatCard("নতুন অর্ডার", newOrders.toString(), Amber) }
                }
            }
        }
        item {
            // v1.3.1: LISTENER STATUS — proves whether the service is actually
            // alive. The Android switch can show "Enabled" while the binding is
            // dead (MIUI after an update); then no notification ever reaches the
            // service and History stays empty. If a message arrives but "শেষ
            // নোটিফিকেশন" never changes, the binding is dead: toggle access
            // OFF then ON and restart the phone.
            // v1.3.2: "Connected" can go STALE — if MIUI kills the service
            // process, onListenerDisconnected never runs, so the label keeps
            // showing the old connect time while no notification arrives. A
            // last-seen time older than ~15 minutes is shown as a warning, and
            // the app now forces a rebind on every open/resume plus a manual
            // Reconnect button here.
            SectionCard("LISTENER STATUS") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("লিসেনার সংযুক্ত")
                        Text(
                            if (listenerStatus.connected) "Connected${if (listenerStatus.connectedAtMillis > 0L) " · ${formatTime(listenerStatus.connectedAtMillis)}" else ""}" else "Disconnected${if (listenerStatus.disconnectedAtMillis > 0L) " · ${formatTime(listenerStatus.disconnectedAtMillis)}" else ""}",
                            color = if (listenerStatus.connected) Green else Red,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Open settings") }
                }
                Text(
                    if (listenerStatus.lastSeenMillis > 0L) "শেষ নোটিফিকেশন: ${formatTime(listenerStatus.lastSeenMillis)} · ${listenerStatus.lastSeenPackage} · মোট ${listenerStatus.seenCount}টি"
                    else "এখনো কোনো নোটিফিকেশন আসেনি",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val lastSeenStale = listenerStatus.connected && listenerStatus.lastSeenMillis > 0L &&
                    System.currentTimeMillis() - listenerStatus.lastSeenMillis > 15 * 60 * 1000L
                if (!listenerStatus.connected) {
                    Text("লিসেনার বন্ধ আছে — Notification access OFF করে আবার ON করুন, তারপর ফোন রিস্টার্ট করুন।", color = Red, style = MaterialTheme.typography.bodySmall)
                } else if (lastSeenStale) {
                    Text("সতর্কতা: শেষ নোটিফিকেশন ১৫ মিনিটের বেশি আগে — ফোন সার্ভিস বন্ধ করে দিয়ে থাকতে পারে। নিচের Reconnect চাপুন, তারপর একটা মেসেজ পাঠিয়ে দেখুন শেষ নোটিফিকেশন বদলায় কি না।", color = Amber, style = MaterialTheme.typography.bodySmall)
                } else if (listenerStatus.lastSeenMillis == 0L) {
                    Text("লিসেনার চালু আছে, কিন্তু এখনো কোনো নোটিফিকেশন পায়নি — একটা মেসেজ পাঠিয়ে দেখুন।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(
                    onClick = {
                        val ok = requestListenerRebind(context)
                        rebindMessage = if (ok) "Reconnect করা হয়েছে — ১০ সেকেন্ড পর Status দেখো।" else "Notification access চালু নেই — Open settings থেকে চালু করুন।"
                        ActivityFeed.add(if (ok) "Listener rebind requested from Home" else "Listener rebind skipped — notification access not enabled")
                        refreshListenerStatus()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("লিসেনার আবার চালু করুন (Reconnect)") }
                if (rebindMessage.isNotBlank()) Text(rebindMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
                        } catch (e: Exception) {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ব্যাটারি সেভিং বন্ধ করুন") }
                OutlinedButton(onClick = { refreshListenerStatus() }, modifier = Modifier.fillMaxWidth()) { Text("Refresh status") }
                Text("Xiaomi-তে আপডেটের পর লিসেনার অনেক সময় বন্ধ হয়ে যায় — Notification access OFF/ON করুন, অ্যাপকে ব্যাকগ্রাউন্ডে চলতে দিন (Autostart অন রাখুন)। Autostart ON করুন: Settings → Apps → ReplyPilot → Autostart। আর Recent apps-এ ReplyPilot-এ তালা দিন, নাহলে ফোন ব্যাকগ্রাউন্ড সার্ভিস মেরে ফেলবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Button(onClick = {
                    scope.launch {
                        repository.update { draft }
                        draftDirty = false
                        saveMessage = "Settings saved"
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Save Settings") }
                if (saveMessage.isNotBlank()) Text(saveMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                Text("API keys are stored locally in app Preferences. Do not share device backups or debug logs containing private data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard("টেস্ট রিপ্লাই") {
                Text("শুধু টেস্ট — কোনো মেসেজ পাঠানো হবে না। বট এই মেসেজের কী উত্তর দিত, তা দেখাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = testMessage, onValueChange = { testMessage = it }, label = { Text("কাস্টমারের মেসেজ লিখুন (যেমন: লাল শার্ট আছে?)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        if (testMessage.isBlank() || testLoading) return@Button
                        testLoading = true
                        testResult = ""
                        scope.launch {
                            val resultText = try {
                                val shop = shopRepository.currentShopInfo()
                                val prods = shopRepository.currentProducts()
                                val prompt = buildEffectivePrompt(prods, shop)
                                val custom = settings.systemPrompt.trim()
                                val effective = if (custom.isNotBlank() && custom != GENERIC_SYSTEM_PROMPT) "$prompt\n\nAdditional instructions from the owner:\n$custom" else prompt
                                aiClient.generateReply(settings, "test-thread", SupportedPlatform.TIKTOK, false, "Test", testMessage.trim(), effective)
                                    .fold(onSuccess = { it }, onFailure = { "ভুল: ${it.message}" })
                            } catch (e: Exception) {
                                "ভুল: ${e.message}"
                            }
                            testResult = resultText
                            testLoading = false
                        }
                    },
                    enabled = !testLoading,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (testLoading) "ভাবছে…" else "টেস্ট করুন") }
                if (testResult.isNotBlank()) Text(testResult, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            // v1.3.1: the live log on Home too (capped at 30, cheap single-Text
            // rows with stable keys — the scroll-hang fixes are kept). If a real
            // message arrives and nothing appears here, the listener never saw it.
            // v1.3.2: displayLog merges the in-memory feed with the persisted
            // log, so earlier lines survive a restart instead of showing 0.
            SectionCard("লাইভ লগ") {
                Text("সর্বশেষ ${displayLog.size}টি ঘটনা — ৩০টি করে দেখানো হচ্ছে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                displayLog.take(logVisible).forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                }
                if (displayLog.isEmpty()) {
                    Text("এখনো কোনো লাইভ লগ নেই।", style = MaterialTheme.typography.bodySmall)
                } else if (displayLog.size > logVisible) {
                    OutlinedButton(onClick = { logVisible += 30 }, modifier = Modifier.fillMaxWidth()) {
                        Text("আরও দেখুন (${displayLog.size - logVisible}টি বাকি)")
                    }
                }
            }
        }
        item { Text("ReplyPilot AI · v1.3.2 · Android 8.0+", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
