package com.gemmatoolkit.tools.redpen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * RedPen brand symbol designed on a 256×256 geometric grid:
 * three worked math lines with the mistake circled in vivid red.
 */
@Composable
fun RedPenMark(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    lineColor: Color = Ink,
    loopColor: Color = Red,
    containerColor: Color? = null
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 256f
        scale(s, s, Offset.Zero) {
            if (containerColor != null) {
                drawRoundRect(
                    color = containerColor,
                    topLeft = Offset.Zero,
                    size = Size(256f, 256f),
                    cornerRadius = CornerRadius(56f, 56f)
                )
            }

            // Step 1 (correct)
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(62f, 50f),
                size = Size(88f, 22f),
                cornerRadius = CornerRadius(11f, 11f)
            )
            // Step 2 (correct)
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(62f, 92f),
                size = Size(132f, 22f),
                cornerRadius = CornerRadius(11f, 11f)
            )
            // Step 3 (mistake)
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(82f, 160f),
                size = Size(92f, 22f),
                cornerRadius = CornerRadius(11f, 11f)
            )
            // Energetic hand-swept RedPen correction loop
            val loop = Path().apply {
                moveTo(174f, 142f)
                cubicTo(136f, 132f, 76f, 136f, 56f, 156f)
                cubicTo(42f, 170f, 46f, 192f, 72f, 201f)
                cubicTo(106f, 212f, 166f, 208f, 196f, 190f)
                cubicTo(214f, 178f, 214f, 156f, 194f, 146f)
                cubicTo(180f, 139f, 156f, 138f, 140f, 142f)
            }
            drawPath(
                path = loop,
                color = loopColor,
                style = Stroke(width = 15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun RedPenLogoLockup(
    modifier: Modifier = Modifier,
    markSize: Dp = 34.dp,
    lineColor: Color = Ink,
    loopColor: Color = Red,
    wordmarkColor: Color = Ink,
    containerColor: Color? = null
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RedPenMark(
            size = markSize,
            lineColor = lineColor,
            loopColor = loopColor,
            containerColor = containerColor
        )
        Text(
            text = "RedPen",
            color = wordmarkColor,
            style = Hero.copy(
                fontSize = 22.sp,
                lineHeight = 24.sp,
                letterSpacing = (-0.8).sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}
