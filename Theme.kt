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
val SilverMuted = Color(0xFFB4B4B4)
val SilverSubtle = Color(0xFF707070)

// Liquid Glass design tokens
val GlassFillTop = Color(0x28FFFFFF)
val GlassFillBottom = Color(0x0DFFFFFF)
val GlassFillStrongTop = Color(0x40FFFFFF)
val GlassFillStrongBottom = Color(0x18FFFFFF)
val GlassBorderTop = Color(0x66FFFFFF)
val GlassBorderMid = Color(0x22FFFFFF)
val GlassBorderBottom = Color(0x14FFFFFF)
val GlassModalBg = Color(0xE0111111)
val IslandSurface = Color(0xEB0A0A0A)
val ConnectedMint = Color(0xFF4ADE80)
val ConnectingAmber = Color(0xFFFBBF24)
val DangerSoft = Color(0xFFFF6B6B)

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
