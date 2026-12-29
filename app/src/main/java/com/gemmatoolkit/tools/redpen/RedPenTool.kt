package com.gemmatoolkit.tools.redpen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.tool.GemmaTool
import com.gemmatoolkit.tools.redpen.ui.RedPenApp
import com.gemmatoolkit.tools.redpen.ui.RedPenMark
import com.gemmatoolkit.tools.redpen.ui.Yellow
import javax.inject.Inject

class RedPenTool @Inject constructor(
    private val sharedEngine: LiteRtEngine,
    private val downloadController: ModelDownloadController
) : GemmaTool {
    override val id: String = "redpen"
    override val title: String = "RedPen"
    override val subtitle: String = "Find the first wrong step in handwritten math"
    override val order: Int = 1
    override val voiceKeywords: List<String> = listOf("red pen", "math", "maths", "homework", "equation")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawLine(tint, Offset(4f, 6f), Offset(14f, 6f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(tint, Offset(4f, 11f), Offset(19f, 11f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                val loop = Path().apply {
                    moveTo(15f, 14f)
                    cubicTo(8f, 13f, 3f, 15f, 4f, 18f)
                    cubicTo(5f, 21f, 16f, 21f, 19f, 18f)
                    cubicTo(21f, 16f, 19f, 14f, 15f, 14f)
                }
                drawPath(loop, tint, style = stroke)
            }
        }
    }

    @Composable
    override fun BrandBadge(modifier: Modifier) {
        // Reuse RedPen's authentic existing brand logo verbatim.
        BoxWithConstraints(modifier = modifier) {
            val side = minOf(maxWidth, maxHeight)
            RedPenMark(size = side, containerColor = Yellow)
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        RedPenApp(
            sharedEngine = sharedEngine,
            modelFile = sharedEngine.currentModelFile(),
            onExit = onBack,
            onDeleteModel = {
                sharedEngine.currentSpec()?.let { spec ->
                    sharedEngine.close()
                    downloadController.deleteModel(spec)
                }
                onBack()
            }
        )
    }
}
