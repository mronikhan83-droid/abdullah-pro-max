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
import java.util.Locale
import java.util.UUID

private val Context.trainingStore by preferencesDataStore(name = "replypilot_training")

/** One owner-taught question → answer pair. */
data class TrainedAnswer(
    val id: String = UUID.randomUUID().toString(),
    val question: String = "",
    val answer: String = ""
)

/**
 * v1.4.0: built-in trained answers, used only while the owner has not saved any
 * of their own. "লাল শার্ট কত" is deliberately NOT seeded — product data already
 * answers it; these two cover things the shop data does not know.
 */
fun defaultTrainedAnswers(): List<TrainedAnswer> = listOf(
    TrainedAnswer(id = "train-shop-where", question = "দোকান কোথায়", answer = "দোকানের ঠিকানা মালিক শীঘ্রই জানাবেন।"),
    TrainedAnswer(id = "train-delivery-charge", question = "ডেলিভারি চার্জ কত", answer = "ঢাকায় ডেলিভারি ৳৬০, ঢাকার বাইরে ৳১২০।")
)

class TrainingRepository(private val context: Context) {
    private object Keys {
        val entries = stringPreferencesKey("training_json")
    }

    val entries: Flow<List<TrainedAnswer>> = context.trainingStore.data.map { prefs: Preferences ->
        val raw = prefs[Keys.entries].orEmpty()
        if (raw.isBlank()) defaultTrainedAnswers() else parse(raw)
    }.flowOn(Dispatchers.IO)

    suspend fun currentEntries(): List<TrainedAnswer> = entries.first()

    suspend fun save(list: List<TrainedAnswer>) {
        saveLocal(list)
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_TRAINING)
    }

    suspend fun saveLocal(list: List<TrainedAnswer>) {
        context.trainingStore.edit { prefs: MutablePreferences -> prefs[Keys.entries] = toJson(list) }
    }

    suspend fun savedEntriesOrNull(): List<TrainedAnswer>? {
        val raw = context.trainingStore.data.first()[Keys.entries].orEmpty()
        return if (raw.isBlank()) null else parse(raw)
    }

    suspend fun add(entry: TrainedAnswer) {
        save(currentEntries() + entry)
    }

    suspend fun update(entry: TrainedAnswer) {
        save(currentEntries().map { if (it.id == entry.id) entry else it })
    }

    suspend fun delete(id: String) {
        save(currentEntries().filter { it.id != id })
    }

    /** Reset to the built-in defaults: clears the saved list, the flow falls back to defaults. */
    suspend fun resetToDefaults() {
        context.trainingStore.edit { prefs: MutablePreferences -> prefs.remove(Keys.entries) }
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_TRAINING)
    }

    private fun parse(raw: String): List<TrainedAnswer> {
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.optJSONObject(i) ?: JSONObject()
                TrainedAnswer(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    question = o.optString("question", ""),
                    answer = o.optString("answer", "")
                )
            }.filter { it.question.isNotBlank() && it.answer.isNotBlank() }
        } catch (e: Exception) {
            defaultTrainedAnswers()
        }
    }

    private fun toJson(list: List<TrainedAnswer>): String {
        val array = JSONArray()
        list.forEach { e ->
            array.put(JSONObject().apply {
                put("id", e.id)
                put("question", e.question)
                put("answer", e.answer)
            })
        }
        return array.toString()
    }
}

/** Normalise a message/question for matching: lowercase, trim, collapse spaces, drop trailing punctuation. */
fun normalizeQuestion(text: String): String {
    return text.lowercase(Locale.getDefault())
        .trim()
        .replace(Regex("\\s+"), " ")
        .trim('?', '।', '.', '!', ' ')
}

/**
 * Find the trained answer for an incoming message. An exact match wins; otherwise
 * the longest trained question (at least 3 characters) that appears inside the
 * message wins, so "দোকান কোথায়?" and "আপনাদের দোকান কোথায়" both match
 * "দোকান কোথায়".
 */
fun findTrainedAnswer(message: String, entries: List<TrainedAnswer>): TrainedAnswer? {
    val norm = normalizeQuestion(message)
    if (norm.isBlank()) return null
    entries.firstOrNull { normalizeQuestion(it.question) == norm }?.let { return it }
    return entries
        .mapNotNull { entry ->
            val q = normalizeQuestion(entry.question)
            if (q.length >= 3 && norm.contains(q)) entry to q.length else null
        }
        .maxByOrNull { it.second }?.first
}

/** Prompt section appended to the AI system prompt so the model also knows the trained answers (for paraphrased questions). */
fun trainingPromptSection(entries: List<TrainedAnswer>): String {
    if (entries.isEmpty()) return ""
    val sb = StringBuilder()
    sb.append("\n\nOwner's trained answers — use these exact answers when the customer asks the matching question:\n")
    entries.forEach { e ->
        sb.append("- Q: ${e.question}\n  A: ${e.answer}\n")
    }
    return sb.toString()
}
