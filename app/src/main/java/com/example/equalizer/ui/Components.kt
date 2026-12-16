package com.example.equalizer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.equalizer.R
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.Channel
import com.example.equalizer.dsp.ResponseCurve
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

private const val FADER_STEP_DB = 0.5f
private const val GRAPH_RANGE_DB = 18f
private const val GRAPH_POINTS = 120
private const val SPECTRUM_RANGE_DB = 48f

/** One octave per fader, so that each fader sits exactly below its frequency in the graph. */
private val GRAPH_MIN_HZ = AudioSettings.EQ_FREQUENCIES.first() / 2f.pow(0.5f)
private val GRAPH_OCTAVES = AudioSettings.EQ_FREQUENCIES.size.toFloat()

@Composable
fun Section(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    /** False where the content is how the section is set up, e.g. importing a file. */
    dimWhenOff: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            ) {
                SectionTitle(title, description, Modifier.weight(1f).padding(end = 12.dp))
                Switch(checked = checked, onCheckedChange = null)
            }
            Column(
                modifier = Modifier
                    .alpha(if (checked || !dimWhenOff) 1f else 0.5f)
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                content = content,
            )
        }
    }
}

/** A section without its own switch, for tools rather than effects. */
@Composable
fun PlainSection(
    title: String,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            SectionTitle(title, description, Modifier.padding(bottom = 8.dp))
            content()
        }
    }
}

