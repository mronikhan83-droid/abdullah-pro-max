package com.replypilot.ai.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.historyStore by preferencesDataStore(name = "replypilot_history")

/** Status: SENT, ERROR, HANDOVER, CLOSED */
data class HistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val timeMillis: Long = System.currentTimeMillis(),
    val platform: String = "",
    val sender: String = "",
    val text: String = "",
    val reply: String = "",
    val status: String = "SENT"
)

class HistoryRepository(private val context: Context) {
    private object Keys {
        val entries = stringPreferencesKey("history_json")
    }

    val entries: Flow<List<HistoryEntry>> = context.historyStore.data.map { prefs: Preferences ->
        val raw = prefs[Keys.entries].orEmpty()
        if (raw.isBlank()) emptyList() else parse(raw)
    }.flowOn(Dispatchers.IO)

    suspend fun add(entry: HistoryEntry) {
        val current = entries.first()
        val updated = (listOf(entry) + current).take(MAX_ENTRIES)
        replaceLocal(updated)
        if (entry.status != "SKIPPED") SupabaseSync.get(context).markChanged(SupabaseSync.KIND_HISTORY)
    }

    suspend fun replaceLocal(list: List<HistoryEntry>) {
        context.historyStore.edit { prefs: MutablePreferences -> prefs[Keys.entries] = toJson(list) }
    }

    suspend fun clear() {
        replaceLocal(emptyList())
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_HISTORY)
    }

    private fun parse(raw: String): List<HistoryEntry> {
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.optJSONObject(i) ?: JSONObject()
                HistoryEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    timeMillis = o.optLong("time", 0L),
                    platform = o.optString("platform", ""),
                    sender = o.optString("sender", ""),
                    text = o.optString("text", ""),
                    reply = o.optString("reply", ""),
                    status = o.optString("status", "SENT")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun toJson(list: List<HistoryEntry>): String {
        val array = JSONArray()
        list.forEach { e ->
            array.put(JSONObject().apply {
                put("id", e.id)
                put("time", e.timeMillis)
                put("platform", e.platform)
                put("sender", e.sender)
                put("text", e.text)
                put("reply", e.reply)
                put("status", e.status)
            })
        }
        return array.toString()
    }

    companion object {
        const val MAX_ENTRIES = 100
    }
}
