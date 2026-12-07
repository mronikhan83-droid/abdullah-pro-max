package com.replypilot.ai.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
/** v1.3.1: diagonal silver-on-black gradient for premium cards (header + stats). */
val CardGradient = Brush.linearGradient(
    listOf(Color(0xFF262626), Color(0xFF141414), Color(0xFF0A0A0A)),
    start = Offset(0f, 0f), end = Offset(500f, 500f)
)
/** v1.3.1: soft silver glow that fades outwards, used behind the logo. */
val LogoGlow = Brush.radialGradient(
    listOf(Color(0xFFD9D9D9).copy(alpha = 0.22f), Color.Transparent),
    radius = 220f
)
val Green = Color(0xFF22C55E)
val Amber = Color(0xFFF59E0B)
val Red = Color(0xFFEF4444)
val MutedBlue = Color(0xFF60A5FA)

/** v1.5.0: silver-white metallic gradient for screen/section titles, and a
 *  hairline that fades silver in the middle and out at the edges — used as a
 *  polished top edge on cards and under the bottom navigation bar. */
val TitleGradient = Brush.horizontalGradient(
    listOf(Color(0xFFFFFFFF), Color(0xFFD9D9D9), Color(0xFF8A8A8A))
)
val HairlineGradient = Brush.horizontalGradient(
    listOf(Color.Transparent, Color(0xFFD9D9D9).copy(alpha = 0.65f), Color.Transparent)
)

/** v1.5.0: shared screen header — gradient title, muted subtitle and a short
 *  silver underline. Replaces the duplicated title+subtitle pairs on the
 *  Products / Orders / History / Shop screens. */
@Composable
fun ScreenTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall.copy(brush = TitleGradient, letterSpacing = 0.5.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SilverMid)
        Box(
            Modifier
                .size(36.dp, 3.dp)
                .background(HeaderGradient, RoundedCornerShape(2.dp))
        )
    }
}

/** v1.4.0: premium card — diagonal silver gradient, thin silver border and a
 *  short silver underline under the title instead of a flat panel.
 *  v1.4.1: tighter 20dp corners and 16dp padding to match the compact header,
 *  and the title is capped at one line with ellipsis — a long product/order
 *  name used to wrap into several lines here, the same class of bug as the
 *  header title.
 *  v1.5.0: the title is now metallic gradient text and a hairline glow runs
 *  across the top edge of the card. */
@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Silver.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(Modifier.background(CardGradient)) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(1.dp)
                        .background(HairlineGradient)
                )
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium.copy(brush = TitleGradient, letterSpacing = 0.8.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        Modifier
                            .size(36.dp, 3.dp)
                            .background(HeaderGradient, RoundedCornerShape(2.dp))
                    )
                    content()
                }
            }
        }
    }
}

/** v1.4.0: primary action button — silver gradient pill with black text and a
 *  springy press. The Material3 Button is transparent; the gradient lives in
 *  the inner box and is clipped to the pill shape.
 *  v1.5.0: metallic sheen — a soft white highlight sweeps the top half of the
 *  pill and a silver shadow lifts it off the black background. */
@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 500f),
        label = "gradientBtnPress"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.Black,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = SilverDark
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .shadow(8.dp, RoundedCornerShape(20.dp), spotColor = Silver.copy(alpha = 0.35f), ambientColor = Silver.copy(alpha = 0.12f))
            .graphicsLayer { scaleX = scale; scaleY = scale }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    if (enabled) HeaderGradient
                    else Brush.linearGradient(listOf(SilverDark, SilverDark)),
                    RoundedCornerShape(20.dp)
                )
        ) {
            // Metallic sheen: bright on top, fading to a soft dark edge below.
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.10f)
                            )
                        ),
                        RoundedCornerShape(20.dp)
                    )
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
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

/** Small coloured status pill. Green = Sent, amber = Handover, red = Error, blue = Closed, grey = Skipped. */
@Composable
fun StatusPill(status: String) {
    val targetColor = when (status) {
        "SENT" -> Green
        "HANDOVER" -> Amber
        "ERROR" -> Red
        "CLOSED" -> MutedBlue
        "SKIPPED" -> SilverDark
        "CONFIRMED" -> Green
        "DELIVERED" -> MutedBlue
        "CANCELLED" -> Red
        else -> Color.Gray
    }
    // v1.3.0: the pill colour animates when the status changes instead of snapping.
    val color by animateColorAsState(targetValue = targetColor, animationSpec = tween(400), label = "pillColor")
    val label = when (status) {
        "SENT" -> "Sent"
        "HANDOVER" -> "Handover"
        "ERROR" -> "Error"
        "CLOSED" -> "Closed"
        "SKIPPED" -> "Skipped"
        "NEW" -> "New"
        else -> status
    }
    Box(
        modifier = Modifier
            .background(color, RoundedCornerShape(20.dp))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .animateContentSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun StatCard(label: String, value: String, accent: Color) {
    // v1.3.0: a slow silver shimmer sweeps across the card, and pressing it springs
    // slightly smaller and back. Both are cheap (one infinite float + one press float).
    val shimmer = rememberInfiniteTransition(label = "statShimmer")
    val shift by shimmer.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3500, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerShift"
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(PanelSoft, Color(0xFF2E2E2E), PanelSoft),
        start = Offset(shift * 500f - 250f, 0f),
        end = Offset(shift * 500f + 150f, 0f)
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 400f),
        label = "statPress"
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Silver.copy(alpha = 0.18f)),
        onClick = {},
        interactionSource = interactionSource,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
    ) {
        // v1.3.1: diagonal silver gradient under the slow shimmer sweep.
        // v1.4.0: a thin accent strip across the top of the card.
        // v1.4.1: 20dp corners + 14dp padding to match the compact header.
        // v1.5.0: the value is metallic gradient text (accent fading to white).
        Box(Modifier.background(CardGradient).background(shimmerBrush)) {
            Column {
                Box(
                    Modifier.fillMaxWidth().height(3.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.9f), Color.Transparent)))
                )
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        value,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            brush = Brush.horizontalGradient(listOf(accent, Color.White))
                        )
                    )
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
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
        modifier = Modifier
            .background(color, RoundedCornerShape(20.dp))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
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
