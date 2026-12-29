package com.gemmatoolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gemmatoolkit.core.theme.ToolkitThemeAccess

/**
 * Compact pill switcher for "On-device / Cloud".
 * Uses neutral tones and an orange dot only — zero orange text.
 */
@Composable
fun EngineSwitchChip(
    useCloud: Boolean,
    onSelectOnDevice: () -> Unit,
    onSelectCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = ToolkitThemeAccess.tokens
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tokens.itemContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EngineChipSegment(
                label = "On-device",
                isSelected = !useCloud,
                onClick = onSelectOnDevice
            )
            EngineChipSegment(
                label = "Cloud",
                isSelected = useCloud,
                onClick = onSelectCloud
            )
        }
    }
}

@Composable
private fun EngineChipSegment(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val bg = if (isSelected) tokens.sheetBackground else tokens.itemContainer
    val textColor = if (isSelected) tokens.foreground else tokens.muted
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics {
                selected = isSelected
                contentDescription = if (isSelected) "$label selected" else "Switch to $label"
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tokens.accent)
            )
        }
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
