package com.example.equalizer.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.equalizer.R
import com.example.equalizer.audio.EngineStatus
import com.example.equalizer.audio.SpectrumAnalyzer
import com.example.equalizer.data.Profile
import com.example.equalizer.data.ThemeMode
import com.example.equalizer.data.UpdateStatus
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.Channel
import com.example.equalizer.dsp.EqualLoudness
import com.example.equalizer.dsp.HallRoom
import com.example.equalizer.dsp.ResponseCurve
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

typealias SettingsChange = ((AudioSettings) -> AudioSettings) -> Unit

/** Everything the screen shows. */
data class ScreenState(
    val settings: AudioSettings,
    val status: EngineStatus,
    val volumeFraction: Float,
    val bypass: Boolean,
    val canUndo: Boolean,
    val profilesEnabled: Boolean,
    val appProfilesEnabled: Boolean,
    /** Whether notification access reveals the playing app. */
    val mediaAccess: Boolean,
    val playingApp: String?,
    val device: Profile,
    val profiles: List<Profile>,
    /** Key of the profile that receives changes. */
    val activeProfile: String,
    /** False while the app is in the background; tone and analyzer pause then. */
    val foreground: Boolean,
    val themeMode: ThemeMode,
    val dynamicColor: Boolean,
    val startOnBoot: Boolean,
    val automaticUpdateCheck: Boolean,
    val updateStatus: UpdateStatus,
)

class ScreenActions(
    val onChange: SettingsChange,
    val onMasterChange: (Boolean) -> Unit,
    val onBypassChange: (Boolean) -> Unit,
    val onUndo: () -> Unit,
    val onProfilesEnabledChange: (Boolean) -> Unit,
    val onDeleteProfile: (String) -> Unit,
    val onAppProfilesEnabledChange: (Boolean) -> Unit,
    val onCreateAppProfile: (String) -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
    val onThemeModeChange: (ThemeMode) -> Unit,
    val onDynamicColorChange: (Boolean) -> Unit,
    val onStartOnBootChange: (Boolean) -> Unit,
    val onAutomaticUpdateCheckChange: (Boolean) -> Unit,
    val onCheckForUpdate: () -> Unit,
    val onOpenUrl: (String) -> Unit,
)

private enum class Page(val title: Int) {
    SOUND(R.string.tab_sound),
    DYNAMICS(R.string.tab_dynamics),
    SPACE(R.string.tab_space),
    PERSONAL(R.string.tab_personal),
}

@Composable
fun EqualizerScreen(state: ScreenState, actions: ScreenActions) {
    var page by rememberSaveable { mutableStateOf(Page.SOUND) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    if (showSettings) {
        SettingsScreen(state, actions, onClose = { showSettings = false })
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            Header(state, actions, onOpenSettings = { showSettings = true })
            PrimaryTabRow(
                selectedTabIndex = page.ordinal,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                Page.entries.forEach { entry ->
                    Tab(
                        selected = page == entry,
                        onClick = { page = entry },
                        text = { Text(stringResource(entry.title), maxLines = 1) },
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Outside the scroll container, so that content ends below the tabs.
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .alpha(if (state.settings.enabled) 1f else 0.55f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    Page.SOUND -> SoundPage(state, actions.onChange)
                    Page.DYNAMICS -> DynamicsPage(state, actions.onChange)
                    Page.SPACE -> SpacePage(state, actions.onChange)
                    Page.PERSONAL -> PersonalPage(state, actions)
                }
            }
        }
    }
}

@Composable
private fun Header(state: ScreenState, actions: ScreenActions, onOpenSettings: () -> Unit) {
    val switchLabel = stringResource(R.string.master_switch)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = statusText(state.settings.enabled, state.status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.status is EngineStatus.Unavailable) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.padding(end = 8.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.settings_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.settings.enabled,
                onCheckedChange = actions.onMasterChange,
                modifier = Modifier.semantics { contentDescription = switchLabel },
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.bypass,
                onClick = { actions.onBypassChange(!state.bypass) },
                enabled = state.settings.enabled,
                label = { Text(stringResource(R.string.compare_original)) },
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = actions.onUndo, enabled = state.canUndo) {
                Text(stringResource(R.string.undo))
            }
        }
    }
}

@Composable
private fun statusText(enabled: Boolean, status: EngineStatus): String = when {
    !enabled -> stringResource(R.string.status_off)
    status is EngineStatus.Unavailable -> stringResource(R.string.status_unavailable)
    status is EngineStatus.Running && status.global -> stringResource(R.string.status_global)
    status is EngineStatus.Running -> stringResource(R.string.status_sessions)
    else -> stringResource(R.string.status_starting)
}

