package com.gemmatoolkit.core.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class ToolkitTokens(
    val headerBackground: Color,
    val sheetBackground: Color,
    val itemContainer: Color,
    val foreground: Color,
    val muted: Color,
    val hairline: Color,
    val accent: Color,
    val onAccent: Color
)

private val LightTokens = ToolkitTokens(
    headerBackground = Color(0xFFEEEFF1),
    sheetBackground = Color(0xFFFFFFFF),
    itemContainer = Color(0xFFF4F5F7),
    foreground = Color(0xFF111111),
    muted = Color(0xFF77777A),
    hairline = Color(0xFFE8E8EA),
    accent = Color(0xFFFF9000),
    onAccent = Color(0xFF111111)
)

val LocalToolkitTokens = staticCompositionLocalOf { LightTokens }

private val ToolkitShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val ToolkitTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 84.sp,
        lineHeight = 88.sp,
        letterSpacing = (-2.2).sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.0.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    )
)

/** Light Material 3 theme by default, preserving the toolkit palette. */
@Composable
fun ToolkitTheme(
    content: @Composable () -> Unit
) {
    val tokens = LightTokens
    val scheme = lightColorScheme(
        primary = tokens.accent,
        onPrimary = tokens.onAccent,
        background = tokens.headerBackground,
        onBackground = tokens.foreground,
        surface = tokens.sheetBackground,
        onSurface = tokens.foreground,
        surfaceContainerLowest = tokens.sheetBackground,
        surfaceContainerLow = tokens.itemContainer,
        surfaceContainer = tokens.headerBackground,
        surfaceContainerHigh = tokens.headerBackground,
        surfaceVariant = tokens.itemContainer,
        onSurfaceVariant = tokens.muted,
        outline = tokens.hairline,
        outlineVariant = tokens.hairline
    )

    CompositionLocalProvider(LocalToolkitTokens provides tokens) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = ToolkitShapes,
            typography = ToolkitTypography,
            content = content
        )
    }
}

object ToolkitThemeAccess {
    val tokens: ToolkitTokens
        @Composable get() = LocalToolkitTokens.current
}

/** Respects system "Remove animations" (Settings.Global.ANIMATOR_DURATION_SCALE == 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return true
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun isDisabled(): Boolean = Settings.Global.getFloat(resolver, key, 1f) == 0f
    var reduced by remember(resolver) { mutableStateOf(isDisabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = isDisabled()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}
