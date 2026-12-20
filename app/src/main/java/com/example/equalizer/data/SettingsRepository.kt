package com.example.equalizer.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.example.equalizer.audio.EngineStatus
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.HallRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import org.json.JSONException
import org.json.JSONObject

/**
 * Single source of truth shared by the UI and the service.
 *
 * Exactly one profile is active at a time: the profile of the playing app if it has one,
 * otherwise the profile of the output device if device profiles are on, otherwise the base
 * settings. Changes are saved to the active profile, and switching profiles loads the stored
 * settings. The master switch is not part of a profile.
 */
class SettingsRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val profilePrefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val _settings = MutableStateFlow(prefs.readSettings() ?: AudioSettings())
    val settings: StateFlow<AudioSettings> = _settings.asStateFlow()

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Stopped)
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _volumeFraction = MutableStateFlow(readVolumeFraction())
    /** Device media volume, 0..1. */
    val volumeFraction: StateFlow<Float> = _volumeFraction.asStateFlow()

    private val _bypass = MutableStateFlow(false)
    /** Temporarily plays the original sound, for comparison and for the hearing test. */
    val bypass: StateFlow<Boolean> = _bypass.asStateFlow()

    private val history = ArrayDeque<AudioSettings>()
    private var lastChangeAt = 0L
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _profilesEnabled = MutableStateFlow(prefs.getBoolean(KEY_PROFILES, false))
    /** Whether every output device keeps its own settings. */
    val profilesEnabled: StateFlow<Boolean> = _profilesEnabled.asStateFlow()

    private val _appProfilesEnabled = MutableStateFlow(prefs.getBoolean(KEY_APP_PROFILES, false))
    /** Whether apps with a profile get their own settings while they play. */
    val appProfilesEnabled: StateFlow<Boolean> = _appProfilesEnabled.asStateFlow()

    private val _playingApp = MutableStateFlow<String?>(null)
    /** Package of the app that last announced its playback; see [onPlaybackAnnounced]. */
    val playingApp: StateFlow<String?> = _playingApp.asStateFlow()

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_COLOR, true))
    /** Material You: take the colors from the wallpaper where Android supports it. */
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _liquidGlass = MutableStateFlow(prefs.getBoolean(KEY_LIQUID_GLASS, false))
    /** Whether panels look like glass instead of plain Material surfaces. */
    val liquidGlass: StateFlow<Boolean> = _liquidGlass.asStateFlow()

    private val _startOnBoot = MutableStateFlow(prefs.getBoolean(KEY_START_ON_BOOT, true))
    /** Whether the effects come back after a reboot if they were on. */
    val startOnBoot: StateFlow<Boolean> = _startOnBoot.asStateFlow()

    private val _device = MutableStateFlow(OutputDevices.current(audioManager))
    val device: StateFlow<Profile> = _device.asStateFlow()

    private val _profiles = MutableStateFlow(readProfiles())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /** Key of the profile that receives changes; [BASE_KEY] for the base settings. */
    @Volatile private var currentKey = BASE_KEY
    private val _activeProfile = MutableStateFlow(BASE_KEY)
    val activeProfile: StateFlow<String> = _activeProfile.asStateFlow()

    init {
        // Android has no public volume listener, and observing Settings.System stays silent because
        // volumes are written there delayed and per device. This broadcast is sent immediately.
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    _volumeFraction.value = readVolumeFraction()
                }
            },
            IntentFilter(VOLUME_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        audioManager.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = onRouteChanged()
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) =
                    onRouteChanged()
            },
            null,
        )
        activate(activeKey())
        saveChanges()
    }

    fun update(transform: (AudioSettings) -> AudioSettings) {
        val before = _settings.value
        _settings.update(transform)
        val after = _settings.value
        // The master switch is not a sound change and would make undo appear to do nothing.
        if (before.copy(enabled = after.enabled) != after) recordHistory(before)
    }

    fun setStatus(status: EngineStatus) {
        _status.value = status
    }

    fun setBypass(bypass: Boolean) {
        _bypass.value = bypass
    }

    /** Restores the settings before the last change; a drag counts as one change. */
    fun undo() {
        val previous = synchronized(history) {
            val entry = history.removeLastOrNull()
            _canUndo.value = history.isNotEmpty()
            lastChangeAt = 0L
            entry
        } ?: return
        _settings.update { previous.copy(enabled = it.enabled) }
    }

    private fun recordHistory(before: AudioSettings) = synchronized(history) {
        val now = SystemClock.uptimeMillis()
        if (now - lastChangeAt > HISTORY_GAP_MS) {
            history.addLast(before)
            if (history.size > HISTORY_SIZE) history.removeFirst()
            _canUndo.value = true
        }
        lastChangeAt = now
    }

    private fun clearHistory() = synchronized(history) {
        history.clear()
        _canUndo.value = false
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME, mode.name) }
        _themeMode.value = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_DYNAMIC_COLOR, enabled) }
        _dynamicColor.value = enabled
    }

    fun setLiquidGlass(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_LIQUID_GLASS, enabled) }
        _liquidGlass.value = enabled
    }

    fun setStartOnBoot(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_START_ON_BOOT, enabled) }
        _startOnBoot.value = enabled
    }

    fun setProfilesEnabled(enabled: Boolean) = synchronized(this) {
        // Turning device profiles off keeps the sound of the current device.
        if (!enabled && currentKey == _device.value.key) saveSettings(BASE_KEY, _settings.value)
        prefs.edit { putBoolean(KEY_PROFILES, enabled) }
        _profilesEnabled.value = enabled
        reevaluate()
    }

    fun setAppProfilesEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_APP_PROFILES, enabled) }
        _appProfilesEnabled.value = enabled
        reevaluate()
    }

    /**
     * Called when a player opens an audio session for effects. Not every app announces this, but
     * knowing the playing app for certain takes notification access, and Play Protect blocks
     * apps from outside the Play Store that merely declare it.
     *
     * The app stays the current one until another announces itself, so that pausing does not
     * switch profiles.
     */
    fun onPlaybackAnnounced(packageName: String) {
        _playingApp.value = packageName
        reevaluate()
    }

    /** Creates a profile for [packageName] from the current settings; it becomes active. */
    fun createAppProfile(packageName: String) = synchronized(this) {
        val profile = Profile.forApp(packageName)
        saveProfile(profile, _settings.value)
        reevaluate()
    }

    fun deleteProfile(key: String) = synchronized(this) {
        profilePrefs.edit {
            profilePrefs.all.keys
                .filter { it == labelKey(key) || it.startsWith(settingsPrefix(key)) }
                .forEach { remove(it) }
        }
        _profiles.value = readProfiles()
        // The deleted profile must not be written back when another one takes over.
        if (key == currentKey) activate(activeKey())
    }

    private fun onRouteChanged() {
        val device = OutputDevices.current(audioManager)
        if (device.key == _device.value.key) return
        _device.value = device
        reevaluate()
    }

    private fun activeKey(): String {
        val app = _playingApp.value
        if (_appProfilesEnabled.value && app != null) {
            val key = Profile.forApp(app).key
            if (profilePrefs.contains(labelKey(key))) return key
        }
        return if (_profilesEnabled.value) _device.value.key else BASE_KEY
    }

    /** Switches to the profile that should be active now, saving the one that was. */
    private fun reevaluate() {
        synchronized(this) {
            val next = activeKey()
            if (next == currentKey) return
            saveSettings(currentKey, _settings.value)
            activate(next)
        }
    }

    /** Loads the profile [key], or stores the current settings in it if it is new. */
    private fun activate(key: String) = synchronized(this) {
        currentKey = key
        _activeProfile.value = key
        val stored = profilePrefs.readSettings(settingsPrefix(key))
        if (stored != null) {
            if (stored != _settings.value.copy(enabled = stored.enabled)) clearHistory()
            _settings.update { stored.copy(enabled = it.enabled) }
        } else {
            saveSettings(key, _settings.value)
        }
    }

    /** Stores [settings] under [key], adding the label of a device profile when it is new. */
    private fun saveSettings(key: String, settings: AudioSettings) {
        if (key == _device.value.key && !profilePrefs.contains(labelKey(key))) {
            saveProfile(_device.value, settings)
            return
        }
        profilePrefs.edit { writeSettings(settings, settingsPrefix(key)) }
    }

    private fun saveProfile(profile: Profile, settings: AudioSettings) {
        profilePrefs.edit {
            putString(labelKey(profile.key), profile.name)
            writeSettings(settings, settingsPrefix(profile.key))
        }
        _profiles.value = readProfiles()
    }

    private fun readProfiles(): List<Profile> = profilePrefs.all
        .mapNotNull { (key, value) ->
            if (key.startsWith(LABEL_PREFIX) && value is String) {
                Profile(key.removePrefix(LABEL_PREFIX), value)
            } else {
                null
            }
        }
        .sortedWith(compareBy({ it.kind == Profile.Kind.APP }, { it.key }))

    @OptIn(FlowPreview::class)
    private fun saveChanges() {
        _settings.drop(1)
            .debounce(SAVE_DELAY_MS)
            .onEach { settings ->
                prefs.edit { writeSettings(settings) }
                synchronized(this) {
                    // After a profile switch, settings of the previous profile may still arrive.
                    if (settings == _settings.value) saveSettings(currentKey, settings)
                }
            }
            .launchIn(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }

    private fun readThemeMode() =
        ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: ThemeMode.SYSTEM

    /** All settings and profiles as JSON, for a backup file. */
    fun exportBackup(): String = synchronized(this) {
        // Pending changes are written with a delay; the backup must contain them.
        val settings = _settings.value
        prefs.edit(commit = true) { writeSettings(settings) }
        saveSettings(currentKey, settings)
        JSONObject()
            .put(BACKUP_FORMAT_KEY, BACKUP_FORMAT)
            .put("settings", prefs.toJson())
            .put("profiles", profilePrefs.toJson())
            .toString(2)
    }

    /**
     * Replaces all settings and profiles with a backup from [exportBackup]. The master switch
     * stays as it is. Returns false, changing nothing, if [json] is not a valid backup.
     */
    fun importBackup(json: String): Boolean = synchronized(this) {
        val (settings, profiles) = try {
            val root = JSONObject(json)
            if (root.getInt(BACKUP_FORMAT_KEY) != BACKUP_FORMAT) return false
            root.getJSONObject("settings").toPrefValues() to root.getJSONObject("profiles").toPrefValues()
        } catch (_: JSONException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
        prefs.edit(commit = true) { clear(); putAll(settings) }
        profilePrefs.edit(commit = true) { clear(); putAll(profiles) }

        _profilesEnabled.value = prefs.getBoolean(KEY_PROFILES, false)
        _appProfilesEnabled.value = prefs.getBoolean(KEY_APP_PROFILES, false)
        _themeMode.value = readThemeMode()
        _dynamicColor.value = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)
        _liquidGlass.value = prefs.getBoolean(KEY_LIQUID_GLASS, false)
        _startOnBoot.value = prefs.getBoolean(KEY_START_ON_BOOT, true)
        _profiles.value = readProfiles()
        val restored = prefs.readSettings() ?: AudioSettings()
        _settings.update { restored.copy(enabled = it.enabled) }
        clearHistory()
        activate(activeKey())
        true
    }

    private fun readVolumeFraction(): Float {
        val stream = AudioManager.STREAM_MUSIC
        val min = audioManager.getStreamMinVolume(stream)
        val max = audioManager.getStreamMaxVolume(stream)
        if (max <= min) return 1f
        return (audioManager.getStreamVolume(stream) - min).toFloat() / (max - min)
    }

    private companion object {
        const val SAVE_DELAY_MS = 300L
        const val HISTORY_GAP_MS = 700L
        const val HISTORY_SIZE = 50
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val KEY_PROFILES = "profilesEnabled"
        const val KEY_APP_PROFILES = "appProfilesEnabled"
        const val KEY_THEME = "themeMode"
        const val KEY_DYNAMIC_COLOR = "dynamicColor"
        const val KEY_LIQUID_GLASS = "liquidGlass"
        const val KEY_START_ON_BOOT = "startOnBoot"
        const val LABEL_PREFIX = "label."
        const val BASE_KEY = "base"
        const val BACKUP_FORMAT_KEY = "equalizerBackupFormat"
        const val BACKUP_FORMAT = 1

        fun labelKey(profileKey: String) = LABEL_PREFIX + profileKey
        fun settingsPrefix(profileKey: String) = "s.$profileKey."
    }
}

