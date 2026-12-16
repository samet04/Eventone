package com.example.equalizer.audio

import android.service.notification.NotificationListenerService
import com.example.equalizer.EqualizerApp

/**
 * Exists only because Android ties access to other apps' media sessions to notification access.
 * It does not read, store or change any notification.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        (application as EqualizerApp).repository.refreshMediaAccess()
    }

    override fun onListenerDisconnected() {
        (application as EqualizerApp).repository.refreshMediaAccess()
    }
}
