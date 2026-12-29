package com.gemmatoolkit.tools.scamcheck

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.tool.GemmaTool
import javax.inject.Inject

class ScamCheckTool @Inject constructor(
    private val sharedEngine: LiteRtEngine
) : GemmaTool {
    override val id: String = "scamcheck"
    override val title: String = "Scam check"
    override val subtitle: String = "Check suspicious texts or screenshots offline"
    override val order: Int = 6
    override val voiceKeywords: List<String> =
        listOf("scam", "phishing", "spam", "sms", "suspicious", "fraud", "upi")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val shield = Path().apply {
                    moveTo(12f, 3f)
                    lineTo(19f, 6f)
                    lineTo(19f, 11.5f)
                    cubicTo(19f, 16.2f, 15.8f, 19.6f, 12f, 21f)
                    cubicTo(8.2f, 19.6f, 5f, 16.2f, 5f, 11.5f)
                    lineTo(5f, 6f)
                    close()
                }
                drawPath(shield, tint, style = stroke)
                drawLine(tint, Offset(12f, 8.5f), Offset(12f, 13f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawCircle(tint, radius = 1f, center = Offset(12f, 16f))
            }
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        ScamCheckScreen(
            sharedEngine = sharedEngine,
            onBack = onBack
        )
    }
}
