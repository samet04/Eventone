package com.example.equalizer.shortcuts

import android.content.Context
import android.util.Log
import com.example.equalizer.EqualizerApp
import com.example.equalizer.audio.EqualizerService

/** Switches the equalizer from outside the app, as tile and widget do. */
object MasterSwitch {
    /** False if the service had to be started but Android refused it from the background. */
    fun set(context: Context, enabled: Boolean): Boolean {
        val repository = (context.applicationContext as EqualizerApp).repository
        repository.update { it.copy(enabled = enabled) }
        // When switching off, the running service notices the change and stops itself.
        if (!enabled) return true
        return try {
            EqualizerService.start(context)
            true
        } catch (e: IllegalStateException) {
            Log.w("MasterSwitch", "Service could not be started from the background", e)
            repository.update { it.copy(enabled = false) }
            false
        }
    }
}
