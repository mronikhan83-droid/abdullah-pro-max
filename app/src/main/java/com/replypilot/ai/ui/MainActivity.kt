package com.replypilot.ai.ui

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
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
import com.replypilot.ai.data.TrainingRepository
import com.replypilot.ai.data.buildEffectivePrompt
import com.replypilot.ai.data.findTrainedAnswer
import com.replypilot.ai.service.ActivityFeed
import com.replypilot.ai.service.KeepAliveService
import com.replypilot.ai.service.MultiAppReplyListenerService
import com.replypilot.ai.model.SupportedPlatform
import com.replypilot.ai.network.AiReplyClient
import kotlinx.coroutines.flow.first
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
        val trainingRepository = TrainingRepository(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Silver, onPrimary = Color.Black, secondary = SilverDark,
                    background = Dark, surface = Panel, onSurface = Color.White,
                    onSurfaceVariant = SilverDark, error = Red
                )
            ) {
                ReplyPilotDashboard(repository, shopRepository, historyRepository, ordersRepository, listenerStatusRepository, trainingRepository)
            }
        }
        // v1.5.1: start the keep-alive foreground service on launch too, so the
        // bot survives the app being swiped away.
        ensureKeepAlive()
    }

    // v1.3.2: every time the app comes to the foreground, force a rebind if the
    // listener is enabled. If MIUI killed the service, this revives it; if it
    // is already bound, the call is harmless.
    override fun onResume() {
        super.onResume()
        requestListenerRebind(this)
        ensureKeepAlive()
        // v1.5.0: refresh the shop data from Supabase when the app opens (no-op if not signed in).
        com.replypilot.ai.data.SupabaseSync.get(applicationContext).pullInBackground()
    }

    // v1.5.1: (re)start the keep-alive foreground service whenever the app is
    // opened, if the toggle is ON and notification access is enabled. The
    // service itself rebinds the listener on start, so a dead binding is
    // revived here too — without waiting for the owner to open the app, which
    // is what the old requestRebind-on-resume path depended on.
    private fun ensureKeepAlive() {
        lifecycleScope.launch {
            try {
                val s = SettingsRepository(applicationContext).settings.first()
                if (!s.keepAliveEnabled) return@launch
                val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
                if (enabled.contains(packageName)) KeepAliveService.start(this@MainActivity)
            } catch (e: Exception) {
                ActivityFeed.add("Keep-alive start failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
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

/** v1.4.1: compact logo (60dp) with a soft silver glow shadow and a faint static
 *  outer ring, on top of the slow pulsing ring. One animated float drives the
 *  pulse scale + alpha. Before, the 96dp logo inside a 120dp box + 24dp card
 *  padding made the header ~200dp tall and left the title column only ~92dp
 *  wide on a 360dp screen, so "JDH Fashion" at 32sp wrapped into three lines.
 *  All ring/glow sizes derive from [logoSize] so the pulse (max 1.22x) still
 *  fits inside the box passed by the caller. */
@Composable
private fun PulsingLogo(modifier: Modifier, logoSize: Dp = 60.dp) {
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
            Modifier.size(logoSize)
                .background(LogoGlow, CircleShape)
        )
        // Faint static outer ring.
        Box(Modifier.size(logoSize + 8.dp).border(1.dp, Silver.copy(alpha = 0.25f), CircleShape))
        Box(
            Modifier.size(logoSize)
                .graphicsLayer { scaleX = ringScale; scaleY = ringScale }
                .border(2.dp, Silver.copy(alpha = ringAlpha), CircleShape)
        )
        // Silver drop-shadow glow around the (remembered, decoded-once) logo.
        Box(Modifier.size(logoSize).shadow(12.dp, CircleShape, spotColor = Silver.copy(alpha = 0.45f), ambientColor = Silver.copy(alpha = 0.18f))) {
            JdhLogoImage(Modifier.size(logoSize))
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
    listenerStatusRepository: ListenerStatusRepository,
    trainingRepository: TrainingRepository
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var orderPrefill by remember { mutableStateOf<HistoryEntry?>(null) }
    // v1.4.0: settings live on their own screen now, opened from the gear icon
    // in the header. The bottom nav keeps its 5 tabs and is hidden while the
    // settings screen is open.
    var showSettings by remember { mutableStateOf(false) }
    val tabs = listOf(
        TabItem("Home", Icons.Filled.Home),
        TabItem("পণ্য", Icons.Filled.ShoppingBag),
        TabItem("অর্ডার", Icons.Filled.ReceiptLong),
        TabItem("ইতিহাস", Icons.Filled.History),
        TabItem("দোকান", Icons.Filled.Storefront)
    )

    Surface(modifier = Modifier.fillMaxSize(), color = Dark) {
        Column(modifier = Modifier.fillMaxSize()) {
            // v1.3.1: premium header — diagonal silver gradient, glowing logo,
            // letter-spaced title.
            // v1.4.0: a slow silver shine sweeps across the header, and a gear
            // icon opens the separate Settings screen.
            // v1.4.1: COMPACT header. Before: 120dp logo box + 24dp inner padding
            // made the card ~200dp tall and the title column only ~92dp wide on
            // a 360dp screen, so "JDH Fashion" wrapped into "JDH" / "Fas" /
            // "hion". Now: 60dp logo in a 76dp box, 12dp paddings, 26sp title —
            // the card is ~116dp tall and the title column is ~184dp wide, so
            // the title (~169dp) and subtitle both fit on one line. maxLines=1
            // + ellipsis is a safety net for narrower screens.
            val shine = rememberInfiniteTransition(label = "headerShine")
            val shineShift by shine.animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
                label = "shineShift"
            )
            val shineBrush = Brush.linearGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent),
                start = androidx.compose.ui.geometry.Offset(shineShift * 900f - 300f, 0f),
                end = androidx.compose.ui.geometry.Offset(shineShift * 900f + 100f, 300f)
            )
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                    .shadow(10.dp, RoundedCornerShape(20.dp), spotColor = Silver.copy(alpha = 0.28f), ambientColor = Silver.copy(alpha = 0.10f))
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGradient)
                    .background(shineBrush)
                    .border(1.dp, Silver.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PulsingLogo(Modifier.size(76.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "JDH Fashion",
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, letterSpacing = 1.sp),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "ReplyPilot · AI অটো-রিপ্লাই এজেন্ট",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverMid,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { showSettings = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Filled.Settings, contentDescription = "সেটিংস", tint = Silver, modifier = Modifier.size(24.dp))
                    }
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                // v1.4.0: the settings screen fades/slides in over the tabs.
                AnimatedContent(
                    targetState = showSettings,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(300)) + slideInHorizontally(animationSpec = tween(300)) { it / 8 }) togetherWith
                            (fadeOut(animationSpec = tween(200)) + slideOutHorizontally(animationSpec = tween(200)) { -it / 8 })
                    },
                    label = "settingsSwitch"
                ) { settingsOpen ->
                    if (settingsOpen) {
                        SettingsScreen(repository, trainingRepository, scope, onBack = { showSettings = false })
                    } else {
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
                                0 -> HomeTab(repository, shopRepository, historyRepository, ordersRepository, listenerStatusRepository, trainingRepository, onOpenSettings = { showSettings = true })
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
                }
            }
            if (!showSettings) {
                Column {
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(HairlineGradient)
                    )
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
    }
}

