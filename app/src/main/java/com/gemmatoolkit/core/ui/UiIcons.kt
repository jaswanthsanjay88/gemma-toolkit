package com.gemmatoolkit.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BackArrowIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val arrow = Path().apply {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            }
            drawPath(arrow, tint, style = stroke)
            drawLine(tint, Offset(9.5f, 12f), Offset(20f, 12f), strokeWidth = 2f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun MicIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val cx = size.width / 2f
        val capsuleW = size.width * 0.34f
        val capsuleH = size.height * 0.46f
        drawRoundRect(
            color = tint,
            topLeft = Offset(cx - capsuleW / 2f, size.height * 0.1f),
            size = Size(capsuleW, capsuleH),
            cornerRadius = CornerRadius(capsuleW / 2f, capsuleW / 2f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - size.width * 0.28f, size.height * 0.24f),
            size = Size(size.width * 0.56f, size.height * 0.46f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(cx, size.height * 0.70f),
            end = Offset(cx, size.height * 0.89f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun SettingsGearIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val cx = 12f
            val cy = 12f
            drawCircle(tint, radius = 3.2f, center = Offset(cx, cy), style = stroke)
            val gear = Path()
            val teeth = 8
            val outerR = 9.4f
            val innerR = 7.2f
            for (i in 0 until teeth * 2) {
                val angle = (i * PI / teeth) - PI / 2.0
                val r = if (i % 2 == 0) outerR else innerR
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) gear.moveTo(x, y) else gear.lineTo(x, y)
            }
            gear.close()
            drawPath(gear, tint, style = stroke)
        }
    }
}

@Composable
fun PauseBarsIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val barW = size.width * 0.22f
        val barH = size.height * 0.62f
        val top = (size.height - barH) / 2f
        val radius = CornerRadius(barW / 2f, barW / 2f)
        drawRoundRect(tint, Offset(size.width * 0.20f, top), Size(barW, barH), radius)
        drawRoundRect(tint, Offset(size.width * 0.58f, top), Size(barW, barH), radius)
    }
}

@Composable
fun PlayTriangleIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val p = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.18f)
            lineTo(size.width * 0.82f, size.height * 0.50f)
            lineTo(size.width * 0.28f, size.height * 0.82f)
            close()
        }
        drawPath(p, tint)
    }
}

@Composable
fun CheckIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            val path = Path().apply {
                moveTo(5f, 12.5f)
                lineTo(10f, 17.5f)
                lineTo(19f, 7f)
            }
            drawPath(path, tint, style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun CrossIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            drawLine(tint, Offset(6f, 6f), Offset(18f, 18f), strokeWidth = 2.4f, cap = StrokeCap.Round)
            drawLine(tint, Offset(18f, 6f), Offset(6f, 18f), strokeWidth = 2.4f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun SearchIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            val stroke = Stroke(width = 1.9f, cap = StrokeCap.Round)
            drawCircle(tint, radius = 6.5f, center = Offset(10.5f, 10.5f), style = stroke)
            drawLine(tint, Offset(15.5f, 15.5f), Offset(20f, 20f), strokeWidth = 1.9f, cap = StrokeCap.Round)
        }
    }
}
