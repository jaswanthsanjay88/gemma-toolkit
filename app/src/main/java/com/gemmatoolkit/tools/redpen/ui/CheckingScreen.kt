package com.gemmatoolkit.tools.redpen.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CheckingScreen(
    bitmap: Bitmap?,
    statusText: String,
    streamPreview: String,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)
    val reduced = rememberReducedMotion()
    val scan by if (!reduced) {
        rememberInfiniteTransition(label = "Scan").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
            label = "Line position"
        )
    } else {
        remember { mutableFloatStateOf(0.5f) }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Captured notebook photo",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            // Subtle dim scrim so scan line & status pop cleanly
            Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.28f)))
        }

        // Animated yellow scan line
        Canvas(Modifier.fillMaxSize()) {
            val thickness = 3.dp.toPx()
            val y = (size.height - thickness) * scan
            // Soft glow band above the line
            drawRect(
                Yellow.copy(alpha = 0.16f),
                Offset(0f, (y - 36.dp.toPx()).coerceAtLeast(0f)),
                Size(size.width, 36.dp.toPx())
            )
            drawRect(Yellow, Offset(0f, y), Size(size.width, thickness))
        }

        // Top cancel pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Start
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Ink.copy(alpha = 0.78f))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    "Cancel",
                    color = Paper,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp)
                )
            }
        }

        // Bottom live status card
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Ink)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .semantics { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(8.dp).background(Yellow, CircleShape))
                Text(
                    statusText,
                    color = Paper,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, lineHeight = 20.sp)
                )
            }

            if (streamPreview.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(BlockShape)
                        .background(Ink.copy(alpha = 0.78f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        streamPreview.replace("\n", " ").takeLast(110),
                        color = Yellow.copy(alpha = 0.92f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                    )
                }
            }
        }
    }
}
