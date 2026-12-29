package com.gemmatoolkit.tools.formhelper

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
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.tool.GemmaTool
import javax.inject.Inject

class FormHelperTool @Inject constructor(
    private val sharedEngine: LiteRtEngine,
    private val speechService: SpeechService,
    private val historyRepository: FormHistoryRepository
) : GemmaTool {
    override val id: String = "formhelper"
    override val title: String = "Form helper"
    override val subtitle: String = "Explain form fields and answer by voice"
    override val order: Int = 3
    override val voiceKeywords: List<String> = listOf("form", "form helper", "paperwork", "document")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(5f, 3f),
                    size = Size(14f, 18f),
                    cornerRadius = CornerRadius(2f, 2f),
                    style = stroke
                )
                drawLine(tint, Offset(8f, 8f), Offset(16f, 8f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(tint, Offset(8f, 12f), Offset(16f, 12f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(tint, Offset(8f, 16f), Offset(13f, 16f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            }
        }
    }

    @Composable
    override fun BrandBadge(modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 256f
            scale(s, s, Offset.Zero) {
                val base = Color(0xFF1E4D7B)
                drawRoundRect(
                    color = base,
                    topLeft = Offset.Zero,
                    size = Size(256f, 256f),
                    cornerRadius = CornerRadius(56f, 56f)
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(64f, 44f),
                    size = Size(128f, 168f),
                    cornerRadius = CornerRadius(24f, 24f)
                )
                drawRoundRect(
                    color = base,
                    topLeft = Offset(88f, 76f),
                    size = Size(54f, 16f),
                    cornerRadius = CornerRadius(8f, 8f)
                )
                drawRoundRect(
                    color = base,
                    topLeft = Offset(88f, 112f),
                    size = Size(80f, 16f),
                    cornerRadius = CornerRadius(8f, 8f)
                )
                drawRoundRect(
                    color = base,
                    topLeft = Offset(88f, 148f),
                    size = Size(44f, 16f),
                    cornerRadius = CornerRadius(8f, 8f)
                )
                drawCircle(
                    color = Color(0xFFFF9000),
                    radius = 14f,
                    center = Offset(156f, 156f)
                )
            }
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        FormHelperScreen(
            sharedEngine = sharedEngine,
            speechService = speechService,
            historyRepository = historyRepository,
            onBack = onBack
        )
    }
}
