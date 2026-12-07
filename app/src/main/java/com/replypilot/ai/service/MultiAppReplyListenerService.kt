package com.replypilot.ai.service

import android.app.Notification
import android.app.Notification.Action
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.replypilot.ai.data.AppSettings
import com.replypilot.ai.data.GENERIC_SYSTEM_PROMPT
import com.replypilot.ai.data.HistoryEntry
import com.replypilot.ai.data.HistoryRepository
import com.replypilot.ai.data.ListenerStatusRepository
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.data.ShopRepository
import com.replypilot.ai.data.TrainingRepository
import com.replypilot.ai.data.buildEffectivePrompt
import com.replypilot.ai.data.findTrainedAnswer
import com.replypilot.ai.model.SupportedPlatform
import com.replypilot.ai.network.AiReplyClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale

object ActivityFeed {
    private val lock = Any()
    private val entries = ArrayDeque<String>()
    // v1.3.1: several screens can listen at once (Home AND History). The old
    // single `listener` var meant only the History tab ever saw the log, and only
    // while that tab was open — Home showed nothing, so "Service error" and skip
    // lines were invisible on the phone. Listeners are invoked synchronously, so
    // each one must post to the main thread itself (as the screens do).
    private val listeners = mutableSetOf<(List<String>) -> Unit>()
    // v1.3.2: optional persister, set by the service (it owns the
    // ListenerStatusRepository). Every line added to the in-memory feed is also
    // persisted (last 30), so the log survives a process restart instead of
    // showing "0 events" after reopening the app. Null when the service is not
    // running — add() must never crash because of it.
    @Volatile var persister: ((String) -> Unit)? = null
    fun addListener(listener: (List<String>) -> Unit) {
        synchronized(lock) { listeners.add(listener) }
    }
    fun removeListener(listener: (List<String>) -> Unit) {
        synchronized(lock) { listeners.remove(listener) }
    }
    fun add(message: String) {
        val line = "[${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}] $message"
        val (snapshot, currentListeners) = synchronized(lock) {
            entries.addFirst(line)
            while (entries.size > 100) entries.removeLast()
            entries.toList() to listeners.toList()
        }
        currentListeners.forEach { it(snapshot) }
        try { persister?.invoke(line) } catch (e: Exception) { /* persistence is diagnostic only */ }
    }
    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }
}

class MultiAppReplyListenerService : NotificationListenerService() {
    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(serviceJob + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var shopRepository: ShopRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var listenerStatusRepository: ListenerStatusRepository
    private lateinit var trainingRepository: TrainingRepository
    private val aiClient = AiReplyClient()
    private val dedupe = LinkedHashMap<String, Long>()
    private val threadCooldown = mutableMapOf<String, Long>()
    private val guard = Any()

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        shopRepository = ShopRepository(applicationContext)
        historyRepository = HistoryRepository(applicationContext)
        listenerStatusRepository = ListenerStatusRepository(applicationContext)
        trainingRepository = TrainingRepository(applicationContext)
        // v1.3.2: persist every feed line so the live log survives a restart.
        ActivityFeed.persister = { line ->
            scope.launch {
                try { listenerStatusRepository.appendLog(line) } catch (e: Exception) { /* diagnostic only */ }
            }
        }
    }

    override fun onDestroy() {
        ActivityFeed.persister = null
        serviceJob.cancel()
        super.onDestroy()
    }