// ---------------------------------------------------------------------------------------------
// Klang

@Composable
private fun SoundPage(state: ScreenState, onChange: SettingsChange) {
    GraphicEqSection(state, onChange)
    LoudnessSection(state.settings, state.volumeFraction, onChange)
    BassSection(state.settings, onChange)
    TrebleSection(state.settings, onChange)
}

@Composable
private fun GraphicEqSection(state: ScreenState, onChange: SettingsChange) {
    val settings = state.settings
    var editRight by rememberSaveable { mutableStateOf(false) }
    var inputBand by remember { mutableStateOf<Int?>(null) }
    val editsRight = !settings.eqLinked && editRight
    val gains = if (editsRight) settings.eqGainsRightDb else settings.eqGainsDb

    fun setGain(band: Int, gain: Float) = onChange { s ->
        if (editsRight && !s.eqLinked) {
            s.copy(eqGainsRightDb = s.eqGainsRightDb.toMutableList().also { it[band] = gain })
        } else {
            s.copy(eqGainsDb = s.eqGainsDb.toMutableList().also { it[band] = gain })
        }
    }

    Section(
        title = stringResource(R.string.eq_title),
        checked = settings.eqEnabled,
        onCheckedChange = { on -> onChange { it.copy(eqEnabled = on) } },
    ) {
        val spectrum = spectrumState(state.foreground)
        ResponseGraph(
            settings = settings,
            volumeFraction = state.volumeFraction,
            spectrumDb = spectrum.levels,
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = spectrum.shown,
                onClick = spectrum.toggle,
                label = { Text(stringResource(R.string.spectrum)) },
            )
            if (spectrum.unavailable) {
                Text(
                    text = stringResource(R.string.spectrum_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        val channelMode = when {
            settings.eqLinked -> null
            editRight -> Channel.RIGHT
            else -> Channel.LEFT
        }
        ChoiceRow(
            options = listOf(null, Channel.LEFT, Channel.RIGHT),
            selected = channelMode,
            label = { mode ->
                when (mode) {
                    null -> stringResource(R.string.eq_linked)
                    Channel.LEFT -> stringResource(R.string.eq_left)
                    Channel.RIGHT -> stringResource(R.string.eq_right)
                }
            },
            onSelect = { mode ->
                editRight = mode == Channel.RIGHT
                onChange { s ->
                    when {
                        mode == null -> s.copy(eqLinked = true)
                        // Splitting starts with both channels where the linked curve was.
                        s.eqLinked -> s.copy(eqLinked = false, eqGainsRightDb = s.eqGainsDb)
                        else -> s
                    }
                }
            },
            enabled = settings.eqEnabled,
            modifier = Modifier.padding(vertical = 4.dp),
        )

        val accent = if (editsRight) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.primary
        }
        Row(Modifier.fillMaxWidth()) {
            AudioSettings.EQ_FREQUENCIES.forEachIndexed { band, frequency ->
                EqFader(
                    gainDb = gains[band],
                    frequencyLabel = frequencyLabel(frequency),
                    enabled = settings.eqEnabled,
                    onGainChange = { gain -> setGain(band, gain) },
                    onRequestInput = { inputBand = band },
                    accent = accent,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            text = stringResource(R.string.eq_fader_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val preamp = remember(settings, state.volumeFraction) {
            val left = ResponseCurve.gainsDb(
                settings, state.volumeFraction, ResponseCurve.ENGINE_FREQUENCIES, Channel.LEFT,
            )
            val right = ResponseCurve.gainsDb(
                settings, state.volumeFraction, ResponseCurve.ENGINE_FREQUENCIES, Channel.RIGHT,
            )
            ResponseCurve.preampDb(left, right)
        }
        SwitchRow(
            title = stringResource(R.string.preamp_title),
            description = if (settings.autoPreamp) {
                stringResource(R.string.preamp_active, decibels(preamp, signed = true))
            } else {
                stringResource(R.string.preamp_description)
            },
            checked = settings.autoPreamp,
            onCheckedChange = { on -> onChange { it.copy(autoPreamp = on) } },
        )
        TextButton(
            onClick = {
                onChange {
                    it.copy(eqGainsDb = AudioSettings.flatEq(), eqGainsRightDb = AudioSettings.flatEq())
                }
            },
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(stringResource(R.string.eq_reset))
        }
    }

    inputBand?.let { band ->
        GainInputDialog(
            title = stringResource(
                R.string.eq_fader_description,
                frequencyLabel(AudioSettings.EQ_FREQUENCIES[band]),
            ),
            initialDb = gains[band],
            range = -AudioSettings.MAX_EQ_GAIN_DB..AudioSettings.MAX_EQ_GAIN_DB,
            onConfirm = { gain ->
                setGain(band, (gain * 2f).roundToInt() / 2f)
                inputBand = null
            },
            onDismiss = { inputBand = null },
        )
    }
}

private class SpectrumUi(
    val shown: Boolean,
    val levels: FloatArray?,
    val unavailable: Boolean,
    val toggle: () -> Unit,
)

/** Switches the analyzer, asks for the microphone permission it needs and smooths its output. */
@Composable
private fun spectrumState(foreground: Boolean): SpectrumUi {
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf(false) }
    var levels by remember { mutableStateOf<FloatArray?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> shown = granted }

    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    val active = shown && foreground && granted()
    DisposableEffect(active) {
        val analyzer = if (active) {
            SpectrumAnalyzer.create { incoming ->
                // Rise at once, fall slowly, like the meters on a mixing desk.
                val previous = levels
                levels = if (previous == null) {
                    incoming
                } else {
                    FloatArray(incoming.size) { i -> maxOf(incoming[i], previous[i] - 3f) }
                }
            }
        } else {
            null
        }
        unavailable = active && analyzer == null
        onDispose {
            analyzer?.release()
            levels = null
        }
    }

    return SpectrumUi(
        shown = shown,
        levels = levels,
        unavailable = unavailable,
        toggle = {
            when {
                shown -> shown = false
                granted() -> shown = true
                else -> permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
    )
}

@Composable
internal fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun LoudnessSection(
    settings: AudioSettings,
    volumeFraction: Float,
    onChange: SettingsChange,
) {
    Section(
        title = stringResource(R.string.loudness_title),
        description = stringResource(R.string.loudness_description),
        checked = settings.loudnessEnabled,
        onCheckedChange = { on -> onChange { it.copy(loudnessEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.loudness_amount),
            valueText = percent(settings.loudnessAmount),
            value = settings.loudnessAmount,
            onValueChange = { v -> onChange { it.copy(loudnessAmount = v) } },
            enabled = settings.loudnessEnabled,
        )
        val attenuation = if (settings.attenuatorEnabled) settings.attenuationDb else 0f
        val phon = EqualLoudness.listeningPhon(volumeFraction, attenuation).roundToInt()
        Text(
            text = stringResource(R.string.loudness_level, percent(volumeFraction), phon),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BassSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.bass_title),
        checked = settings.bassEnabled,
        onCheckedChange = { on -> onChange { it.copy(bassEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.bass_gain),
            valueText = decibels(settings.bassGainDb, signed = true),
            value = settings.bassGainDb,
            valueRange = 0f..AudioSettings.MAX_BASS_GAIN_DB,
            onValueChange = { v -> onChange { it.copy(bassGainDb = v.snap(0.5f)) } },
            enabled = settings.bassEnabled,
        )
        LabeledSlider(
            label = stringResource(R.string.shelf_frequency),
            valueText = "${settings.bassFrequencyHz.roundToInt()} Hz",
            value = settings.bassFrequencyHz,
            valueRange = AudioSettings.MIN_BASS_FREQUENCY_HZ..AudioSettings.MAX_BASS_FREQUENCY_HZ,
            onValueChange = { v -> onChange { it.copy(bassFrequencyHz = v.snap(5f)) } },
            enabled = settings.bassEnabled,
        )
    }
}

@Composable
private fun TrebleSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.treble_title),
        checked = settings.trebleEnabled,
        onCheckedChange = { on -> onChange { it.copy(trebleEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.bass_gain),
            valueText = decibels(settings.trebleGainDb, signed = true),
            value = settings.trebleGainDb,
            valueRange = 0f..AudioSettings.MAX_TREBLE_GAIN_DB,
            onValueChange = { v -> onChange { it.copy(trebleGainDb = v.snap(0.5f)) } },
            enabled = settings.trebleEnabled,
        )
        LabeledSlider(
            label = stringResource(R.string.shelf_frequency),
            valueText = frequencyText(settings.trebleFrequencyHz),
            value = settings.trebleFrequencyHz,
            valueRange = AudioSettings.MIN_TREBLE_FREQUENCY_HZ..AudioSettings.MAX_TREBLE_FREQUENCY_HZ,
            onValueChange = { v -> onChange { it.copy(trebleFrequencyHz = v.snap(250f)) } },
            enabled = settings.trebleEnabled,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Dynamik

@Composable
private fun DynamicsPage(state: ScreenState, onChange: SettingsChange) {
    val settings = state.settings
    val status = state.status
    if (status is EngineStatus.Running && !status.dynamicsSupported) {
        Text(
            text = stringResource(R.string.dynamics_unsupported),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    CompressorSection(settings, onChange)
    LevelerSection(settings, onChange)
    DynamicBassSection(settings, onChange)
    GateSection(settings, onChange)
    LimiterSection(settings, onChange)
    AttenuatorSection(settings, onChange)
    BalanceSection(settings, onChange)
}

@Composable
private fun CompressorSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.compressor_title),
        description = stringResource(R.string.compressor_description),
        checked = settings.compressorEnabled,
        onCheckedChange = { on -> onChange { it.copy(compressorEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.loudness_amount),
            valueText = percent(settings.compressorAmount),
            value = settings.compressorAmount,
            onValueChange = { v -> onChange { it.copy(compressorAmount = v.snap(0.01f)) } },
            enabled = settings.compressorEnabled,
        )
        if (settings.compressorEnabled && !settings.limiterEnabled) {
            Text(
                text = stringResource(R.string.compressor_limiter_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LevelerSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.leveler_title),
        description = stringResource(R.string.leveler_description),
        checked = settings.levelerEnabled,
        onCheckedChange = { on -> onChange { it.copy(levelerEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.loudness_amount),
            valueText = percent(settings.levelerAmount),
            value = settings.levelerAmount,
            onValueChange = { v -> onChange { it.copy(levelerAmount = v.snap(0.01f)) } },
            enabled = settings.levelerEnabled,
        )
        if (settings.levelerEnabled && settings.compressorEnabled) {
            Text(
                text = stringResource(R.string.leveler_compressor_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DynamicBassSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.dynamic_bass_title),
        description = stringResource(R.string.dynamic_bass_description),
        checked = settings.dynamicBassEnabled,
        onCheckedChange = { on -> onChange { it.copy(dynamicBassEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.bass_gain),
            valueText = decibels(settings.dynamicBassDb, signed = true),
            value = settings.dynamicBassDb,
            valueRange = 0f..AudioSettings.MAX_DYNAMIC_BASS_DB,
            onValueChange = { v -> onChange { it.copy(dynamicBassDb = v.snap(0.5f)) } },
            enabled = settings.dynamicBassEnabled,
        )
    }
}

@Composable
private fun GateSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.gate_title),
        description = stringResource(R.string.gate_description),
        checked = settings.gateEnabled,
        onCheckedChange = { on -> onChange { it.copy(gateEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.limiter_threshold),
            valueText = decibels(settings.gateThresholdDb, signed = false),
            value = settings.gateThresholdDb,
            valueRange = AudioSettings.MIN_GATE_THRESHOLD_DB..AudioSettings.MAX_GATE_THRESHOLD_DB,
            onValueChange = { v -> onChange { it.copy(gateThresholdDb = v.snap(1f)) } },
            enabled = settings.gateEnabled,
        )
    }
}

@Composable
private fun AttenuatorSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.attenuator_title),
        description = stringResource(R.string.attenuator_description),
        checked = settings.attenuatorEnabled,
        onCheckedChange = { on -> onChange { it.copy(attenuatorEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.attenuator_amount),
            valueText = decibels(-settings.attenuationDb, signed = true),
            value = settings.attenuationDb,
            valueRange = 0f..AudioSettings.MAX_ATTENUATION_DB,
            onValueChange = { v -> onChange { it.copy(attenuationDb = v.snap(0.5f)) } },
            enabled = settings.attenuatorEnabled,
        )
    }
}

@Composable
private fun BalanceSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.balance_title),
        checked = settings.balanceEnabled,
        onCheckedChange = { on -> onChange { it.copy(balanceEnabled = on) } },
    ) {
        val amount = percent(abs(settings.balance))
        LabeledSlider(
            label = stringResource(R.string.balance_label),
            valueText = when {
                settings.balance < 0f -> stringResource(R.string.balance_left, amount)
                settings.balance > 0f -> stringResource(R.string.balance_right, amount)
                else -> stringResource(R.string.balance_center)
            },
            value = settings.balance,
            valueRange = -1f..1f,
            onValueChange = { v -> onChange { it.copy(balance = v.snap(0.02f)) } },
            enabled = settings.balanceEnabled,
        )
    }
}

@Composable
private fun LimiterSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.limiter_title),
        description = stringResource(R.string.limiter_description),
        checked = settings.limiterEnabled,
        onCheckedChange = { on -> onChange { it.copy(limiterEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.limiter_threshold),
            valueText = decibels(settings.limiterThresholdDb, signed = false),
            value = settings.limiterThresholdDb,
            valueRange = AudioSettings.MIN_LIMITER_THRESHOLD_DB..0f,
            onValueChange = { v -> onChange { it.copy(limiterThresholdDb = v.snap(0.5f)) } },
            enabled = settings.limiterEnabled,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Raum

@Composable
private fun SpacePage(state: ScreenState, onChange: SettingsChange) {
    // Before the engine runs it is unknown which effects reach every app, so nothing is claimed.
    val running = state.status as? EngineStatus.Running
    if (running != null && (!running.hallGlobal || !running.virtualizerGlobal)) {
        val hall = stringResource(R.string.hall_title)
        val virtualizer = stringResource(R.string.virtualizer_title)
        val limited = when {
            !running.hallGlobal && !running.virtualizerGlobal ->
                stringResource(R.string.join_and, hall, virtualizer)

            !running.hallGlobal -> hall
            else -> virtualizer
        }
        Text(
            text = stringResource(R.string.session_note, limited, running.sessions),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HallSection(state.settings, onChange)
    VirtualizerSection(state.settings, onChange)
}

@Composable
private fun HallSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.hall_title),
        checked = settings.hallEnabled,
        onCheckedChange = { on -> onChange { it.copy(hallEnabled = on) } },
    ) {
        ChoiceRow(
            options = HallRoom.entries,
            selected = settings.hallRoom,
            label = { room ->
                stringResource(
                    when (room) {
                        HallRoom.ROOM -> R.string.room_room
                        HallRoom.HALL -> R.string.room_hall
                        HallRoom.PLATE -> R.string.room_plate
                        HallRoom.CATHEDRAL -> R.string.room_cathedral
                    },
                )
            },
            onSelect = { room -> onChange { it.copy(hallRoom = room) } },
            enabled = settings.hallEnabled,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        LabeledSlider(
            label = stringResource(R.string.hall_size),
            valueText = percent(settings.hallSize),
            value = settings.hallSize,
            onValueChange = { v -> onChange { it.copy(hallSize = v) } },
            enabled = settings.hallEnabled,
        )
        LabeledSlider(
            label = stringResource(R.string.hall_mix),
            valueText = percent(settings.hallMix),
            value = settings.hallMix,
            onValueChange = { v -> onChange { it.copy(hallMix = v) } },
            enabled = settings.hallEnabled,
        )
    }
}

@Composable
private fun VirtualizerSection(settings: AudioSettings, onChange: SettingsChange) {
    Section(
        title = stringResource(R.string.virtualizer_title),
        description = stringResource(R.string.virtualizer_description),
        checked = settings.virtualizerEnabled,
        onCheckedChange = { on -> onChange { it.copy(virtualizerEnabled = on) } },
    ) {
        LabeledSlider(
            label = stringResource(R.string.loudness_amount),
            valueText = percent(settings.virtualizerStrength),
            value = settings.virtualizerStrength,
            onValueChange = { v -> onChange { it.copy(virtualizerStrength = v.snap(0.01f)) } },
            enabled = settings.virtualizerEnabled,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Anpassung

@Composable
private fun PersonalPage(state: ScreenState, actions: ScreenActions) {
    DeviceProfilesSection(state, actions)
    AppProfilesSection(state, actions)
    CorrectionSection(state.settings, actions.onChange)
    HearingSection(state, actions)
}

internal fun frequencyLabel(hz: Float): String = when {
    hz >= 1000f -> "${(hz / 1000f).roundToInt()}k"
    else -> hz.roundToInt().toString()
}

private fun frequencyText(hz: Float): String = when {
    hz >= 1000f -> String.format(Locale.getDefault(), "%.2f kHz", hz / 1000f)
    else -> "${hz.roundToInt()} Hz"
}

internal fun percent(fraction: Float) = "${(fraction * 100f).roundToInt()} %"

internal fun decibels(value: Float, signed: Boolean): String {
    val format = if (signed && value != 0f) "%+.1f dB" else "%.1f dB"
    return String.format(Locale.getDefault(), format, value)
}

private fun Float.snap(step: Float) = (this / step).roundToInt() * step