/** Preferences as JSON; every value is tagged with its type so that floats stay floats. */
private fun SharedPreferences.toJson(): JSONObject {
    val json = JSONObject()
    all.forEach { (key, value) ->
        val type = when (value) {
            is Boolean -> "boolean"
            is Float -> "float"
            is String -> "string"
            is Int -> "int"
            is Long -> "long"
            else -> return@forEach
        }
        json.put(key, JSONObject().put("type", type).put("value", value))
    }
    return json
}

/** @throws JSONException or IllegalArgumentException if the JSON is malformed. */
private fun JSONObject.toPrefValues(): Map<String, Any> = keys().asSequence().associateWith { key ->
    val entry = getJSONObject(key)
    when (val type = entry.getString("type")) {
        "boolean" -> entry.getBoolean("value")
        "float" -> entry.getDouble("value").toFloat()
        "string" -> entry.getString("value")
        "int" -> entry.getInt("value")
        "long" -> entry.getLong("value")
        else -> throw IllegalArgumentException("Unknown type $type")
    }
}

private fun SharedPreferences.Editor.putAll(values: Map<String, Any>) {
    values.forEach { (key, value) ->
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
        }
    }
}

/** Null if nothing was stored under [prefix]. */
private fun SharedPreferences.readSettings(prefix: String = ""): AudioSettings? {
    if (!contains(prefix + "eqEnabled")) return null
    val d = AudioSettings()
    fun bool(key: String, default: Boolean) = getBoolean(prefix + key, default)
    fun float(key: String, default: Float) = getFloat(prefix + key, default)
    fun floats(key: String, size: Int): List<Float>? = getString(prefix + key, null)
        ?.split(',')
        ?.mapNotNull(String::toFloatOrNull)
        ?.takeIf { it.size == size }

    val eqSize = d.eqGainsDb.size
    return AudioSettings(
        enabled = bool("enabled", d.enabled),
        eqEnabled = bool("eqEnabled", d.eqEnabled),
        eqGainsDb = floats("eqGainsDb", eqSize) ?: d.eqGainsDb,
        eqLinked = bool("eqLinked", d.eqLinked),
        eqGainsRightDb = floats("eqGainsRightDb", eqSize) ?: d.eqGainsRightDb,
        autoPreamp = bool("autoPreamp", d.autoPreamp),
        loudnessEnabled = bool("loudnessEnabled", d.loudnessEnabled),
        loudnessAmount = float("loudnessAmount", d.loudnessAmount),
        attenuatorEnabled = bool("attenuatorEnabled", d.attenuatorEnabled),
        attenuationDb = float("attenuationDb", d.attenuationDb),
        limiterEnabled = bool("limiterEnabled", d.limiterEnabled),
        limiterThresholdDb = float("limiterThresholdDb", d.limiterThresholdDb),
        balanceEnabled = bool("balanceEnabled", d.balanceEnabled),
        balance = float("balance", d.balance),
        bassEnabled = bool("bassEnabled", d.bassEnabled),
        bassGainDb = float("bassGainDb", d.bassGainDb),
        bassFrequencyHz = float("bassFrequencyHz", d.bassFrequencyHz),
        trebleEnabled = bool("trebleEnabled", d.trebleEnabled),
        trebleGainDb = float("trebleGainDb", d.trebleGainDb),
        trebleFrequencyHz = float("trebleFrequencyHz", d.trebleFrequencyHz),
        compressorEnabled = bool("compressorEnabled", d.compressorEnabled),
        compressorAmount = float("compressorAmount", d.compressorAmount),
        levelerEnabled = bool("levelerEnabled", d.levelerEnabled),
        levelerAmount = float("levelerAmount", d.levelerAmount),
        dynamicBassEnabled = bool("dynamicBassEnabled", d.dynamicBassEnabled),
        dynamicBassDb = float("dynamicBassDb", d.dynamicBassDb),
        gateEnabled = bool("gateEnabled", d.gateEnabled),
        gateThresholdDb = float("gateThresholdDb", d.gateThresholdDb),
        hallEnabled = bool("hallEnabled", d.hallEnabled),
        hallRoom = getString(prefix + "hallRoom", null)
            ?.let { name -> HallRoom.entries.firstOrNull { it.name == name } }
            ?: d.hallRoom,
        hallSize = float("hallSize", d.hallSize),
        hallMix = float("hallMix", d.hallMix),
        virtualizerEnabled = bool("virtualizerEnabled", d.virtualizerEnabled),
        virtualizerStrength = float("virtualizerStrength", d.virtualizerStrength),
        correctionEnabled = bool("correctionEnabled", d.correctionEnabled),
        correctionName = getString(prefix + "correctionName", null) ?: d.correctionName,
        correctionDb = getString(prefix + "correctionDb", null)
            ?.split(',')?.mapNotNull(String::toFloatOrNull)
            ?: d.correctionDb,
        hearingEnabled = bool("hearingEnabled", d.hearingEnabled),
        hearingAmount = float("hearingAmount", d.hearingAmount),
        hearingLeftDb = getString(prefix + "hearingLeftDb", null)
            ?.split(',')?.mapNotNull(String::toFloatOrNull)
            ?: d.hearingLeftDb,
        hearingRightDb = getString(prefix + "hearingRightDb", null)
            ?.split(',')?.mapNotNull(String::toFloatOrNull)
            ?: d.hearingRightDb,
    )
}

