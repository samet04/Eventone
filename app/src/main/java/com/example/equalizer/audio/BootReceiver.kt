package com.example.equalizer.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.equalizer.EqualizerApp

/** Restores the effects after a reboot if the user left them switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val repository = (context.applicationContext as EqualizerApp).repository
        if (repository.startOnBoot.value && repository.settings.value.enabled) EqualizerService.start(context)
    }
}
