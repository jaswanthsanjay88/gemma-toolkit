package com.gemmatoolkit.tools.redpen.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gemmatoolkit.R

internal val Yellow = Color(0xFFFFC400)
internal val Paper = Color(0xFFE4E4DF)
internal val Ink = Color(0xFF0A0A0A)
internal val Grey = Color(0xFF6E6E69)
internal val White = Color(0xFFFFFFFF)
internal val Red = Color(0xFFD92D20)
internal val BlockShape = RoundedCornerShape(20.dp)
internal val ButtonShape = RoundedCornerShape(32.dp)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val Space = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val Orbitron = FontFamily(
    Font(R.font.orbitron, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)
internal val Hero = TextStyle(fontFamily = Space, fontWeight = FontWeight.Bold, fontSize = 64.sp,
    lineHeight = 64.sp, letterSpacing = (-1.5).sp)
private val AppType = Typography(
    headlineMedium = TextStyle(fontFamily = Space, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    bodyLarge = TextStyle(fontFamily = Space, fontSize = 17.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontFamily = Space, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontFamily = Space, fontSize = 13.sp, lineHeight = 18.sp)
)

@Composable
fun RedPenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Ink, onPrimary = Yellow, secondary = Grey,
            background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
            surfaceVariant = White, onSurfaceVariant = Ink, outline = Grey, error = Ink, onError = White),
        typography = AppType,
        content = content
    )
}

@Composable
internal fun Action(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.heightIn(min = 56.dp).clip(ButtonShape)
            .background(if (primary) Ink else White)
            .then(if (focused) Modifier.border(BorderStroke(2.dp, if (primary) Yellow else Ink), ButtonShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (primary) Yellow else Ink, style = MaterialTheme.typography.labelLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return true
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun disabled() = Settings.Global.getFloat(resolver, key, 1f) == 0f
    var reduced by remember(resolver) { mutableStateOf(disabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = disabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}
