package com.replypilot.ai.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.replypilot.ai.model.SupportedPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.replyPilotStore by preferencesDataStore(name = "replypilot_settings")

/** The factory default system prompt. A saved prompt equal to this is treated as "no custom instructions". */
const val GENERIC_SYSTEM_PROMPT = "You are a helpful, natural, concise messaging assistant. Reply in the language and tone used by the sender. Do not claim to be the account owner or make commitments on their behalf. If a message requires sensitive judgment, ask the sender to wait for the account owner."

data class AppSettings(
    val masterEnabled: Boolean = false,
    val whatsappEnabled: Boolean = true,
    val whatsappBusinessEnabled: Boolean = true,
    val messengerEnabled: Boolean = true,
    val telegramEnabled: Boolean = true,
    val tiktokEnabled: Boolean = true,
    val whatsappGroupChatsEnabled: Boolean = true,
    val groupReplyMode: String = "ALL_MESSAGES",
    val groupTriggerKeyword: String = "",
    val apiBaseUrl: String = "https://openrouter.ai/api/v1/chat/completions",
    val apiKey: String = "",
    val modelName: String = "google/gemini-2.5-flash",
    val systemPrompt: String = GENERIC_SYSTEM_PROMPT,
    val replyDelayMs: Long = 2500L,
    val ignoredContactsCsv: String = "",
    // v1.5.1: keep the foreground keep-alive service running so MIUI cannot
    // silently kill the listener. Default ON — the owner can turn it off in
    // Settings ("ব্যাকগ্রাউন্ডে সবসময় চালু রাখুন").
    val keepAliveEnabled: Boolean = true
) {
    fun isPlatformEnabled(platform: SupportedPlatform): Boolean = when (platform) {
        SupportedPlatform.WHATSAPP -> whatsappEnabled
        SupportedPlatform.WHATSAPP_BUSINESS -> whatsappBusinessEnabled
        SupportedPlatform.MESSENGER -> messengerEnabled
        SupportedPlatform.TELEGRAM -> telegramEnabled
        SupportedPlatform.TIKTOK -> tiktokEnabled
    }
}

class SettingsRepository(private val context: Context) {
    private object Keys {
        val master = booleanPreferencesKey("masterEnabled")
        val whatsapp = booleanPreferencesKey("whatsappEnabled")
        val business = booleanPreferencesKey("whatsappBusinessEnabled")
        val messenger = booleanPreferencesKey("messengerEnabled")
        val telegram = booleanPreferencesKey("telegramEnabled")
        val tiktok = booleanPreferencesKey("tiktokEnabled")
        val groups = booleanPreferencesKey("whatsappGroupChatsEnabled")
        val groupMode = stringPreferencesKey("groupReplyMode")
        val keyword = stringPreferencesKey("groupTriggerKeyword")
        val baseUrl = stringPreferencesKey("apiBaseUrl")
        val apiKey = stringPreferencesKey("apiKey")
        val model = stringPreferencesKey("modelName")
        val prompt = stringPreferencesKey("systemPrompt")
        val delay = longPreferencesKey("replyDelayMs")
        val ignored = stringPreferencesKey("ignoredContactsCsv")
        val keepAlive = booleanPreferencesKey("keepAliveEnabled")
    }

    val settings: Flow<AppSettings> = context.replyPilotStore.data.map { p ->
        AppSettings(
            masterEnabled = p[Keys.master] ?: false,
            whatsappEnabled = p[Keys.whatsapp] ?: true,
            whatsappBusinessEnabled = p[Keys.business] ?: true,
            messengerEnabled = p[Keys.messenger] ?: true,
            telegramEnabled = p[Keys.telegram] ?: true,
            tiktokEnabled = p[Keys.tiktok] ?: true,
            whatsappGroupChatsEnabled = p[Keys.groups] ?: true,
            groupReplyMode = p[Keys.groupMode] ?: "ALL_MESSAGES",
            groupTriggerKeyword = p[Keys.keyword] ?: "",
            apiBaseUrl = p[Keys.baseUrl] ?: "https://openrouter.ai/api/v1/chat/completions",
            apiKey = p[Keys.apiKey] ?: "",
            modelName = p[Keys.model] ?: "google/gemini-2.5-flash",
            systemPrompt = p[Keys.prompt] ?: AppSettings().systemPrompt,
            replyDelayMs = p[Keys.delay] ?: 2500L,
            ignoredContactsCsv = p[Keys.ignored] ?: "",
            keepAliveEnabled = p[Keys.keepAlive] ?: true
        )
    }.catch {
        // v1.3.1: a corrupt/unreadable settings file must not silently kill
        // processNotification() (its .first() would throw before any skip or
        // History entry). Fall back to defaults — Master OFF — which the service
        // then logs visibly as a SKIPPED entry instead of dying with no trace.
        emit(AppSettings())
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.replyPilotStore.edit { prefs ->
            val old = AppSettings(
                masterEnabled = prefs[Keys.master] ?: false,
                whatsappEnabled = prefs[Keys.whatsapp] ?: true,
                whatsappBusinessEnabled = prefs[Keys.business] ?: true,
                messengerEnabled = prefs[Keys.messenger] ?: true,
                telegramEnabled = prefs[Keys.telegram] ?: true,
                tiktokEnabled = prefs[Keys.tiktok] ?: true,
                whatsappGroupChatsEnabled = prefs[Keys.groups] ?: true,
                groupReplyMode = prefs[Keys.groupMode] ?: "ALL_MESSAGES",
                groupTriggerKeyword = prefs[Keys.keyword] ?: "",
                apiBaseUrl = prefs[Keys.baseUrl] ?: AppSettings().apiBaseUrl,
                apiKey = prefs[Keys.apiKey] ?: "",
                modelName = prefs[Keys.model] ?: AppSettings().modelName,
                systemPrompt = prefs[Keys.prompt] ?: AppSettings().systemPrompt,
                replyDelayMs = prefs[Keys.delay] ?: 2500L,
                ignoredContactsCsv = prefs[Keys.ignored] ?: "",
                keepAliveEnabled = prefs[Keys.keepAlive] ?: true
            )
            val s = transform(old)
            prefs[Keys.master] = s.masterEnabled
            prefs[Keys.whatsapp] = s.whatsappEnabled
            prefs[Keys.business] = s.whatsappBusinessEnabled
            prefs[Keys.messenger] = s.messengerEnabled
            prefs[Keys.telegram] = s.telegramEnabled
            prefs[Keys.tiktok] = s.tiktokEnabled
            prefs[Keys.groups] = s.whatsappGroupChatsEnabled
            prefs[Keys.groupMode] = s.groupReplyMode
            prefs[Keys.keyword] = s.groupTriggerKeyword
            prefs[Keys.baseUrl] = s.apiBaseUrl
            prefs[Keys.apiKey] = s.apiKey
            prefs[Keys.model] = s.modelName
            prefs[Keys.prompt] = s.systemPrompt
            prefs[Keys.delay] = s.replyDelayMs
            prefs[Keys.ignored] = s.ignoredContactsCsv
            prefs[Keys.keepAlive] = s.keepAliveEnabled
        }
    }
}
