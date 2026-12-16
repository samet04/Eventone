package com.example.equalizer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.equalizer.R
import com.example.equalizer.data.Profile

@Composable
internal fun DeviceProfilesSection(state: ScreenState, actions: ScreenActions) {
    Section(
        title = stringResource(R.string.profiles_title),
        description = stringResource(R.string.profiles_description),
        checked = state.profilesEnabled,
        onCheckedChange = actions.onProfilesEnabledChange,
        dimWhenOff = false,
    ) {
        Text(
            text = stringResource(R.string.profiles_current, profileLabel(state.device)),
            style = MaterialTheme.typography.bodyMedium,
        )
        ProfileList(
            profiles = state.profiles.filter { it.kind != Profile.Kind.APP },
            state = state,
            actions = actions,
            // Deleting the profile in use would only recreate it.
            canDelete = { it.key != state.activeProfile },
        )
    }
}

@Composable
internal fun AppProfilesSection(state: ScreenState, actions: ScreenActions) {
    val context = LocalContext.current
    val appProfiles = state.profiles.filter { it.kind == Profile.Kind.APP }
    Section(
        title = stringResource(R.string.app_profiles_title),
        description = stringResource(R.string.app_profiles_description),
        checked = state.appProfilesEnabled,
        onCheckedChange = actions.onAppProfilesEnabledChange,
        dimWhenOff = false,
    ) {
        if (!state.mediaAccess) {
            Text(
                text = stringResource(R.string.app_profiles_access_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { openNotificationAccessSettings(context) },
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(stringResource(R.string.app_profiles_grant))
            }
        } else if (state.appProfilesEnabled) {
            val playing = state.playingApp
            Text(
                text = if (playing == null) {
                    stringResource(R.string.app_profiles_nothing_playing)
                } else {
                    stringResource(R.string.app_profiles_playing, appLabel(playing))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (playing != null && appProfiles.none { it.name == playing }) {
                OutlinedButton(
                    onClick = { actions.onCreateAppProfile(playing) },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(stringResource(R.string.app_profiles_create, appLabel(playing)))
                }
            }
        }
        ProfileList(profiles = appProfiles, state = state, actions = actions, canDelete = { true })
    }
}

@Composable
private fun ProfileList(
    profiles: List<Profile>,
    state: ScreenState,
    actions: ScreenActions,
    canDelete: (Profile) -> Boolean,
) {
    if (profiles.isEmpty()) return
    Spacer(Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.profiles_saved),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    profiles.forEach { profile ->
        val active = profile.key == state.activeProfile
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (active) {
                    stringResource(R.string.profiles_active, profileLabel(profile))
                } else {
                    profileLabel(profile)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { actions.onDeleteProfile(profile.key) }, enabled = canDelete(profile)) {
                Text(stringResource(R.string.delete))
            }
        }
    }
}

@Composable
internal fun BackupSection(actions: ScreenActions) {
    PlainSection(title = stringResource(R.string.backup_title)) {
        Text(
            text = stringResource(R.string.backup_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            OutlinedButton(onClick = actions.onExportBackup) { Text(stringResource(R.string.backup_export)) }
            OutlinedButton(onClick = actions.onImportBackup) { Text(stringResource(R.string.backup_import)) }
        }
    }
}

/** Product name of Bluetooth and USB devices, the app name of apps, otherwise a description. */
@Composable
internal fun profileLabel(profile: Profile): String = when (profile.kind) {
    Profile.Kind.BLUETOOTH -> profile.name.ifEmpty { stringResource(R.string.device_bluetooth) }
    Profile.Kind.USB -> profile.name.ifEmpty { stringResource(R.string.device_usb) }
    Profile.Kind.WIRED -> stringResource(R.string.device_wired)
    Profile.Kind.SPEAKER -> stringResource(R.string.device_speaker)
    Profile.Kind.APP -> appLabel(profile.name)
}

/** The name an app shows in the launcher, or its package name if it was uninstalled. */
@Composable
private fun appLabel(packageName: String): String {
    val packageManager = LocalContext.current.packageManager
    return remember(packageName) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }
}

private fun openNotificationAccessSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