    /**
     * v1.3.1: the system calls these when the listener actually binds / unbinds.
     * On Xiaomi/MIUI the binding often dies after an app update while the settings
     * screen still shows "Enabled" — persisting the real state makes that visible
     * on Home instead of leaving an empty History with no explanation.
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        scope.launch {
            try {
                listenerStatusRepository.setConnected(true)
                ActivityFeed.add("Listener connected — ready to read notifications")
            } catch (e: Exception) {
                ActivityFeed.add("Listener status save failed: ${e.message}")
            }
            // v1.5.1: the listener is alive right now — anchor the keep-alive
            // foreground service to it, so the process is not killed again
            // minutes later. Best effort only: if the toggle is OFF or the
            // system refuses a background foreground-service start, the
            // listener itself still works; the log line explains it.
            try {
                if (settingsRepository.settings.first().keepAliveEnabled) KeepAliveService.start(applicationContext)
            } catch (e: Exception) {
                ActivityFeed.add("Keep-alive start failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        scope.launch {
            try {
                listenerStatusRepository.setConnected(false)
                ActivityFeed.add("Listener disconnected — toggle notification access OFF then ON, then restart the phone")
            } catch (e: Exception) {
                ActivityFeed.add("Listener status save failed: ${e.message}")
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!::settingsRepository.isInitialized) return
        scope.launch {
            try {
                // v1.3.1: record EVERY posted notification (any package) before any
                // filtering. If a TikTok message arrives but this never changes, the
                // listener binding is dead — no reply code ever ran.
                if (::listenerStatusRepository.isInitialized) {
                    try { listenerStatusRepository.recordSeen(sbn.packageName) } catch (e: Exception) { /* status is diagnostic only */ }
                }
                processNotification(sbn)
            } catch (e: Exception) {
                ActivityFeed.add("Service error: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Send [reply] through the notification's inline-reply action. Returns true if sent. */
    private fun sendViaRemoteInput(replyAction: Action, remoteInputs: List<RemoteInput>, reply: String): Boolean {
        return try {
            val intent = Intent()
            val bundle = Bundle().apply { putCharSequence(remoteInputs[0].resultKey, reply) }
            RemoteInput.addResultsToIntent(remoteInputs.toTypedArray(), intent, bundle)
            replyAction.actionIntent.send(this, 0, intent)
            true
        } catch (e: PendingIntent.CanceledException) {
            ActivityFeed.add("Reply action expired: ${e.message}")
            false
        } catch (e: Exception) {
            ActivityFeed.add("Reply failed: ${e.message}")
            false
        }
    }

    private suspend fun saveHistory(platform: SupportedPlatform, sender: String, text: String, reply: String, status: String) {
        try {
            historyRepository.add(
                HistoryEntry(
                    platform = platform.displayName,
                    sender = sender,
                    text = text,
                    reply = reply,
                    status = status
                )
            )
        } catch (e: Exception) {
            ActivityFeed.add("History save failed: ${e.message}")
        }
    }

    /**
     * v1.3.0: NO silent returns any more. Every notification from a supported app that
     * does not get a reply is logged to the live feed AND saved in History with status
     * SKIPPED and the reason, so the owner can see in the History tab exactly why a
     * message got no reply (Master off, no reply action, duplicate, ...). The only
     * silent return left is for packages that are not supported at all — the listener
     * sees every notification on the phone, and logging those would flood the feed.
     */
    private suspend fun skip(platform: SupportedPlatform, sender: String, text: String, reason: String) {
        val who = if (sender.isNotBlank()) "$sender · " else ""
        val what = if (text.isNotBlank()) " — \"$text\"" else ""
        ActivityFeed.add("${platform.displayName} · ${who}Skipped: $reason$what")
        if (sender.isNotBlank() || text.isNotBlank()) {
            saveHistory(platform, sender.ifBlank { platform.displayName }, text, reason, "SKIPPED")
        }
    }

    /** One extracted chat message: who sent it and what it says. */
    private data class ExtractedMessage(val sender: String, val text: String)

    /**
     * v1.3.0: grouped / MessagingStyle notifications often have a BLANK EXTRA_TEXT —
     * the real messages live in EXTRA_MESSAGES, EXTRA_TEXT_LINES, EXTRA_BIG_TEXT or
     * EXTRA_SUMMARY_TEXT. v1.2.0 only read EXTRA_TEXT, so grouped TikTok messages
     * (e.g. 6 identical messages shown as 3 rows + "+3") were dropped silently.
     * Tries, in order: EXTRA_TEXT, EXTRA_MESSAGES (last message), EXTRA_TEXT_LINES
     * (last non-blank line), EXTRA_BIG_TEXT, EXTRA_SUMMARY_TEXT.
     */
    private fun extractMessage(extras: Bundle): ExtractedMessage? {
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val plain = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (plain.isNotBlank()) return ExtractedMessage(title, plain)

        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (messages != null) {
            for (i in messages.indices.reversed()) {
                val m = messages[i] as? Notification.MessagingStyle.Message ?: continue
                val t = m.text?.toString()?.trim().orEmpty()
                if (t.isNotBlank()) {
                    val s = m.sender?.toString()?.trim().orEmpty()
                    return ExtractedMessage(if (s.isNotBlank()) s else title, t)
                }
            }
        }
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lines != null) {
            for (i in lines.indices.reversed()) {
                val t = lines[i]?.toString()?.trim().orEmpty()
                if (t.isNotBlank()) return ExtractedMessage(title, t)
            }
        }
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (big.isNotBlank()) return ExtractedMessage(title, big)
        val summary = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim().orEmpty()
        if (summary.isNotBlank()) return ExtractedMessage(title, summary)
        return null
    }

    /**
     * v1.3.0: single-word handover keywords are matched as WHOLE WORDS, multi-word
     * phrases as substrings. v1.2.0 used substring matching for everything, so the
     * short keyword "কল" falsely matched inside "সকাল", "বিকাল" etc. and those
     * innocent messages got no reply.
     */
    private fun matchesHandover(text: String, keywords: List<String>): Boolean {
        val lower = text.lowercase(Locale.getDefault())
        val tokens = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        return keywords.any { raw ->
            val k = raw.lowercase(Locale.getDefault()).trim()
            if (k.isBlank()) false
            else if (k.contains(' ')) lower.contains(k)
            else tokens.any { it == k }
        }
    }

    private suspend fun processNotification(sbn: StatusBarNotification) {
        val platform = SupportedPlatform.fromPackage(sbn.packageName) ?: return
        // v1.3.1: the settings flow now .catch-es to defaults, but never let an
        // unreadable settings store kill the notification silently — fall back to
        // defaults and say so in the (now visible) log instead of dying before
        // any skip/History entry, which is exactly the empty-History symptom.
        val settings = try {
            settingsRepository.settings.first()
        } catch (e: Exception) {
            ActivityFeed.add("${platform.displayName} · Settings unreadable (${e.message ?: e.javaClass.simpleName}) — using defaults, Master OFF")
            AppSettings()
        }
        val notification = sbn.notification
        if (notification == null) {
            ActivityFeed.add("${platform.displayName} · Skipped: empty notification (no content)")
            return
        }
        val isSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val extras = notification.extras
        if (extras == null) {
            ActivityFeed.add("${platform.displayName} · Skipped: notification has no extras")
            return
        }
        // Extract the message BEFORE any skip decision, so every skip can name the sender/text.
        val extracted = extractMessage(extras)
        val sender = extracted?.sender.orEmpty()
        val text = extracted?.text.orEmpty()

        if (!settings.masterEnabled) {
            skip(platform, sender, text, "Master automation is OFF — turn it on in Home, then Save Settings")
            return
        }
        if (!settings.isPlatformEnabled(platform)) {
            skip(platform, sender, text, "${platform.displayName} is OFF in Automation Controls")
            return
        }
        if (isOngoing) {
            skip(platform, sender, text, "Ongoing notification (not a message)")
            return
        }
        val replyAction = notification.actions?.firstOrNull { action ->
            !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null
        }
        if (replyAction == null) {
            // v1.3.0: a group summary has no reply action of its own — say so instead
            // of dropping it silently. Child notifications carry the reply action.
            val why = if (isSummary) "Group summary, no inline-reply action (the single message below it carries the reply action)"
                else "No inline-reply action on this notification — ${platform.displayName} did not offer Reply"
            skip(platform, sender, text, why)
            return
        }
        val remoteInputs = replyAction.remoteInputs
        if (remoteInputs == null || remoteInputs.isEmpty()) {
            skip(platform, sender, text, "Reply action has no RemoteInput")
            return
        }
        if (sender.isBlank() || text.isBlank()) {
            skip(platform, sender, text, "Empty message text (grouped notification with no readable text)")
            return
        }

        val titleHasGroupPattern = sender.contains(": ")
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || titleHasGroupPattern
        val groupName = if (titleHasGroupPattern) sender.substringBefore(": ").trim() else sender
        val senderName = if (titleHasGroupPattern) sender.substringAfter(": ").trim() else sender
        if (isGroup && (platform == SupportedPlatform.WHATSAPP || platform == SupportedPlatform.WHATSAPP_BUSINESS)) {
            if (!settings.whatsappGroupChatsEnabled) {
                skip(platform, senderName, text, "WhatsApp group chats are OFF")
                return
            }
            if (settings.groupReplyMode == "ONLY_WHEN_MENTIONED") {
                val keyword = settings.groupTriggerKeyword.trim()
                if (keyword.isNotBlank() && !text.contains(keyword, ignoreCase = true)) {
                    skip(platform, senderName, text, "Group message, mention-only mode, trigger keyword not in message")
                    return
                }
                if (keyword.isBlank() && !text.contains('@')) {
                    skip(platform, senderName, text, "Group message, mention-only mode, no @mention in message")
                    return
                }
            }
        }
        val ignored = settings.ignoredContactsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (ignored.any { sender.contains(it, true) || text.contains(it, true) }) {
            skip(platform, senderName, text, "Sender/message is in the ignored list")
            return
        }

        // Dedupe/cooldown are decided inside the lock, but skip() is a suspend
        // function and cannot run inside synchronized() — so decide here, log after.
        val dedupeKey = "${sbn.packageName}|$sender|$text"
        val now = System.currentTimeMillis()
        val threadKey = if (isGroup) "${platform.name}_$groupName" else "${platform.name}_$sender"
        val (isDuplicate, isCoolingDown) = synchronized(guard) {
            val iterator = dedupe.entries.iterator()
            while (iterator.hasNext()) if (now - iterator.next().value > 30_000L) iterator.remove()
            val dup = dedupe.containsKey(dedupeKey)
            val last = threadCooldown[threadKey] ?: 0L
            val cooling = now - last < 4_000L
            if (!dup && !cooling) {
                dedupe[dedupeKey] = now
                threadCooldown[threadKey] = now
            }
            while (dedupe.size > 300) dedupe.remove(dedupe.entries.first().key)
            dup to cooling
        }
        if (isDuplicate) {
            skip(platform, sender, text, "Duplicate message (same text within 30s) — already handled")
            return
        }
        if (isCoolingDown) {
            skip(platform, sender, text, "Too soon — 4s cooldown for this chat")
            return
        }
        val contextLabel = if (isGroup) "Group: $groupName | Sender: $senderName" else senderName

        // Supabase: refresh shop data if stale (max 5s wait; falls back to the local copy).
        try {
            withTimeoutOrNull(5_000L) { com.replypilot.ai.data.SupabaseSync.get(applicationContext).pullIfStale(60_000L) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { /* offline: use the local copy */ }

        // Shop data is needed for handover keywords, closed hours and the prompt.
        val shopInfo = try { shopRepository.currentShopInfo() } catch (e: Exception) { null }
        val products = try { shopRepository.currentProducts() } catch (e: Exception) { emptyList() }

        // 1) Human handover: the customer asked for a person — never let the AI answer.
        val handoverKeywords = (shopInfo?.handoverKeywords.orEmpty())
            .split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (matchesHandover(text, handoverKeywords)) {
            ActivityFeed.add("${platform.displayName} · $contextLabel · Handover — owner needs to reply")
            saveHistory(platform, senderName, text, "Handover — owner needs to reply", "HANDOVER")
            return
        }

        // 2) Closed hours: reply with the fixed closed message, no AI call.
        if (shopInfo != null) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hour < shopInfo.openHour || hour >= shopInfo.closeHour) {
                val closed = shopInfo.closedMessage.trim().ifBlank { "দোকান এখন বন্ধ আছে। দোকান খুললে মালিক শীঘ্রই উত্তর দেবেন।" }
                delay(settings.replyDelayMs.coerceIn(0L, 60_000L))
                if (sendViaRemoteInput(replyAction, remoteInputs.toList(), closed)) {
                    ActivityFeed.add("${platform.displayName} · $contextLabel → $text → Sent (closed): $closed")
                    saveHistory(platform, senderName, text, closed, "CLOSED")
                }
                return
            }
        }

        // 2b) Trained answers (v1.4.0 AI Training): an owner-taught Q&A wins over
        // the AI — instant, no API call, the exact answer every time. Reply
        // order is handover → closed hours → trained answer → AI.
        val trained = try { trainingRepository.currentEntries() } catch (e: Exception) { emptyList() }
        val trainedMatch = findTrainedAnswer(text, trained)
        if (trainedMatch != null) {
            delay(settings.replyDelayMs.coerceIn(0L, 60_000L))
            if (sendViaRemoteInput(replyAction, remoteInputs.toList(), trainedMatch.answer)) {
                ActivityFeed.add("${platform.displayName} · $contextLabel → $text → Sent (trained answer): ${trainedMatch.answer}")
                saveHistory(platform, senderName, text, trainedMatch.answer, "SENT")
            }
            return
        }

        // 3) Normal AI reply, with the prompt built from live products + shop info.
        val effectivePrompt = if (shopInfo != null) {
            val base = buildEffectivePrompt(products, shopInfo, trained)
            val custom = settings.systemPrompt.trim()
            if (custom.isNotBlank() && custom != GENERIC_SYSTEM_PROMPT) {
                "$base\n\nAdditional instructions from the owner:\n$custom"
            } else base
        } else null
        ActivityFeed.add("${platform.displayName} · $contextLabel → $text · generating reply")
        val result = aiClient.generateReply(settings, threadKey, platform, isGroup, contextLabel, text, effectivePrompt)
        val reply = result.getOrElse { error ->
            ActivityFeed.add("${platform.displayName} · $contextLabel · AI error: ${error.message}")
            saveHistory(platform, senderName, text, error.message.orEmpty(), "ERROR")
            return
        }
        delay(settings.replyDelayMs.coerceIn(0L, 60_000L))
        if (sendViaRemoteInput(replyAction, remoteInputs.toList(), reply)) {
            ActivityFeed.add("${platform.displayName} · $contextLabel → $text → Sent: $reply")
            saveHistory(platform, senderName, text, reply, "SENT")
        }
    }
}
