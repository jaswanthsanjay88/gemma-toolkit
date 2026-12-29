package com.gemmatoolkit.core.tool

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contract for every mini app in Gemma ToolKit.
 * Adding a new tool only requires implementing this interface and binding it with @IntoSet.
 * HomeScreen reads ToolRegistry dynamically and never needs editing.
 */
interface GemmaTool {
    val id: String
    val title: String
    val subtitle: String
    val order: Int
    val voiceKeywords: List<String>

    @Composable
    fun Icon(tint: Color, modifier: Modifier)

    @Composable
    fun EntryScreen(onBack: () -> Unit)
}

@Singleton
class ToolRegistry @Inject constructor(
    tools: Set<@JvmSuppressWildcards GemmaTool>
) {
    val all: List<GemmaTool> = tools.sortedBy { it.order }

    fun findById(id: String?): GemmaTool? = all.firstOrNull { it.id == id }

    fun matchVoiceQuery(query: String): GemmaTool? {
        val normalized = query.lowercase().trim()
        if (normalized.isEmpty()) return null
        return all.firstOrNull { tool ->
            normalized.contains(tool.title.lowercase()) ||
                tool.voiceKeywords.any { kw -> normalized.contains(kw.lowercase()) }
        }
    }
}
