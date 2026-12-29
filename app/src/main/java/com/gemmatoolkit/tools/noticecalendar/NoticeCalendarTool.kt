package com.gemmatoolkit.tools.noticecalendar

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
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.db.NoticeDao
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.tool.GemmaTool
import javax.inject.Inject

class NoticeCalendarTool @Inject constructor(
    private val sharedEngine: LiteRtEngine,
    private val apiKeyStore: ApiKeyStore,
    private val cloudClient: GemmaCloudClient,
    private val prefs: ToolkitPrefs,
    private val noticeDao: NoticeDao
) : GemmaTool {
    override val id: String = "noticecalendar"
    override val title: String = "Notice to calendar"
    override val subtitle: String = "Scan a notice photo and add it to your calendar"
    override val order: Int = 5
    override val voiceKeywords: List<String> =
        listOf("notice", "calendar", "event", "poster", "flyer", "deadline")

    @Composable
    override fun Icon(tint: Color, modifier: Modifier) {
        Canvas(modifier) {
            val s = size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(4f, 6f),
                    size = Size(16f, 14f),
                    cornerRadius = CornerRadius(2.5f, 2.5f),
                    style = stroke
                )
                drawLine(tint, Offset(4f, 10.5f), Offset(20f, 10.5f), strokeWidth = 1.8f)
                drawLine(tint, Offset(8.5f, 3.5f), Offset(8.5f, 7f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(tint, Offset(15.5f, 3.5f), Offset(15.5f, 7f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            }
        }
    }

    @Composable
    override fun EntryScreen(onBack: () -> Unit) {
        NoticeCalendarScreen(
            sharedEngine = sharedEngine,
            apiKeyStore = apiKeyStore,
            cloudClient = cloudClient,
            prefs = prefs,
            noticeDao = noticeDao,
            onBack = onBack
        )
    }
}
