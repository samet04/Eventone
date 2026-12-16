package com.example.equalizer.data

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.equalizer.audio.MediaListenerService

/**
 * Reports which app plays media, from the media sessions that apps publish for their playback
 * controls. Android only reveals these to apps with notification access, which the user grants
 * once in the system settings. Notifications themselves are never read.
 *
 * The last playing app is kept while playback pauses, so that pausing does not switch profiles.
 */
internal class MediaWatcher(
    private val context: Context,
    private val onPlayingApp: (String?) -> Unit,
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = HashMap<MediaController, MediaController.Callback>()
    private var controllers = emptyList<MediaController>()
    private var lastPlaying: String? = null
    private var running = false

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        track(list.orEmpty())
    }

    fun hasAccess(): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** Must be called on the main thread, like every method of this class. */
    fun start() {
        if (running) return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            running = true
            track(manager.getActiveSessions(component))
        } catch (e: SecurityException) {
            Log.w(TAG, "No notification access", e)
            stop()
        }
    }

    fun stop() {
        if (running) manager.removeOnActiveSessionsChangedListener(sessionsListener)
        running = false
        track(emptyList())
        lastPlaying = null
        onPlayingApp(null)
    }

    private fun track(list: List<MediaController>) {
        callbacks.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        callbacks.clear()
        controllers = list
        list.forEach { controller ->
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
            }
            controller.registerCallback(callback, handler)
            callbacks[controller] = callback
        }
        evaluate()
    }

    private fun evaluate() {
        // Android lists the sessions by priority, the most relevant first.
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing != null) lastPlaying = playing.packageName
        if (running) onPlayingApp(lastPlaying)
    }

    private companion object {
        const val TAG = "MediaWatcher"
    }
}
