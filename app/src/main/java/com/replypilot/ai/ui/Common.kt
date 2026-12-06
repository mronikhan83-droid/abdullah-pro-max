package com.replypilot.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// JDH Fashion identity: pure black + silver/white, taken from the real JDH logo
// (silver "JDH FASHION" wordmark in a white circle on black). Crimson is kept only
// as the error/important-action accent.
val Crimson = Color(0xFFFF3948)
val Violet = Color(0xFF8B5CF6)
val Lime = Color(0xFFC6F432)
val Dark = Color(0xFF000000)
val Panel = Color(0xFF111111)
val PanelSoft = Color(0xFF1C1C1C)
val Silver = Color(0xFFD9D9D9)
val SilverMid = Color(0xFFB8B8B8)
val SilverDark = Color(0xFF8A8A8A)

val HeaderGradient = Brush.linearGradient(listOf(Color(0xFFE8E8E8), Color(0xFF9A9A9A), Color(0xFF6E6E6E)))
val Green = Color(0xFF22C55E)
val Amber = Color(0xFFF59E0B)
val Red = Color(0xFFEF4444)
val MutedBlue = Color(0xFF60A5FA)

@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Silver, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ConfigField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

/** Small coloured status pill. Green = Sent, amber = Handover, red = Error, blue = Closed. */
@Composable
fun StatusPill(status: String) {
    val color = when (status) {
        "SENT" -> Green
        "HANDOVER" -> Amber
        "ERROR" -> Red
        "CLOSED" -> MutedBlue
        "CONFIRMED" -> Green
        "DELIVERED" -> MutedBlue
        "CANCELLED" -> Red
        else -> Color.Gray
    }
    val label = when (status) {
        "SENT" -> "Sent"
        "HANDOVER" -> "Handover"
        "ERROR" -> "Error"
        "CLOSED" -> "Closed"
        "NEW" -> "New"
        else -> status
    }
    Box(
        modifier = Modifier.background(color, RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun StatCard(label: String, value: String, accent: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = PanelSoft),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accent)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Stock badge: red when out of stock, amber when low (<= 3), green when in stock. */
@Composable
fun StockBadge(stock: Int) {
    val color = when {
        stock <= 0 -> Red
        stock <= 3 -> Amber
        else -> Green
    }
    val label = when {
        stock <= 0 -> "স্টক নেই"
        stock <= 3 -> "কম স্টক: $stock"
        else -> "স্টক: $stock"
    }
    Box(
        modifier = Modifier.background(color, RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

fun formatTime(millis: Long): String {
    return try {
        java.text.SimpleDateFormat("dd MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(millis))
    } catch (e: Exception) {
        ""
    }
}

fun isToday(millis: Long): Boolean {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    return now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
}