private fun SharedPreferences.Editor.writeSettings(s: AudioSettings, prefix: String = "") {
    fun bool(key: String, value: Boolean) = putBoolean(prefix + key, value)
    fun float(key: String, value: Float) = putFloat(prefix + key, value)
    fun floats(key: String, value: List<Float>) = putString(prefix + key, value.joinToString(","))

    bool("enabled", s.enabled)
    bool("eqEnabled", s.eqEnabled)
    floats("eqGainsDb", s.eqGainsDb)
    bool("eqLinked", s.eqLinked)
    floats("eqGainsRightDb", s.eqGainsRightDb)
    bool("autoPreamp", s.autoPreamp)
    bool("loudnessEnabled", s.loudnessEnabled)
    float("loudnessAmount", s.loudnessAmount)
    bool("attenuatorEnabled", s.attenuatorEnabled)
    float("attenuationDb", s.attenuationDb)
    bool("limiterEnabled", s.limiterEnabled)
    float("limiterThresholdDb", s.limiterThresholdDb)
    bool("balanceEnabled", s.balanceEnabled)
    float("balance", s.balance)
    bool("bassEnabled", s.bassEnabled)
    float("bassGainDb", s.bassGainDb)
    float("bassFrequencyHz", s.bassFrequencyHz)
    bool("trebleEnabled", s.trebleEnabled)
    float("trebleGainDb", s.trebleGainDb)
    float("trebleFrequencyHz", s.trebleFrequencyHz)
    bool("compressorEnabled", s.compressorEnabled)
    float("compressorAmount", s.compressorAmount)
    bool("levelerEnabled", s.levelerEnabled)
    float("levelerAmount", s.levelerAmount)
    bool("dynamicBassEnabled", s.dynamicBassEnabled)
    float("dynamicBassDb", s.dynamicBassDb)
    bool("gateEnabled", s.gateEnabled)
    float("gateThresholdDb", s.gateThresholdDb)
    bool("hallEnabled", s.hallEnabled)
    putString(prefix + "hallRoom", s.hallRoom.name)
    float("hallSize", s.hallSize)
    float("hallMix", s.hallMix)
    bool("virtualizerEnabled", s.virtualizerEnabled)
    float("virtualizerStrength", s.virtualizerStrength)
    bool("correctionEnabled", s.correctionEnabled)
    putString(prefix + "correctionName", s.correctionName)
    floats("correctionDb", s.correctionDb)
    bool("hearingEnabled", s.hearingEnabled)
    float("hearingAmount", s.hearingAmount)
    floats("hearingLeftDb", s.hearingLeftDb)
    floats("hearingRightDb", s.hearingRightDb)
}
