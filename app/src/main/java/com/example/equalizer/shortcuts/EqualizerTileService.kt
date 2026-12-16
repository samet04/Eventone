package com.example.equalizer.shortcuts

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.equalizer.EqualizerApp
import com.example.equalizer.MainActivity
import com.example.equalizer.R

/** Quick Settings tile that switches the equalizer on and off. */
class EqualizerTileService : TileService() {
    private val repository get() = (application as EqualizerApp).repository

    override fun onStartListening() = updateTile()

    override fun onClick() {
        val started = MasterSwitch.set(this, !repository.settings.value.enabled)
        // Some Android versions do not let a tile start a foreground service, the app can.
        if (!started) openApp()
        updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val on = repository.settings.value.enabled
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(if (on) R.string.master_on else R.string.master_off)
        }
        tile.updateTile()
    }
}
