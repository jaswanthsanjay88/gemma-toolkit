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

    /**
     * Full-colour 1:1 rounded-square brand mark (256x256 geometric family) for mini-app tiles.
     * Defaults to the monochrome [Icon] if a tool does not define a custom brand badge.
     */
    @Composable
    fun BrandBadge(modifier: Modifier) {
        Icon(tint = Color(0xFF111111), modifier = modifier)
    }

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
