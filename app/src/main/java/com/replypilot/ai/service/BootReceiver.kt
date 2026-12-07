package com.replypilot.ai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.replypilot.ai.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * v1.5.1: after a phone restart (BOOT_COMPLETED) or an app update
 * (MY_PACKAGE_REPLACED), bring the keep-alive service back by itself —
 * otherwise the listener stays dead until the owner remembers to open the
 * app. Only acts when the keep-alive toggle is ON and notification access is
 * enabled; otherwise does nothing.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(context.applicationContext).settings.first()
                if (!settings.keepAliveEnabled) return@launch
                val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                if (!enabled.contains(context.packageName)) return@launch
                KeepAliveService.start(context.applicationContext)
            } catch (e: Exception) {
                ActivityFeed.add("Boot restart failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }
}
