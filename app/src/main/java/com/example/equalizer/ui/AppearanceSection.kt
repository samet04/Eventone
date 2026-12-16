package com.example.equalizer.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.equalizer.R
import com.example.equalizer.data.ThemeMode
import com.example.equalizer.ui.theme.supportsDynamicColor

/**
 * Languages with a translation, each named in its own language. The empty tag follows the
 * system. Must match the values-* folders; the system settings list comes from the same folders.
 */
private val LANGUAGES = listOf(
    "en" to "English",
    "de" to "Deutsch",
    "es" to "Español",
    "fr" to "Français",
    "it" to "Italiano",
    "nl" to "Nederlands",
    "pl" to "Polski",
    "pt" to "Português",
    "tr" to "Türkçe",
)

@Composable
internal fun AppearanceSection(state: ScreenState, actions: ScreenActions) {
    PlainSection(title = stringResource(R.string.appearance_title)) {
        ChoiceRow(
            options = ThemeMode.entries,
            selected = state.themeMode,
            label = { mode ->
                stringResource(
                    when (mode) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                    },
                )
            },
            onSelect = actions.onThemeModeChange,
        )
        if (supportsDynamicColor) {
            SwitchRow(
                title = stringResource(R.string.dynamic_color_title),
                description = stringResource(R.string.dynamic_color_description),
                checked = state.dynamicColor,
                onCheckedChange = actions.onDynamicColorChange,
            )
        }
    }
}

@Composable
internal fun LanguageSection() {
    PlainSection(title = stringResource(R.string.language_title)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LanguagePicker()
        } else {
            Text(
                text = stringResource(R.string.language_unsupported),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Per-app language of Android 13; the activity is recreated in the new language. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LanguagePicker() {
    val localeManager = LocalContext.current.getSystemService(LocaleManager::class.java)
    var expanded by remember { mutableStateOf(false) }
    val current = localeManager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.language
    val systemLabel = stringResource(R.string.language_system)
    val currentLabel = LANGUAGES.firstOrNull { it.first == current }?.second ?: systemLabel

    fun choose(tag: String) {
        expanded = false
        localeManager.applicationLocales = LocaleList.forLanguageTags(tag)
    }

    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(currentLabel) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(systemLabel) }, onClick = { choose("") })
            LANGUAGES.forEach { (tag, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { choose(tag) })
            }
        }
    }
}
