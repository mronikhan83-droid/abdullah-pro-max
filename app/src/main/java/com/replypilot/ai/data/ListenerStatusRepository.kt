package com.replypilot.ai.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.listenerStore by preferencesDataStore(name = "replypilot_listener")

/**
 * v1.3.1: persistent proof of whether the NotificationListenerService is actually
 * alive. The Android "Notification access" switch can still show Enabled while the
 * binding is dead (very common on Xiaomi/MIUI after an app update) — the app then
 * receives nothing, processNotification() never runs, and History stays empty with
 * zero trace. These values are written by the service itself and read on Home, so
 * a dead binding is visible: if a TikTok message arrives but "last notification
 * seen" never changes, the listener is not bound and must be toggled off/on.
 */
data class ListenerStatus(
    val connected: Boolean = false,
    val connectedAtMillis: Long = 0L,
    val disconnectedAtMillis: Long = 0L,
    val lastSeenMillis: Long = 0L,
    val lastSeenPackage: String = "",
    val seenCount: Long = 0L
)

class ListenerStatusRepository(private val context: Context) {
    private object Keys {
        val connected = booleanPreferencesKey("connected")
        val connectedAt = longPreferencesKey("connectedAtMillis")
        val disconnectedAt = longPreferencesKey("disconnectedAtMillis")
        val lastSeen = longPreferencesKey("lastSeenMillis")
        val lastPackage = stringPreferencesKey("lastSeenPackage")
        val seenCount = longPreferencesKey("seenCount")
    }

    val status: Flow<ListenerStatus> = context.listenerStore.data.map { p ->
        ListenerStatus(
            connected = p[Keys.connected] ?: false,
            connectedAtMillis = p[Keys.connectedAt] ?: 0L,
            disconnectedAtMillis = p[Keys.disconnectedAt] ?: 0L,
            lastSeenMillis = p[Keys.lastSeen] ?: 0L,
            lastSeenPackage = p[Keys.lastPackage] ?: "",
            seenCount = p[Keys.seenCount] ?: 0L
        )
    }.catch { emit(ListenerStatus()) }

    suspend fun setConnected(connected: Boolean) {
        context.listenerStore.edit { prefs ->
            val now = System.currentTimeMillis()
            prefs[Keys.connected] = connected
            if (connected) prefs[Keys.connectedAt] = now else prefs[Keys.disconnectedAt] = now
        }
    }

    /** Called for EVERY posted notification, any package, before any filtering. */
    suspend fun recordSeen(packageName: String) {
        context.listenerStore.edit { prefs ->
            prefs[Keys.lastSeen] = System.currentTimeMillis()
            prefs[Keys.lastPackage] = packageName
            prefs[Keys.seenCount] = (prefs[Keys.seenCount] ?: 0L) + 1
        }
    }
}
