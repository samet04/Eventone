package com.example.equalizer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.example.equalizer.audio.EqualizerService
import com.example.equalizer.data.ThemeMode
import com.example.equalizer.ui.DesignTransitionHost
import com.example.equalizer.ui.EqualizerScreen
import com.example.equalizer.ui.ScreenActions
import com.example.equalizer.ui.ScreenState
import com.example.equalizer.ui.UpdateDialog
import com.example.equalizer.ui.theme.EqualizerTheme
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val repository get() = (application as EqualizerApp).repository
    private val updates get() = (application as EqualizerApp).updates
    private var foreground by mutableStateOf(false)

    // The service works without this permission, only its notification stays hidden.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val exportBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME)) { uri ->
            if (uri != null) writeBackup(uri)
        }

    private val importBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readBackup(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (repository.settings.value.enabled) EqualizerService.start(this)

        val actions = ScreenActions(
            onChange = repository::update,
            onMasterChange = ::setMaster,
            onBypassChange = repository::setBypass,
            onUndo = repository::undo,
            onProfilesEnabledChange = repository::setProfilesEnabled,
            onDeleteProfile = repository::deleteProfile,
            onAppProfilesEnabledChange = repository::setAppProfilesEnabled,
            onCreateAppProfile = repository::createAppProfile,
            onExportBackup = { exportBackup.launch("eventone-backup-${LocalDate.now()}.json") },
            // Not every file manager knows the JSON type, so any file may be chosen.
            onImportBackup = { importBackup.launch(arrayOf(BACKUP_MIME, "text/plain", "*/*")) },
            onThemeModeChange = repository::setThemeMode,
            onDynamicColorChange = repository::setDynamicColor,
            onLiquidGlassChange = repository::setLiquidGlass,
            onStartOnBootChange = repository::setStartOnBoot,
            onAutomaticUpdateCheckChange = updates::setAutomatic,
            onCheckForUpdate = updates::checkNow,
            onOpenUrl = ::openUrl,
        )
        setContent {
            val settings by repository.settings.collectAsState()
            val status by repository.status.collectAsState()
            val volume by repository.volumeFraction.collectAsState()
            val bypass by repository.bypass.collectAsState()
            val canUndo by repository.canUndo.collectAsState()
            val profilesEnabled by repository.profilesEnabled.collectAsState()
            val appProfilesEnabled by repository.appProfilesEnabled.collectAsState()
            val playingApp by repository.playingApp.collectAsState()
            val activeProfile by repository.activeProfile.collectAsState()
            val device by repository.device.collectAsState()
            val profiles by repository.profiles.collectAsState()
            val themeMode by repository.themeMode.collectAsState()
            val dynamicColor by repository.dynamicColor.collectAsState()
            val liquidGlass by repository.liquidGlass.collectAsState()
            val startOnBoot by repository.startOnBoot.collectAsState()
            val automaticUpdateCheck by updates.automatic.collectAsState()
            val updateStatus by updates.status.collectAsState()
            val offeredRelease by updates.prompt.collectAsState()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // The bar icons must contrast with the app, which may differ from the system theme.
            DisposableEffect(darkTheme) {
                val style = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            DesignTransitionHost {
                EqualizerTheme(darkTheme = darkTheme, dynamicColor = dynamicColor, liquidGlass = liquidGlass) {
                    EqualizerScreen(
                        state = ScreenState(
                            settings = settings,
                            status = status,
                            volumeFraction = volume,
                            bypass = bypass,
                            canUndo = canUndo,
                            profilesEnabled = profilesEnabled,
                            appProfilesEnabled = appProfilesEnabled,
                            playingApp = playingApp,
                            device = device,
                            profiles = profiles,
                            activeProfile = activeProfile,
                            foreground = foreground,
                            themeMode = themeMode,
                            dynamicColor = dynamicColor,
                            liquidGlass = liquidGlass,
                            startOnBoot = startOnBoot,
                            automaticUpdateCheck = automaticUpdateCheck,
                            updateStatus = updateStatus,
                        ),
                        actions = actions,
                    )
                    offeredRelease?.let { release ->
                        UpdateDialog(
                            release = release,
                            onDownload = {
                                updates.closePrompt()
                                openUrl(release.downloadUrl)
                            },
                            onLater = updates::closePrompt,
                            onSkip = { updates.skip(release) },
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        updates.checkAutomatically()
    }

    override fun onStop() {
        foreground = false
        // The comparison is only meant while listening in the app; never leave the sound bypassed.
        repository.setBypass(false)
        super.onStop()
    }

    private fun setMaster(enabled: Boolean) {
        repository.update { it.copy(enabled = enabled) }
        if (!enabled) {
            repository.setBypass(false)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        EqualizerService.start(this)
    }

    private fun writeBackup(uri: Uri) {
        val json = repository.exportBackup()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) } != null
                } catch (e: IOException) {
                    Log.w(TAG, "Backup failed", e)
                    false
                }
            }
            toast(if (ok) R.string.backup_exported else R.string.backup_export_failed)
        }
    }

    private fun readBackup(uri: Uri) {
        lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        // A backup is a few hundred kilobytes at most; refuse anything far larger.
                        val buffer = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (buffer.size() <= MAX_BACKUP_BYTES) {
                            val read = stream.read(chunk)
                            if (read < 0) break
                            buffer.write(chunk, 0, read)
                        }
                        if (buffer.size() > MAX_BACKUP_BYTES) null else buffer.toString(Charsets.UTF_8.name())
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "Restore failed", e)
                    null
                }
            }
            val ok = json != null && repository.importBackup(json)
            toast(if (ok) R.string.backup_imported else R.string.backup_import_failed)
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: ActivityNotFoundException) {
            toast(R.string.open_failed)
        }
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val TAG = "MainActivity"
        const val BACKUP_MIME = "application/json"
        const val MAX_BACKUP_BYTES = 4 * 1024 * 1024
    }
}
