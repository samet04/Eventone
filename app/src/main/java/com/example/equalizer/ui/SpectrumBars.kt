package com.example.equalizer.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.equalizer.audio.SpectrumAnalyzer
import com.example.equalizer.dsp.SpectrumBallistics

/**
 * Draws the levels of [analyzer] as bars. A frame only redraws this layer; nothing is recomposed or
 * laid out, which is what keeps it smooth.
 *
 * [gainsDb] is added to each band, as the measurement happens before the equalizer.
 */
@Composable
internal fun SpectrumBars(
    analyzer: SpectrumAnalyzer,
    gainsDb: FloatArray,
    modifier: Modifier = Modifier,
) {
    val bands = gainsDb.size
    val ballistics = remember(analyzer) { SpectrumBallistics(bands) }
    val frame = remember { mutableLongStateOf(0L) }
    val currentGains by rememberUpdatedState(gainsDb)
    LaunchedEffect(analyzer) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                last = now
                if (ballistics.advance(analyzer.levelsDb, currentGains, seconds)) frame.longValue = now
            }
        }
    }
    val top = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    val bottom = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    Spacer(
        modifier
            .graphicsLayer()
            .drawWithCache {
                val brush = Brush.verticalGradient(listOf(top, bottom))
                val slot = size.width / bands
                val barWidth = (slot - 2.dp.toPx()).coerceAtLeast(slot * 0.6f)
                val corner = CornerRadius(minOf(barWidth / 2f, 2.dp.toPx()))
                onDrawBehind {
                    // Read here so that a new frame repeats the drawing and nothing else.
                    if (frame.longValue == 0L) return@onDrawBehind
                    ballistics.heights.forEachIndexed { band, fraction ->
                        val height = fraction * size.height
                        if (height < 0.5f) return@forEachIndexed
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(band * slot + (slot - barWidth) / 2f, size.height - height),
                            size = Size(barWidth, height),
                            cornerRadius = corner,
                        )
                    }
                }
            },
    )
}
