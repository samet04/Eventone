package com.example.equalizer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.equalizer.R
import com.example.equalizer.audio.TestTone
import com.example.equalizer.dsp.Channel
import com.example.equalizer.dsp.HearingProfile
import kotlin.math.roundToInt

private const val START_LEVEL_DB = -40f

/**
 * Method of adjustment: for each ear and frequency, the user sets the quietest level at which the
 * pulsed tone is still audible. All effects are bypassed meanwhile, so the result describes the
 * ear and the headphones, not the current settings.
 */
@Composable
internal fun HearingTestDialog(
    foreground: Boolean,
    onBypassChange: (Boolean) -> Unit,
    onFinish: (left: List<Float>, right: List<Float>) -> Unit,
    onDismiss: () -> Unit,
) {
    val frequencies = HearingProfile.FREQUENCIES
    val steps = remember {
        listOf(Channel.LEFT, Channel.RIGHT).flatMap { ear -> frequencies.indices.map { ear to it } }
    }
    var step by remember { mutableIntStateOf(-1) }
    var level by remember { mutableFloatStateOf(START_LEVEL_DB) }
    val results = remember { mutableStateListOf<Float>() }
    var tone by remember { mutableStateOf<TestTone?>(null) }

    val running = step >= 0 && foreground
    DisposableEffect(running) {
        if (running) onBypassChange(true)
        val created = if (running) TestTone() else null
        tone = created
        onDispose {
            created?.release()
            tone = null
            if (running) onBypassChange(false)
        }
    }
    val current = steps.getOrNull(step)
    SideEffect {
        tone?.apply {
            if (current != null) {
                channel = current.first
                frequencyHz = frequencies[current.second]
            }
            levelDb = level
        }
    }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.hearing_title)) },
        text = {
            if (current == null) {
                Text(stringResource(R.string.hearing_intro))
            } else {
                TestStep(
                    ear = current.first,
                    frequencyHz = frequencies[current.second],
                    progress = (step + 1f) / steps.size,
                    level = level,
                    onLevelChange = { level = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (step >= 0) results += level
                    if (step == steps.lastIndex) {
                        val left = results.take(frequencies.size)
                        val right = results.drop(frequencies.size)
                        onFinish(left, right)
                    } else {
                        step++
                        level = START_LEVEL_DB
                    }
                },
            ) {
                Text(
                    stringResource(
                        when (step) {
                            -1 -> R.string.hearing_begin
                            steps.lastIndex -> R.string.hearing_done
                            else -> R.string.hearing_next
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TestStep(
    ear: Channel,
    frequencyHz: Float,
    progress: Float,
    level: Float,
    onLevelChange: (Float) -> Unit,
) {
    val levelLabel = stringResource(R.string.hearing_level)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text(
            text = stringResource(
                R.string.hearing_step,
                stringResource(if (ear == Channel.LEFT) R.string.ear_left else R.string.ear_right),
                "${frequencyLabel(frequencyHz)}Hz",
            ),
            style = MaterialTheme.typography.titleMedium,
            color = if (ear == Channel.LEFT) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiary
            },
        )
        Text(stringResource(R.string.hearing_instruction), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = level,
            onValueChange = { onLevelChange(it.roundToInt().toFloat()) },
            valueRange = HearingProfile.MIN_LEVEL_DB..HearingProfile.MAX_LEVEL_DB,
            modifier = Modifier.semantics { contentDescription = levelLabel },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onLevelChange((level - 1f).coerceAtLeast(HearingProfile.MIN_LEVEL_DB)) },
            ) { Text("−") }
            Text(
                text = decibels(level, signed = false),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            OutlinedButton(
                onClick = { onLevelChange((level + 1f).coerceAtMost(HearingProfile.MAX_LEVEL_DB)) },
            ) { Text("+") }
        }
    }
}
