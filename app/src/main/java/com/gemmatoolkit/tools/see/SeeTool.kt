package com.gemmatoolkit.tools.see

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
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.tool.GemmaTool
import javax.inject.Inject

class SeeTool @Inject constructor(
    private val sharedEngine: LiteRtEngine,
    private val apiKeyStore: ApiKeyStore,
    private val cloudClient: GemmaCloudClient,
    private val prefs: ToolkitPrefs,
    private val speechService: SpeechService
) : GemmaTool {
    override val id: String = "see"
    override val title: String = "See"
    override val subtitle: String = "Ask out loud what's in front of the camera"
    override val order: Int = 2
    override val voiceKeywords: List<String> = listOf("see", "describe", "vision", "camera", "look")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val eye = Path().apply {
                    moveTo(2f, 12f)
                    quadraticTo(12f, 4f, 22f, 12f)
                    quadraticTo(12f, 20f, 2f, 12f)
                    close()
                }
                drawPath(eye, tint, style = stroke)
                drawCircle(tint, radius = 2.8f, center = Offset(12f, 12f), style = stroke)
            }
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        SeeScreen(
            sharedEngine = sharedEngine,
            apiKeyStore = apiKeyStore,
            cloudClient = cloudClient,
            prefs = prefs,
            speechService = speechService,
            onBack = onBack
        )
    }
}
