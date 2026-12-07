package com.replypilot.ai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import com.replypilot.ai.data.LogoData
import com.replypilot.ai.ui.MainActivity

/**
 * v1.5.1: keep-alive foreground service. The phone evidence proved the
 * listener dies and never comes back on its own: Connected 07:11, last
 * notification frozen at 07:21, a real TikTok message at 08:52 never seen —
 * MIUI killed the service process and requestRebind only runs when the user
 * OPENS the app. A foreground service keeps the process alive (a foreground
 * service is the highest-priority background state short of the foreground
 * app), shows one quiet persistent notification so the owner can see the bot
 * is alive, and rebinds the listener when it starts. It never touches the
 * reply path and never blocks the listener thread: the rebind is one quick
 * binder call on the service's own start path, and the listener service runs
 * in its own process binding as before.
 *
 * Foreground service type: remoteMessaging — this app replies to messages
 * (WhatsApp / TikTok DMs) via RemoteInput. The matching
 * FOREGROUND_SERVICE_REMOTE_MESSAGING permission is in the manifest.
 */
class KeepAliveService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-assert foreground (cheap if already foregrounded) and revive a
        // dead listener binding right away.
        try { startForeground(NOTIFICATION_ID, buildNotification()) } catch (e: Exception) { /* already foregrounded */ }
        rebindListener()
        // If the system kills us anyway, restart us.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "ReplyPilot চালু আছে", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "অটো-রিপ্লাই সক্রিয় আছে — এই নোটিফিকেশন থাকলে বট মেসেজের উত্তর দেবে।"
                    setShowBadge(false)
                }
            )
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val largeIcon = try {
            val bytes = android.util.Base64.decode(LogoData.base64, android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) { null }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setLargeIcon(largeIcon)
            .setContentTitle("ReplyPilot চালু আছে")
            .setContentText("অটো-রিপ্লাই সক্রিয় — TikTok / WhatsApp মেসেজের উত্তর যাবে।")
            .setContentIntent(pending)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    /** One quick binder call to revive a dead listener binding, if access is enabled. Never throws. */
    private fun rebindListener() {
        try {
            val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
            if (!enabled.contains(packageName)) return
            NotificationListenerService.requestRebind(
                ComponentName(this, MultiAppReplyListenerService::class.java)
            )
        } catch (e: Exception) {
            ActivityFeed.add("Keep-alive rebind failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "replypilot_keep_alive"

        /** Start the keep-alive service. Safe to call repeatedly; a failure is logged to the feed, never thrown. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, KeepAliveService::class.java))
            } catch (e: Exception) {
                ActivityFeed.add("Keep-alive start failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, KeepAliveService::class.java))
            } catch (e: Exception) {
                ActivityFeed.add("Keep-alive stop failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }
}
