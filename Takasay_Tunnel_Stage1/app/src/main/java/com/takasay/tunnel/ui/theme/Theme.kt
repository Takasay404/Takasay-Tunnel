package com.takasay.tunnel.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AmoledBlack = Color(0xFF000000)
val SurfaceDark = Color(0xFF0D0D0D)
val SurfaceCard = Color(0xFF141414)
val BorderSilver = Color(0xFF2B2B2B)
val PureWhite = Color(0xFFFFFFFF)
val SilverMuted = Color(0xFFA0A0A0)
val SilverSubtle = Color(0xFF5A5A5A)

private val TakasayColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = AmoledBlack,
    secondary = SilverMuted,
    onSecondary = AmoledBlack,
    background = AmoledBlack,
    onBackground = PureWhite,
    surface = SurfaceDark,
    onSurface = PureWhite,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = SilverMuted,
    outline = BorderSilver
)

@Composable
fun TakasayTunnelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TakasayColorScheme,
        content = content
    )
}
