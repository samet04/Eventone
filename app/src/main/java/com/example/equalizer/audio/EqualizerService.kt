package com.example.equalizer.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.equalizer.EqualizerApp
import com.example.equalizer.MainActivity
import com.example.equalizer.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keeps the audio effects alive while the app is in the background. */
class EqualizerService : Service() {
    private val repository get() = (application as EqualizerApp).repository

    // One thread for all engine calls, away from the UI, as they block on the audio server.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private lateinit var engine: AudioEngine
    private var foregroundStarted = false

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioManager.ERROR)
            if (session == AudioManager.ERROR) return
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
                        ?.takeIf { it.isNotBlank() }
                        ?.let(repository::onPlaybackAnnounced)
                    scope.launch { engine.openSession(session) }
                }

                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION ->
                    scope.launch { engine.closeSession(session) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = AudioEngine(repository::setStatus)

        // Registered at runtime: these are implicit broadcasts, which never reach manifest
        // receivers. It must be exported, since the senders are other apps.
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(this, sessionReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        scope.launch {
            engine.start()
            combine(repository.settings, repository.volumeFraction, repository.bypass) {
                settings, volume, bypass ->
                (if (bypass) settings.bypassed() else settings) to volume
            }
                .conflate()
                .collect { (settings, volume) ->
                    engine.apply(settings, volume)
                    delay(UPDATE_INTERVAL_MS)
                }
        }
        scope.launch {
            repository.settings.first { !it.enabled }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TURN_OFF) {
            repository.update { it.copy(enabled = false) }
        }
        if (!foregroundStarted) {
            try {
                goForeground()
                foregroundStarted = true
            } catch (e: IllegalStateException) {
                // A restart by the system may not be allowed to enter the foreground.
                Log.w(TAG, "Could not enter the foreground", e)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(sessionReceiver)
        scope.launch {
            engine.release()
            scope.cancel()
        }
        super.onDestroy()
    }

    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val turnOff = PendingIntent.getService(
            this,
            0,
            Intent(this, EqualizerService::class.java).setAction(ACTION_TURN_OFF),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.notification_turn_off), turnOff)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val TAG = "EqualizerService"
        private const val CHANNEL_ID = "equalizer"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_TURN_OFF = "com.ossbsa.eventone.action.TURN_OFF"
        private const val UPDATE_INTERVAL_MS = 30L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, EqualizerService::class.java),
            )
        }
    }
}
