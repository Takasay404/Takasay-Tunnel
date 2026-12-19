package com.takasay.tunnel.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class VpnTrafficStats(
    val rxBps: Long = 0L,
    val txBps: Long = 0L,
    val rxTotal: Long = 0L,
    val txTotal: Long = 0L,
    val elapsedSec: Long = 0L
)

fun formatSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1_048_576L -> String.format("%.1f MB/s", bytesPerSec / 1_048_576.0)
    bytesPerSec >= 1024L -> String.format("%.0f KB/s", bytesPerSec / 1024.0)
    else -> "$bytesPerSec B/s"
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format("%02d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}

/**
 * Crystal-clear optical Liquid Glass surface:
 * ultra-transparent center so the OLED butterfly mark shows cleanly through,
 * framed by a thick specular white top edge + cool ice-blue/subtle warm caustic rim.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier {
    val fillBrush = if (elevated) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0x28FFFFFF),
                Color(0x0AFFFFFF),
                Color(0x05FFFFFF),
                Color(0x189CE6FF)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0x1CFFFFFF),
                Color(0x07FFFFFF),
                Color(0x04FFFFFF),
                Color(0x129CE6FF)
            )
        )
    }
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xB3FFFFFF),
            Color(0x52FFFFFF),
            Color(0x6E9CE6FF),
            Color(0x36FFA892)
        )
    )
    return this
        .clip(shape)
        .background(brush = fillBrush, shape = shape)
        .border(width = borderWidth, brush = rimBrush, shape = shape)
}

fun Modifier.liquidGlassPill(): Modifier {
    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x38FFFFFF),
            Color(0x0EFFFFFF),
            Color(0x07FFFFFF),
            Color(0x249CE6FF)
        )
    )
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xCCFFFFFF),
            Color(0x66FFFFFF),
            Color(0x889CE6FF),
            Color(0x40FFA892)
        )
    )
    val shape = RoundedCornerShape(999.dp)
    return this
        .clip(shape)
        .background(brush = fillBrush, shape = shape)
        .border(width = 1.2.dp, brush = rimBrush, shape = shape)
}

/**
 * Pure black (#000000) fixed-size standard Dynamic Island (176.dp x 32.dp).
 * Size never changes between idle, connecting, and connected states.
 * Tapping expands a separate OLED popover card directly underneath the pill.
 */
@Composable
fun DynamicIslandBanner(
    visible: Boolean,
    isConnecting: Boolean,
    profileName: String,
    profileSubtitle: String,
    modeBadge: String,
    stats: VpnTrafficStats,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "island_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "island_pulse_alpha"
    )

    val statusDotColor = when {
        isConnecting -> Color(0xFFFFBE4A)
        visible -> Color(0xFF38F2A2)
        else -> Color(0x44FFFFFF)
    }

    val statusText = when {
        isConnecting -> "Connect"
        visible -> "VPN"
        else -> "Takasay"
    }

    val rightSpeedText = when {
        isConnecting -> "..."
        visible -> formatSpeed(stats.rxBps).replace("/s", "")
        else -> ""
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Fixed standard pure-black Dynamic Island pill
        Row(
            modifier = Modifier
                .width(176.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black)
                .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(999.dp))
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .alpha(if (visible || isConnecting) pulseAlpha else 1f)
                        .clip(CircleShape)
                        .background(statusDotColor)
                )
                Text(
                    text = statusText,
                    color = Color(0xE6FFFFFF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (rightSpeedText.isNotEmpty()) {
                    Text(
                        text = rightSpeedText,
                        color = if (isConnecting) Color(0xFFFFBE4A) else Color(0xFF38F2A2),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0E16))
                        .border(0.7.dp, Color(0x1AFFFFFF), CircleShape)
                )
            }
        }

        // Separate pure-black OLED popover stats card underneath the fixed pill
        AnimatedVisibility(
            visible = visible && expanded,
            enter = fadeIn(tween(180)) + slideInVertically(
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
            ) { -it / 4 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 4 }
        ) {
            Column(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.Black)
                    .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profileName,
                            color = PureWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = profileSubtitle,
                            color = SilverMuted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x1E9CE6FF))
                            .border(1.dp, Color(0x5A9CE6FF), RoundedCornerShape(999.dp))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = modeBadge.uppercase(),
                            color = Color(0xFFC4F1FF),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IslandStatTile(
                        label = "DOWNLOAD",
                        value = formatBytes(stats.rxTotal),
                        sub = formatSpeed(stats.rxBps),
                        accent = Color(0xFF38F2A2),
                        modifier = Modifier.weight(1f)
                    )
                    IslandStatTile(
                        label = "UPLOAD",
                        value = formatBytes(stats.txTotal),
                        sub = formatSpeed(stats.txBps),
                        accent = Color(0xFF9CE6FF),
                        modifier = Modifier.weight(1f)
                    )
                    IslandStatTile(
                        label = "DURASI",
                        value = formatDuration(stats.elapsedSec),
                        sub = if (isConnecting) "Connecting" else "Live",
                        accent = PureWhite,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x28FF5B6E))
                        .border(1.dp, Color(0x66FF5B6E), RoundedCornerShape(999.dp))
                        .clickable(onClick = onDisconnect),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Putus VPN",
                        tint = Color(0xFFFFB2BC),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Putus Koneksi VPN",
                        color = Color(0xFFFFB2BC),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun IslandStatTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x0DFFFFFF))
            .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(text = label, color = SilverSubtle, fontSize = 8.5.sp, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = accent,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
        Text(
            text = sub,
            color = SilverMuted,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}
