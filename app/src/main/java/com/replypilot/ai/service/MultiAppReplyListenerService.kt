package com.replypilot.ai.service

import android.app.Notification
import android.app.Notification.Action
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.replypilot.ai.data.GENERIC_SYSTEM_PROMPT
import com.replypilot.ai.data.HistoryEntry
import com.replypilot.ai.data.HistoryRepository
import com.replypilot.ai.data.SettingsRepository
import com.replypilot.ai.data.ShopRepository
import com.replypilot.ai.data.buildEffectivePrompt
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
    @Volatile var listener: ((List<String>) -> Unit)? = null
    fun add(message: String) {
        val snapshot = synchronized(lock) {
            entries.addFirst("[${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}] $message")
            while (entries.size > 100) entries.removeLast()
            entries.toList()
        }
        listener?.invoke(snapshot)
    }
    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }
}

class MultiAppReplyListenerService : NotificationListenerService() {
    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(serviceJob + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var shopRepository: ShopRepository
    private lateinit var historyRepository: HistoryRepository
    private val aiClient = AiReplyClient()
    private val dedupe = LinkedHashMap<String, Long>()
    private val threadCooldown = mutableMapOf<String, Long>()
    private val guard = Any()

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        shopRepository = ShopRepository(applicationContext)
        historyRepository = HistoryRepository(applicationContext)
    }

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!::settingsRepository.isInitialized) return
        scope.launch {
            try {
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

    private suspend fun processNotification(sbn: StatusBarNotification) {
        val platform = SupportedPlatform.fromPackage(sbn.packageName) ?: return
        val settings = settingsRepository.settings.first()
        if (!settings.masterEnabled || !settings.isPlatformEnabled(platform)) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        val replyAction = notification.actions?.firstOrNull { action ->
            !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null
        } ?: return
        val remoteInputs = replyAction.remoteInputs ?: return
        if (remoteInputs.isEmpty()) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() || text.isBlank()) return

        val titleHasGroupPattern = title.contains(": ")
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || titleHasGroupPattern
        val groupName = if (titleHasGroupPattern) title.substringBefore(": ").trim() else title
        val senderName = if (titleHasGroupPattern) title.substringAfter(": ").trim() else title
        if (isGroup && (platform == SupportedPlatform.WHATSAPP || platform == SupportedPlatform.WHATSAPP_BUSINESS)) {
            if (!settings.whatsappGroupChatsEnabled) return
            if (settings.groupReplyMode == "ONLY_WHEN_MENTIONED") {
                val keyword = settings.groupTriggerKeyword.trim()
                if (keyword.isNotBlank() && !text.contains(keyword, ignoreCase = true)) return
                if (keyword.isBlank() && !text.contains('@')) return
            }
        }
        val ignored = settings.ignoredContactsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (ignored.any { title.contains(it, true) || text.contains(it, true) }) return

        val dedupeKey = "${sbn.packageName}|$title|$text"
        val now = System.currentTimeMillis()
        val threadKey = if (isGroup) "${platform.name}_$groupName" else "${platform.name}_$title"
        synchronized(guard) {
            val iterator = dedupe.entries.iterator()
            while (iterator.hasNext()) if (now - iterator.next().value > 30_000L) iterator.remove()
            if (dedupe.containsKey(dedupeKey)) return
            val last = threadCooldown[threadKey] ?: 0L
            if (now - last < 4_000L) return
            dedupe[dedupeKey] = now
            threadCooldown[threadKey] = now
            while (dedupe.size > 300) dedupe.remove(dedupe.entries.first().key)
        }
        val contextLabel = if (isGroup) "Group: $groupName | Sender: $senderName" else senderName

        // Shop data is needed for handover keywords, closed hours and the prompt.
        val shopInfo = try { shopRepository.currentShopInfo() } catch (e: Exception) { null }
        val products = try { shopRepository.currentProducts() } catch (e: Exception) { emptyList() }

        // 1) Human handover: the customer asked for a person — never let the AI answer.
        val handoverKeywords = (shopInfo?.handoverKeywords.orEmpty())
            .split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (handoverKeywords.any { text.contains(it, ignoreCase = true) }) {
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

        // 3) Normal AI reply, with the prompt built from live products + shop info.
        val effectivePrompt = if (shopInfo != null) {
            val base = buildEffectivePrompt(products, shopInfo)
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
