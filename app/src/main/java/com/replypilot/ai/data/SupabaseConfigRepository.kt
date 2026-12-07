package com.replypilot.ai.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.supabaseStore by preferencesDataStore(name = "replypilot_supabase")

/** Supabase connection + sign-in state. The password is never stored; only the tokens. */
data class SupabaseConfig(
    val url: String = "",
    val anonKey: String = "",
    val email: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
    val dirty: Set<String> = emptySet(),
    val lastSyncMs: Long = 0L,
    val lastError: String = ""
) {
    val configured: Boolean get() = url.isNotBlank() && anonKey.isNotBlank()
    val signedIn: Boolean get() = configured && refreshToken.isNotBlank()
}

class SupabaseConfigRepository(private val context: Context) {
    private object Keys {
        val url = stringPreferencesKey("url")
        val anon = stringPreferencesKey("anonKey")
        val email = stringPreferencesKey("email")
        val access = stringPreferencesKey("accessToken")
        val refresh = stringPreferencesKey("refreshToken")
        val expires = longPreferencesKey("expiresAtMs")
        val dirty = stringPreferencesKey("dirtyCsv")
        val lastSync = longPreferencesKey("lastSyncMs")
        val lastError = stringPreferencesKey("lastError")
    }

    private fun Preferences.toConfig() = SupabaseConfig(
        url = this[Keys.url].orEmpty(),
        anonKey = this[Keys.anon].orEmpty(),
        email = this[Keys.email].orEmpty(),
        accessToken = this[Keys.access].orEmpty(),
        refreshToken = this[Keys.refresh].orEmpty(),
        expiresAtMs = this[Keys.expires] ?: 0L,
        dirty = this[Keys.dirty].orEmpty().split(",").filter { it.isNotBlank() }.toSet(),
        lastSyncMs = this[Keys.lastSync] ?: 0L,
        lastError = this[Keys.lastError].orEmpty()
    )

    val config: Flow<SupabaseConfig> = context.supabaseStore.data.map { it.toConfig() }

    suspend fun current(): SupabaseConfig = config.first()

    suspend fun saveConnection(url: String, anonKey: String, email: String) {
        context.supabaseStore.edit { p ->
            p[Keys.url] = url.trim().trimEnd('/')
            p[Keys.anon] = anonKey.trim()
            p[Keys.email] = email.trim()
        }
    }

    suspend fun saveTokens(access: String, refresh: String, expiresAtMs: Long) {
        context.supabaseStore.edit { p ->
            p[Keys.access] = access
            p[Keys.refresh] = refresh
            p[Keys.expires] = expiresAtMs
        }
    }

    suspend fun clearTokens() {
        context.supabaseStore.edit { p ->
            p.remove(Keys.access)
            p.remove(Keys.refresh)
            p.remove(Keys.expires)
        }
    }

    suspend fun setDirty(kind: String, dirty: Boolean) {
        context.supabaseStore.edit { p ->
            val set = p[Keys.dirty].orEmpty().split(",").filter { it.isNotBlank() }.toMutableSet()
            if (dirty) set.add(kind) else set.remove(kind)
            p[Keys.dirty] = set.joinToString(",")
        }
    }

    suspend fun setSyncOk(nowMs: Long) {
        context.supabaseStore.edit { p ->
            p[Keys.lastSync] = nowMs
            p[Keys.lastError] = ""
        }
    }

    suspend fun setError(message: String) {
        context.supabaseStore.edit { p -> p[Keys.lastError] = message.take(300) }
    }
}
