package com.example.equalizer.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.equalizer.R
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.AutoEq
import com.example.equalizer.dsp.HearingProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

private const val MAX_IMPORT_BYTES = 256 * 1024

@Composable
internal fun CorrectionSection(settings: AudioSettings, onChange: SettingsChange) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    val defaultName = stringResource(R.string.correction_pasted)

    fun import(text: String, name: String): Boolean {
        val gains = AutoEq.parse(text)
        error = gains == null
        if (gains != null) {
            onChange {
                it.copy(
                    correctionEnabled = true,
                    correctionName = name,
                    correctionDb = gains.toList(),
                )
            }
        }
        return gains != null
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = withContext(Dispatchers.IO) { readText(context, uri) }
            if (file == null) error = true else import(file.second, file.first)
        }
    }

    Section(
        title = stringResource(R.string.correction_title),
        description = stringResource(R.string.correction_description),
        dimWhenOff = false,
        checked = settings.correctionEnabled && settings.hasCorrection,
        onCheckedChange = { on -> if (settings.hasCorrection) onChange { it.copy(correctionEnabled = on) } },
    ) {
        Text(
            text = if (settings.hasCorrection) {
                stringResource(R.string.correction_loaded, settings.correctionName)
            } else {
                stringResource(R.string.correction_none)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (error) {
            Text(
                text = stringResource(R.string.correction_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Button(onClick = { searching = true }) {
                Text(stringResource(R.string.autoeq_search))
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 4.dp),
        ) {
            OutlinedButton(onClick = { openFile.launch(arrayOf("text/*", "application/octet-stream")) }) {
                Text(stringResource(R.string.correction_open))
            }
            OutlinedButton(onClick = { pasting = true }) {
                Text(stringResource(R.string.correction_paste))
            }
        }
        Text(
            text = stringResource(R.string.correction_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    if (searching) {
        AutoEqSearchDialog(
            onDismiss = { searching = false },
            onLoaded = { name, text -> if (import(text, name)) searching = false },
        )
    }

    if (pasting) {
        var text by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text(stringResource(R.string.correction_paste)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Filter 1: ON PK Fc 100 Hz Gain -3.0 dB Q 0.7") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { if (import(text, defaultName)) pasting = false },
                    enabled = text.isNotBlank(),
                ) {
                    Text(stringResource(R.string.correction_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { pasting = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** (display name, content) or null if the file cannot be read. */
private fun readText(context: Context, uri: Uri): Pair<String, String>? = try {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?.substringBeforeLast('.')
        // AutoEQ names its files "<Headphone> ParametricEQ.txt" and "<Headphone> GraphicEQ.txt".
        ?.removeSuffix(" ParametricEQ")
        ?.removeSuffix(" GraphicEQ")
        ?.removeSuffix(" FixedBandEQ")
        .orEmpty()
    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        stream.readNBytesCompat(MAX_IMPORT_BYTES)
    }
    if (bytes == null) null else name to bytes.decodeToString()
} catch (e: IOException) {
    null
} catch (e: SecurityException) {
    null
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

@Composable
internal fun HearingSection(state: ScreenState, actions: ScreenActions) {
    val settings = state.settings
    var testing by rememberSaveable { mutableStateOf(false) }

    Section(
        title = stringResource(R.string.hearing_title),
        description = stringResource(R.string.hearing_description),
        dimWhenOff = false,
        checked = settings.hearingEnabled && settings.hasHearingProfile,
        onCheckedChange = { on ->
            if (settings.hasHearingProfile) actions.onChange { it.copy(hearingEnabled = on) }
        },
    ) {
        if (settings.hasHearingProfile) {
            LabeledSlider(
                label = stringResource(R.string.loudness_amount),
                valueText = percent(settings.hearingAmount),
                value = settings.hearingAmount,
                onValueChange = { v -> actions.onChange { it.copy(hearingAmount = v) } },
                enabled = settings.hearingEnabled,
            )
            HearingResult(settings)
        } else {
            Text(
                text = stringResource(R.string.hearing_none),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Button(onClick = { testing = true }, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                stringResource(
                    if (settings.hasHearingProfile) R.string.hearing_repeat else R.string.hearing_start,
                ),
            )
        }
    }

    if (testing) {
        HearingTestDialog(
            foreground = state.foreground,
            onBypassChange = actions.onBypassChange,
            onFinish = { left, right ->
                actions.onChange {
                    it.copy(hearingEnabled = true, hearingLeftDb = left, hearingRightDb = right)
                }
                testing = false
            },
            onDismiss = { testing = false },
        )
    }
}

/** Correction per frequency and ear, as a compact table. */
@Composable
private fun HearingResult(settings: AudioSettings) {
    val (left, right) = remember(settings.hearingLeftDb, settings.hearingRightDb) {
        HearingProfile.correction(settings.hearingLeftDb, settings.hearingRightDb)
    }
    Column(Modifier.padding(top = 4.dp)) {
        Text(
            text = stringResource(R.string.hearing_result),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ResultRow("", HearingProfile.FREQUENCIES.map { frequencyLabel(it) })
        ResultRow(stringResource(R.string.ear_left_short), left.map { "+${it.roundToInt()}" })
        ResultRow(stringResource(R.string.ear_right_short), right.map { "+${it.roundToInt()}" })
    }
}

@Composable
private fun ResultRow(label: String, cells: List<String>) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(0.6f))
        cells.forEach { cell ->
            Text(cell, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        }
    }
}
