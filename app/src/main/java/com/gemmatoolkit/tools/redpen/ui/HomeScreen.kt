package com.gemmatoolkit.tools.redpen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    onTakePhoto: () -> Unit,
    onChooseGallery: () -> Unit,
    modelBadge: String = "Gemma 4 E2B",
    onOpenModelInfo: () -> Unit = {}
) {
    val context = LocalContext.current
    val preview = LocalInspectionMode.current
    val prefs = remember(context, preview) {
        if (preview) null else context.getSharedPreferences("redpen", 0)
    }
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(prefs) {
        if (prefs != null && !prefs.getBoolean("gallery-hint", false)) {
            prefs.edit().putBoolean("gallery-hint", true).apply()
            hint = true
            delay(6000)
            hint = false
        }
    }

    val headline = "Where did\nit go\nwrong?"
    val wrongStart = headline.indexOf("wrong")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Yellow)
            .safeDrawingPadding()
    ) {
        val available = maxHeight
        val size = (maxWidth.value * 0.165f).coerceIn(44f, 68f)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = available)
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: new RedPen logo + subtle offline model pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RedPenLogoLockup(
                    markSize = 36.dp,
                    lineColor = Ink,
                    loopColor = Red,
                    wordmarkColor = Ink
                )

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Ink.copy(alpha = 0.08f))
                        .clickable(onClick = onOpenModelInfo)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.size(7.dp).background(Ink, CircleShape))
                    Text(
                        text = if (modelBadge.contains("GPU")) "GPU"
                        else if (modelBadge.contains("CPU")) "CPU"
                        else "Offline",
                        color = Ink,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    )
                }
            }

            // Bottom hero composition matching the reference screen exactly
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    headline,
                    modifier = Modifier
                        .semantics { heading() }
                        .drawBehind {
                            val text = layout ?: return@drawBehind
                            val start = text.getBoundingBox(wrongStart)
                            val end = text.getBoundingBox(wrongStart + 4)
                            if (start.top != end.top) return@drawBehind
                            val x = start.left
                            val w = end.right - x
                            val y = text.size.height + 5.dp.toPx()
                            val stroke = Path().apply {
                                moveTo(x, y + 4.dp.toPx())
                                cubicTo(
                                    x + w * 0.26f, y,
                                    x + w * 0.36f, y - 4.dp.toPx(),
                                    x + w * 0.54f, y - 2.dp.toPx()
                                )
                                cubicTo(
                                    x + w * 0.74f, y,
                                    x + w * 0.86f, y + 1.dp.toPx(),
                                    x + w, y - 4.dp.toPx()
                                )
                            }
                            drawPath(stroke, Red, style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round))
                        },
                    color = Ink,
                    style = Hero.copy(
                        fontSize = size.sp,
                        lineHeight = (size * 1.0f).sp,
                        letterSpacing = (-1.8).sp
                    ),
                    onTextLayout = { layout = it }
                )

                Spacer(Modifier.height(44.dp))

                Box(Modifier.align(Alignment.CenterHorizontally)) {
                    CameraControl(
                        "Take photo",
                        { hint = false; onTakePhoto() },
                        Modifier.size(88.dp),
                        filled = true,
                        onLongPress = { hint = false; onChooseGallery() }
                    )
                    if (hint) {
                        Text(
                            "Hold for gallery",
                            Modifier
                                .align(Alignment.BottomCenter)
                                .wrapContentWidth(unbounded = true)
                                .offset(y = 26.dp),
                            color = Ink,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun CameraControl(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    onLongPress: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .then(if (filled) Modifier.background(Ink, CircleShape) else Modifier)
            .then(
                if (focused) Modifier.border(2.dp, if (filled) Yellow else Paper, CircleShape)
                else Modifier
            )
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }
            .combinedClickable(
                remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onLongClickLabel = if (onLongPress != null) "Open gallery" else null,
                onLongClick = onLongPress,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (filled) CameraGlyph(Yellow, Modifier.size(36.dp))
        else Box(
            Modifier
                .size(40.dp)
                .background(Paper, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            CameraGlyph(Ink, Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun CameraGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 32f, size.height / 32f, Offset.Zero) {
            val camera = Path().apply {
                moveTo(5f, 9f); lineTo(10f, 9f); lineTo(12f, 6f); lineTo(20f, 6f)
                lineTo(22f, 9f); lineTo(27f, 9f); quadraticTo(29f, 9f, 29f, 11f)
                lineTo(29f, 23f); quadraticTo(29f, 25f, 27f, 25f); lineTo(5f, 25f)
                quadraticTo(3f, 25f, 3f, 23f); lineTo(3f, 11f); quadraticTo(3f, 9f, 5f, 9f)
                close()
            }
            val thin = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(camera, color, style = thin)
            drawCircle(color, radius = 5f, center = Offset(16f, 17f), style = thin)
        }
    }
}

@Preview(widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HomePreview() = RedPenTheme { HomeScreen({}, {}) }
