package com.ugse.studio.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Studio palette. Single source of truth: the same colours are used by Compose,
 * the GL renderer's clear colour defaults, and the documentation screenshots.
 */
object UgseColors {
    val Background = Color(0xFF101116)
    val Secondary = Color(0xFF1B1D27)
    val SecondaryAlt = Color(0xFF232633)
    val SurfaceElevated = Color(0xFF2A2E3D)
    val Primary = Color(0xFF6C63FF)
    val PrimaryDim = Color(0xFF4A43C9)
    val Accent = Color(0xFF00D9FF)
    val Text = Color(0xFFFFFFFF)
    val TextMuted = Color(0xFF9BA3B4)
    val TextFaint = Color(0xFF6B7285)
    val Success = Color(0xFF2ECC71)
    val Warning = Color(0xFFF39C12)
    val Error = Color(0xFFE74C3C)
    val Border = Color(0xFF2E3344)

    // Category colours used by the asset manager, graph nodes and inspector.
    val Sprite2D = Color(0xFF2ECC71)
    val Model3D = Color(0xFF9B59B6)
    val Audio = Color(0xFFF39C12)
    val ScriptColour = Color(0xFF00D9FF)
    val Ui = Color(0xFF6C63FF)

    fun forAssetType(type: String): Color = when (type) {
        com.ugse.studio.model.AssetType.Sprite,
        com.ugse.studio.model.AssetType.SpriteSheet -> Sprite2D
        com.ugse.studio.model.AssetType.Texture -> Color(0xFF1ABC9C)
        com.ugse.studio.model.AssetType.Model3D -> Model3D
        com.ugse.studio.model.AssetType.Material -> Color(0xFFE67E22)
        com.ugse.studio.model.AssetType.Sound,
        com.ugse.studio.model.AssetType.Music -> Audio
        com.ugse.studio.model.AssetType.Script -> ScriptColour
        com.ugse.studio.model.AssetType.Animation -> Color(0xFFE74C3C)
        com.ugse.studio.model.AssetType.Prefab -> Color(0xFF00D9FF)
        else -> TextMuted
    }
}

/** Extra semantic colours that Material3's scheme does not model. */
data class UgseExtraColors(
    val muted: Color,
    val faint: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val border: Color,
    val panel: Color,
    val panelElevated: Color,
    val accent: Color,
    val grid: Color
)

val LocalUgseColors = staticCompositionLocalOf {
    UgseExtraColors(
        muted = UgseColors.TextMuted,
        faint = UgseColors.TextFaint,
        success = UgseColors.Success,
        warning = UgseColors.Warning,
        danger = UgseColors.Error,
        border = UgseColors.Border,
        panel = UgseColors.Secondary,
        panelElevated = UgseColors.SurfaceElevated,
        accent = UgseColors.Accent,
        grid = UgseColors.Border
    )
}

private val DarkScheme = darkColorScheme(
    primary = UgseColors.Primary,
    onPrimary = Color.White,
    primaryContainer = UgseColors.PrimaryDim,
    onPrimaryContainer = Color.White,
    secondary = UgseColors.Accent,
    onSecondary = Color(0xFF00202A),
    secondaryContainer = UgseColors.SecondaryAlt,
    onSecondaryContainer = UgseColors.Accent,
    tertiary = UgseColors.Warning,
    background = UgseColors.Background,
    onBackground = UgseColors.Text,
    surface = UgseColors.Secondary,
    onSurface = UgseColors.Text,
    surfaceVariant = UgseColors.SecondaryAlt,
    onSurfaceVariant = UgseColors.TextMuted,
    outline = UgseColors.Border,
    outlineVariant = UgseColors.Border,
    error = UgseColors.Error,
    onError = Color.White
)

private val StudioTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp),
    bodySmall = TextStyle(fontSize = 12.sp, color = UgseColors.TextMuted),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp)

@Composable
fun UgseTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    // The studio is dark-first by design; the flag exists so the setting screen is
    // honest about it instead of silently ignoring the system theme.
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = StudioTypography,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
        ),
        content = content
    )
}
