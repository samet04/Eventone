package com.example.equalizer

import android.app.Application
import com.example.equalizer.data.SettingsRepository
import com.example.equalizer.data.UpdateChecker
import com.example.equalizer.shortcuts.EqualizerWidget
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

class EqualizerApp : Application() {
    val repository: SettingsRepository by lazy { SettingsRepository(this) }
    val updates: UpdateChecker by lazy { UpdateChecker(this, MainScope()) }

    override fun onCreate() {
        super.onCreate()
        // Keeps the widget in step, whichever part of the app switched the equalizer.
        repository.settings
            .map { it.enabled }
            .distinctUntilChanged()
            .drop(1)
            .onEach { EqualizerWidget.updateAll(this) }
            .launchIn(MainScope())
    }
}
