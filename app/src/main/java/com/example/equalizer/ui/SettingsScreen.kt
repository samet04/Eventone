package com.example.equalizer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.equalizer.BuildConfig
import com.example.equalizer.R
import com.example.equalizer.data.Release
import com.example.equalizer.data.UpdateChecker
import com.example.equalizer.data.UpdateStatus

/** Settings of the app itself; everything that changes the sound is on the main screen. */
@Composable
internal fun SettingsScreen(state: ScreenState, actions: ScreenActions, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = stringResource(R.string.back),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LanguageSection()
                AppearanceSection(state, actions)
                PlainSection(title = stringResource(R.string.general_title)) {
                    SwitchRow(
                        title = stringResource(R.string.start_on_boot_title),
                        description = stringResource(R.string.start_on_boot_description),
                        checked = state.startOnBoot,
                        onCheckedChange = actions.onStartOnBootChange,
                    )
                }
                if (UpdateChecker.isConfigured) UpdateSection(state, actions)
                BackupSection(actions)
                AboutSection(actions)
            }
        }
    }
}

@Composable
private fun UpdateSection(state: ScreenState, actions: ScreenActions) {
    PlainSection(title = stringResource(R.string.updates_title)) {
        SwitchRow(
            title = stringResource(R.string.updates_auto_title),
            description = stringResource(R.string.updates_auto_description),
            checked = state.automaticUpdateCheck,
            onCheckedChange = actions.onAutomaticUpdateCheckChange,
        )
        val message = when (val status = state.updateStatus) {
            UpdateStatus.Idle -> null
            UpdateStatus.Checking -> stringResource(R.string.updates_checking)
            UpdateStatus.UpToDate -> stringResource(R.string.updates_current)
            UpdateStatus.NoRelease -> stringResource(R.string.updates_none)
            UpdateStatus.Failed -> stringResource(R.string.updates_failed)
            is UpdateStatus.Available -> stringResource(R.string.updates_available, status.release.version)
        }
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = when (state.updateStatus) {
                    UpdateStatus.Failed -> MaterialTheme.colorScheme.error
                    is UpdateStatus.Available -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        OutlinedButton(
            onClick = actions.onCheckForUpdate,
            enabled = state.updateStatus != UpdateStatus.Checking,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text(stringResource(R.string.updates_check))
        }
    }
}

@Composable
private fun AboutSection(actions: ScreenActions) {
    PlainSection(title = stringResource(R.string.about_title)) {
        Text(
            text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "© 2026 Samet Azak\n" + stringResource(R.string.about_license) + "\n" +
                stringResource(R.string.autoeq_credit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (UpdateChecker.isConfigured) {
            OutlinedButton(
                onClick = { actions.onOpenUrl(UpdateChecker.REPOSITORY_URL) },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(stringResource(R.string.about_github))
            }
        }
    }
}

/** Offers a newer version. Closing the dialog in any way but "skip" asks again another day. */
@Composable
internal fun UpdateDialog(
    release: Release,
    onDownload: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.update_dialog_text, release.version, BuildConfig.VERSION_NAME))
                if (release.notes.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.update_notes),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                    Text(plainText(release.notes), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDownload) { Text(stringResource(R.string.update_download)) }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text(stringResource(R.string.update_skip)) }
            TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
        },
    )
}

/** Release notes are Markdown; removes the most common marks, which would only be noise here. */
private fun plainText(markdown: String) = markdown.lines().joinToString("\n") { line ->
    line.trimEnd()
        .replace(Regex("""^#+\s*"""), "")
        .replace(Regex("""^(\s*)[*-]\s+"""), "$1• ")
        .replace("**", "")
        .replace("`", "")
}
