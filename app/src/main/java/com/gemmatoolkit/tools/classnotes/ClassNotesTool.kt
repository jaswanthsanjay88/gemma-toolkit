package com.gemmatoolkit.tools.classnotes

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.tool.GemmaTool
import javax.inject.Inject

class ClassNotesTool @Inject constructor(
    private val session: ClassNotesSession,
    private val sharedEngine: LiteRtEngine
) : GemmaTool {
    override val id: String = "classnotes"
    override val title: String = "Class notes"
    override val subtitle: String = "Record lectures and summarize on-device"
    override val order: Int = 4
    override val voiceKeywords: List<String> = listOf("class notes", "notes", "record", "lecture", "class")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(9f, 3f),
                    size = Size(6f, 11f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(6f, 7f),
                    size = Size(12f, 10f),
                    style = stroke
                )
                drawLine(tint, Offset(12f, 17f), Offset(12f, 21f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            }
        }
    }

    @Composable
    override fun BrandBadge(modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 256f
            scale(s, s, Offset.Zero) {
                drawRoundRect(
                    color = Color(0xFF1B4D3E),
                    topLeft = Offset.Zero,
                    size = Size(256f, 256f),
                    cornerRadius = CornerRadius(56f, 56f)
                )
                val barRadius = CornerRadius(10f, 10f)
                drawRoundRect(Color.White, Offset(52f, 102f), Size(20f, 52f), barRadius)
                drawRoundRect(Color.White, Offset(85f, 74f), Size(20f, 108f), barRadius)
                drawRoundRect(Color(0xFFFF9000), Offset(118f, 54f), Size(20f, 148f), barRadius)
                drawRoundRect(Color.White, Offset(151f, 74f), Size(20f, 108f), barRadius)
                drawRoundRect(Color.White, Offset(184f, 102f), Size(20f, 52f), barRadius)
            }
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        ClassNotesScreen(
            session = session,
            sharedEngine = sharedEngine,
            onBack = onBack
        )
    }
}