@Composable
private fun SectionTitle(title: String, description: String?, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    enabled: Boolean,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

/** One of several exclusive options, shown as a segmented button row. */
@Composable
fun <T> ChoiceRow(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                enabled = enabled,
                icon = {},
            ) {
                Text(label(option), maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private sealed interface PressOutcome {
    data class Tap(val upTimeMillis: Long) : PressOutcome
    data class Drag(val startY: Float) : PressOutcome
    data object LongPress : PressOutcome
}

@Composable
fun EqFader(
    gainDb: Float,
    frequencyLabel: String,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    onRequestInput: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val maxGain = AudioSettings.MAX_EQ_GAIN_DB
    val currentGain by rememberUpdatedState(gainDb)
    val currentOnChange by rememberUpdatedState(onGainChange)
    val currentOnInput by rememberUpdatedState(onRequestInput)
    val track = MaterialTheme.colorScheme.outlineVariant
    val knob = MaterialTheme.colorScheme.onSurface
    val faderDescription = stringResource(R.string.eq_fader_description, frequencyLabel)
    val resetLabel = stringResource(R.string.eq_fader_reset)
    val inputLabel = stringResource(R.string.eq_fader_input)
    val gainText = when {
        gainDb > 0f -> "+${formatGain(gainDb)}"
        else -> formatGain(gainDb)
    }

    fun snapped(gain: Float) =
        ((gain / FADER_STEP_DB).roundToInt() * FADER_STEP_DB).coerceIn(-maxGain, maxGain)

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = gainText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .semantics {
                    contentDescription = faderDescription
                    stateDescription = "$gainText dB"
                    progressBarRangeInfo = ProgressBarRangeInfo(gainDb, -maxGain..maxGain)
                    if (enabled) {
                        setProgress { target ->
                            currentOnChange(snapped(target))
                            true
                        }
                        customActions = listOf(
                            CustomAccessibilityAction(resetLabel) {
                                currentOnChange(0f)
                                true
                            },
                            CustomAccessibilityAction(inputLabel) {
                                currentOnInput()
                                true
                            },
                        )
                    } else {
                        disabled()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    var lastTapUp = 0L
                    // Relative dragging: touching a fader while scrolling must not move it.
                    // A double tap resets the fader, a long press opens the number input.
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val slop = viewConfiguration.touchSlop
                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var result: PressOutcome
                            while (true) {
                                val change = awaitPointerEvent().changes
                                    .firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    change?.consume()
                                    result = PressOutcome.Tap(change?.uptimeMillis ?: down.uptimeMillis)
                                    break
                                }
                                change.consume()
                                if (abs(change.position.y - down.position.y) > slop) {
                                    result = PressOutcome.Drag(change.position.y)
                                    break
                                }
                            }
                            result
                        } ?: PressOutcome.LongPress

                        when (outcome) {
                            is PressOutcome.Tap -> {
                                if (down.uptimeMillis - lastTapUp < viewConfiguration.doubleTapTimeoutMillis) {
                                    currentOnChange(0f)
                                    lastTapUp = 0L
                                } else {
                                    lastTapUp = outcome.upTimeMillis
                                }
                            }

                            PressOutcome.LongPress -> {
                                currentOnInput()
                                do {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            }

                            is PressOutcome.Drag -> {
                                val travel = size.height - 2 * KNOB_MARGIN_PX
                                var exact = currentGain
                                var lastY = outcome.startY
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    change.consume()
                                    exact -= (change.position.y - lastY) / travel * (2 * maxGain)
                                    exact = exact.coerceIn(-maxGain, maxGain)
                                    lastY = change.position.y
                                    val gain = snapped(exact)
                                    if (gain != currentGain) currentOnChange(gain)
                                }
                            }
                        }
                    }
                },
        ) {
            val x = size.width / 2f
            val top = KNOB_MARGIN_PX
            val bottom = size.height - KNOB_MARGIN_PX
            val y = bottom - (gainDb + maxGain) / (2 * maxGain) * (bottom - top)
            val centre = (top + bottom) / 2f
            val width = 3.dp.toPx()

            drawLine(track, Offset(x, top), Offset(x, bottom), width, StrokeCap.Round)
            drawLine(
                color = track,
                start = Offset(x - 7.dp.toPx(), centre),
                end = Offset(x + 7.dp.toPx(), centre),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(accent, Offset(x, centre), Offset(x, y), width, StrokeCap.Round)

            val knobSize = Size(20.dp.toPx(), 10.dp.toPx())
            drawRoundRect(
                color = if (enabled) knob else track,
                topLeft = Offset(x - knobSize.width / 2f, y - knobSize.height / 2f),
                size = knobSize,
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
        }
        Text(
            text = frequencyLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private const val KNOB_MARGIN_PX = 24f

private fun formatGain(gain: Float): String =
    if (gain == gain.roundToInt().toFloat()) gain.roundToInt().toString()
    else String.format(Locale.getDefault(), "%.1f", gain)

/** Asks for an exact value, e.g. after a long press on a fader. */
@Composable
fun GainInputDialog(
    title: String,
    initialDb: Float,
    range: ClosedFloatingPointRange<Float>,
    onConfirm: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(formatGain(initialDb)) }
    val value = text.replace(',', '.').toFloatOrNull()
    val valid = value != null && value in range
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                suffix = { Text("dB") },
                isError = !valid,
                supportingText = {
                    Text(
                        stringResource(
                            R.string.input_range,
                            formatGain(range.start),
                            formatGain(range.endInclusive),
                        ),
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (value != null) onConfirm(value) }, enabled = valid) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Shows the summed curve of all frequency-dependent effects, both channels when they differ, and
 * optionally the live spectrum behind it.
 */
@Composable
fun ResponseGraph(
    settings: AudioSettings,
    volumeFraction: Float,
    modifier: Modifier = Modifier,
    spectrumDb: FloatArray? = null,
) {
    val frequencies = remember {
        FloatArray(GRAPH_POINTS) { i ->
            GRAPH_MIN_HZ * 2f.pow(GRAPH_OCTAVES * i / (GRAPH_POINTS - 1))
        }
    }
    val curves = remember(settings, volumeFraction) {
        val left = ResponseCurve.gainsDb(settings, volumeFraction, frequencies, Channel.LEFT)
        val right = ResponseCurve.gainsDb(settings, volumeFraction, frequencies, Channel.RIGHT)
        left to right.takeUnless { it.contentEquals(left) }
    }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val leftColor = MaterialTheme.colorScheme.primary
    val rightColor = MaterialTheme.colorScheme.tertiary
    val spectrumColor = MaterialTheme.colorScheme.onSurfaceVariant
    val description = stringResource(R.string.eq_graph_description)

    Canvas(modifier.semantics { contentDescription = description }) {
        fun xOf(hz: Float) = log2(hz / GRAPH_MIN_HZ) / GRAPH_OCTAVES * size.width
        fun yOf(db: Float) =
            size.height / 2f - db.coerceIn(-GRAPH_RANGE_DB, GRAPH_RANGE_DB) / GRAPH_RANGE_DB *
                (size.height / 2f)

        if (spectrumDb != null) drawSpectrum(spectrumDb, spectrumColor, ::xOf)

        for (db in listOf(-12f, -6f, 6f, 12f)) {
            drawLine(grid.copy(alpha = 0.35f), Offset(0f, yOf(db)), Offset(size.width, yOf(db)))
        }
        drawLine(grid, Offset(0f, yOf(0f)), Offset(size.width, yOf(0f)))

        fun curve(gains: FloatArray, color: Color, fill: Boolean) {
            val line = Path()
            frequencies.forEachIndexed { i, hz ->
                if (i == 0) line.moveTo(xOf(hz), yOf(gains[i])) else line.lineTo(xOf(hz), yOf(gains[i]))
            }
            if (fill) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(size.width, yOf(0f))
                    lineTo(0f, yOf(0f))
                    close()
                }
                drawPath(area, color.copy(alpha = 0.16f))
            }
            drawPath(
                path = line,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        val (left, right) = curves
        curve(left, leftColor, fill = right == null)
        if (right != null) curve(right, rightColor, fill = false)
    }
}

/** Third-octave bars, scaled to the loudest band so that quiet music still shows its shape. */
private fun DrawScope.drawSpectrum(levelsDb: FloatArray, color: Color, xOf: (Float) -> Float) {
    val top = levelsDb.max()
    val floor = top - SPECTRUM_RANGE_DB
    val centres = ResponseCurve.ENGINE_FREQUENCIES
    val cutoffs = ResponseCurve.ENGINE_CUTOFFS
    val gap = 1.dp.toPx()
    levelsDb.forEachIndexed { band, db ->
        val low = if (band == 0) centres[0] / 2f.pow(1f / 6f) else cutoffs[band - 1]
        val left = xOf(low).coerceAtLeast(0f) + gap
        val right = xOf(cutoffs[band]).coerceAtMost(size.width) - gap
        if (right <= left) return@forEachIndexed
        val fraction = ((db - floor) / SPECTRUM_RANGE_DB).coerceIn(0f, 1f)
        val height = fraction * size.height
        drawRect(
            color = color.copy(alpha = 0.22f),
            topLeft = Offset(left, size.height - height),
            size = Size(right - left, height),
        )
    }
}
