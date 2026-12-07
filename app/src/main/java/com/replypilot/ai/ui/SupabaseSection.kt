package com.replypilot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.replypilot.ai.data.SupabaseConfig
import com.replypilot.ai.data.SupabaseSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * v1.5.0: Supabase cloud backup. The owner signs in once (email + password of the
 * Supabase Auth user); products, shop info, training, orders and reply history are
 * then saved to Supabase and restored after a reinstall. The password is never stored.
 */
@Composable
fun SupabaseSection(scope: CoroutineScope) {
    val context = LocalContext.current
    val sync = remember { SupabaseSync.get(context) }
    val cfg by sync.config.collectAsState(initial = SupabaseConfig())
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }

    // Fill the fields once from the saved connection (not on every config change, so typing is not overwritten).
    LaunchedEffect(cfg.url, cfg.anonKey, cfg.email) {
        if (!loaded && (cfg.url.isNotBlank() || cfg.anonKey.isNotBlank() || cfg.email.isNotBlank())) {
            url = cfg.url; key = cfg.anonKey; email = cfg.email; loaded = true
        }
    }

    SectionCard("SUPABASE — ক্লাউড ব্যাকআপ") {
        Text(
            "প্রোডাক্ট, শপ তথ্য, ট্রেনিং, অর্ডার ও রিপ্লাই হিস্টোরি Supabase-এ সেভ থাকবে। অ্যাপ ডিলিট করে আবার ইনস্টল করলে এখানে একই URL, Key, ইমেইল ও পাসওয়ার্ড দিলেই সব ফিরে আসবে।",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val status = when {
            cfg.signedIn -> "সংযুক্ত ✓ (${cfg.email})"
            else -> "সংযুক্ত নেই"
        }
        Text(status, style = MaterialTheme.typography.titleSmall, color = if (cfg.signedIn) Green else Amber)
        if (cfg.signedIn) {
            Text(
                if (cfg.lastSyncMs > 0) "শেষ সিঙ্ক: ${formatTime(cfg.lastSyncMs)}" else "এখনও সিঙ্ক হয়নি",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (cfg.dirty.isNotEmpty()) {
                Text("পাঠানো বাকি: ${cfg.dirty.joinToString(", ")} (ইন্টারনেট এলে নিজে নিজে যাবে, বা Sync now চাপুন)", style = MaterialTheme.typography.bodySmall, color = Amber)
            }
        }
        if (cfg.lastError.isNotBlank()) {
            Text("সমস্যা: ${cfg.lastError}", style = MaterialTheme.typography.bodySmall, color = Red)
        }
        ConfigField("Supabase URL (https://xxxx.supabase.co)", url) { url = it }
        OutlinedTextField(
            value = key, onValueChange = { key = it }, label = { Text("Publishable (anon) key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
        )
        ConfigField("মালিকের ইমেইল", email) { email = it }
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text("পাসওয়ার্ড (সেভ হয় না)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
        )
        GradientButton(if (busy) "অপেক্ষা করুন…" else "সাইন ইন ও সিঙ্ক", enabled = !busy, onClick = {
            if (url.isBlank() || key.isBlank() || email.isBlank() || password.isBlank()) {
                message = "URL, Key, ইমেইল, পাসওয়ার্ড — চারটাই দিন।"
                return@GradientButton
            }
            busy = true
            message = ""
            scope.launch {
                val err = sync.signInAndSync(url, key, email, password)
                message = err ?: "সংযুক্ত ও সিঙ্ক হয়েছে ✓"
                if (err == null) password = ""
                busy = false
            }
        }, modifier = Modifier.fillMaxWidth())
        if (cfg.signedIn) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = sync.pullAll() ?: "সিঙ্ক হয়েছে ✓"
                        busy = false
                    }
                }) { Text("Sync now") }
                OutlinedButton(enabled = !busy, onClick = {
                    scope.launch { sync.signOut(); message = "সাইন আউট হয়েছে।" }
                }) { Text("সাইন আউট") }
            }
        }
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}