@Composable
private fun HomeTab(
    repository: SettingsRepository,
    shopRepository: ShopRepository,
    historyRepository: HistoryRepository,
    ordersRepository: OrdersRepository,
    listenerStatusRepository: ListenerStatusRepository,
    trainingRepository: TrainingRepository,
    onOpenSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    // v1.4.0: Home is a dashboard only — Permissions, Automation Controls and
    // AI Configuration moved to the separate Settings screen (gear icon).
    // Settings are still read here for Test reply (API key / model / prompt).
    val settings by repository.settings.collectAsState(initial = AppSettings())
    val history by historyRepository.entries.collectAsState(initial = emptyList())
    val orders by ordersRepository.orders.collectAsState(initial = emptyList())
    val listenerStatus by listenerStatusRepository.status.collectAsState(initial = ListenerStatus())
    val trainings by trainingRepository.entries.collectAsState(initial = emptyList())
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
    // v1.3.2: result line for the manual "Reconnect" button on the Listener
    // Status card (auto-rebind already happens on every app open / resume).
    var rebindMessage by remember { mutableStateOf("") }
    val context = LocalContext.current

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
                // v1.5.0: metallic gradient section title.
                Text("আজকের হিসাব", style = MaterialTheme.typography.titleLarge.copy(brush = TitleGradient, letterSpacing = 0.5.sp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { StatCard("আজ মেসেজ", todayHistory.size.toString(), Silver) }
                    Box(Modifier.weight(1f)) { StatCard("উত্তর পাঠানো", todaySent.toString(), Green) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { StatCard("ভুল", todayErrors.toString(), Red) }
                    Box(Modifier.weight(1f)) { StatCard("নতুন অর্ডার", newOrders.toString(), Amber) }
                }
                // v1.4.0: how many Q&A pairs the bot has been trained with — opens
                // the Training section inside Settings.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("AI ট্রেনিং: ${trainings.size}টি প্রশ্ন-উত্তর শেখানো আছে", style = MaterialTheme.typography.bodyMedium, color = Silver, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onOpenSettings) { Text("শেখান") }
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
                Text("Xiaomi-তে আপডেটের পর লিসেনার অনেক সময় বন্ধ হয়ে যায় — Notification access OFF/ON করুন, অ্যাপকে ব্যাকগ্রাউন্ডে চলতে দিন (Autostart অন রাখুন)। Autostart ON করুন: Settings → Apps → ReplyPilot → Autostart। আর Recent apps-এ ReplyPilot-এ তালা দিন, নাহলে ফোন ব্যাকগ্রাউন্ড সার্ভিস মেরে ফেলবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard("টেস্ট রিপ্লাই") {
                Text("শুধু টেস্ট — কোনো মেসেজ পাঠানো হবে না। শেখানো উত্তর থাকলে সেটাই দেখাবে, নাহলে AI কী উত্তর দিত তা দেখাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = testMessage, onValueChange = { testMessage = it }, label = { Text("কাস্টমারের মেসেজ লিখুন (যেমন: লাল শার্ট আছে?)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                // v1.4.0: Test reply uses the trained answer first too, so the
                // owner can verify training without sending a real message.
                GradientButton(
                    text = if (testLoading) "ভাবছে…" else "টেস্ট করুন",
                    onClick = {
                        if (testMessage.isBlank() || testLoading) return@GradientButton
                        testLoading = true
                        testResult = ""
                        scope.launch {
                            val resultText = try {
                                val trainedMatch = findTrainedAnswer(testMessage.trim(), trainings)
                                if (trainedMatch != null) {
                                    "শেখানো উত্তর: ${trainedMatch.answer}"
                                } else {
                                    val shop = shopRepository.currentShopInfo()
                                    val prods = shopRepository.currentProducts()
                                    val prompt = buildEffectivePrompt(prods, shop, trainings)
                                    val custom = settings.systemPrompt.trim()
                                    val effective = if (custom.isNotBlank() && custom != GENERIC_SYSTEM_PROMPT) "$prompt\n\nAdditional instructions from the owner:\n$custom" else prompt
                                    aiClient.generateReply(settings, "test-thread", SupportedPlatform.TIKTOK, false, "Test", testMessage.trim(), effective)
                                        .fold(onSuccess = { it }, onFailure = { "ভুল: ${it.message}" })
                                }
                            } catch (e: Exception) {
                                "ভুল: ${e.message}"
                            }
                            testResult = resultText
                            testLoading = false
                        }
                    },
                    enabled = !testLoading,
                    modifier = Modifier.fillMaxWidth()
                )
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
        item { Text("ReplyPilot AI · v1.5.1 · Android 8.0+", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
