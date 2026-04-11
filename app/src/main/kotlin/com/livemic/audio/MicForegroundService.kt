package com.livemic.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.livemic.MainActivity
import com.livemic.R

class MicForegroundService : Service() {

    private lateinit var routeHelper: AudioRouteHelper
    private lateinit var audioSessionController: AudioSessionController
    private lateinit var settingsStore: AppSettingsStore
    private var isMicRunning = false

    override fun onCreate() {
        super.onCreate()
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        routeHelper = AudioRouteHelper(audioManager)
        audioSessionController = AudioSessionController(audioManager, routeHelper)
        settingsStore = AppSettingsStore(this)
        isMicRunning = settingsStore.isMicRunning()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startMic()
            ACTION_STOP -> stopMic()
            ACTION_TOGGLE -> if (isMicRunning) stopMic() else startMic()
            ACTION_CYCLE_MODE -> {
                cyclePlaybackMode()
                if (isMicRunning) {
                    applyCurrentTuningFromPrefs()
                }
                updateNotification()
                broadcastState()
            }
            ACTION_REFRESH -> if (isMicRunning) {
                updateNotification()
                broadcastState()
            }
            else -> if (!isMicRunning) {
                startMic()
            } else {
                updateNotification()
                broadcastState()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (isMicRunning) {
            stopMic()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startMic() {
        if (isMicRunning) {
            updateNotification()
            broadcastState()
            return
        }

        applyCurrentTuningFromPrefs()
        audioSessionController.configure(onAudioFocusLoss = {})
        NativeAudioBridge.startEngine()

        isMicRunning = true
        settingsStore.setMicRunning(true)

        startForeground(NOTIFICATION_ID, buildNotification())
        broadcastState()
    }

    private fun stopMic() {
        if (!isMicRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        NativeAudioBridge.stopEngine()
        audioSessionController.restore()
        isMicRunning = false
        settingsStore.setMicRunning(false)
        broadcastState()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun applyCurrentTuningFromPrefs() {
        val tuning = settingsStore.getProtectionTuning()
        val gate = tuning.gate / 100f
        val guard = tuning.guard / 100f
        val recovery = tuning.recovery / 100f
        val hissReduction = tuning.hiss / 100f
        val bass = eqGainFromProgress(tuning.eqLow)
        val presence = eqGainFromProgress(tuning.eqMid)
        val treble = eqGainFromProgress(tuning.eqHigh)
        val outputVolume = settingsStore.getOutputVolume()
        val outputGain = volumeGainFromProgress(outputVolume)

        NativeAudioBridge.setProtectionTuning(gate, guard, recovery)
        NativeAudioBridge.setHissReduction(hissReduction)
        NativeAudioBridge.setEqualizerBands(bass, presence, treble)
        NativeAudioBridge.setOutputGain(outputGain)
    }

    private fun cyclePlaybackMode() {
        val current = settingsStore.getSelectedMode()
        val next = when (current) {
            AppMode.BALANCED -> AppMode.LIVE_SINGING
            AppMode.LIVE_SINGING -> AppMode.LIVE_SINGING_OPEN
            AppMode.LIVE_SINGING_OPEN -> AppMode.STRONG_PROTECTION
            AppMode.STRONG_PROTECTION -> AppMode.BALANCED
            AppMode.CUSTOM -> AppMode.BALANCED
        }
        settingsStore.applyModePreset(next)
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(if (isMicRunning) R.drawable.ic_mic_on else R.drawable.ic_mic_off)
        .setContentTitle(if (isMicRunning) "micPhone is live" else "micPhone is off")
        .setContentText("Output: ${routeHelper.getOutputRouteLabel()}  |  Mode: ${currentModeLabel()}")
        .setOngoing(isMicRunning)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(openAppPendingIntent())
        .addAction(
            R.drawable.ic_mic_settings,
            "Mode",
            servicePendingIntent(ACTION_CYCLE_MODE, REQUEST_CYCLE_MODE)
        )
        .addAction(
            if (isMicRunning) R.drawable.ic_mic_off else R.drawable.ic_mic_on,
            if (isMicRunning) "Stop" else "Start",
            servicePendingIntent(ACTION_TOGGLE, REQUEST_TOGGLE)
        )
        .build()

    private fun openAppPendingIntent(): PendingIntent {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MicForegroundService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun currentModeLabel(): String {
        return settingsStore.getSelectedMode().label
    }

    private fun broadcastState() {
        val update = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_MIC_RUNNING, isMicRunning)
            putExtra(EXTRA_ROUTE_LABEL, routeHelper.getOutputRouteLabel())
            putExtra(EXTRA_MODE_LABEL, currentModeLabel())
        }
        sendBroadcast(update)
    }

    private fun eqGainFromProgress(progress: Int): Float {
        return 1.0f + ((progress - 50) / 50.0f) * 0.6f
    }

    private fun volumeGainFromProgress(progress: Int): Float {
        return (progress.coerceIn(0, 150) / 100.0f).coerceIn(0.0f, 1.5f)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Mic Controls",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent controls for microphone passthrough"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "com.livemic.action.START"
        const val ACTION_STOP = "com.livemic.action.STOP"
        const val ACTION_TOGGLE = "com.livemic.action.TOGGLE"
        const val ACTION_CYCLE_MODE = "com.livemic.action.CYCLE_MODE"
        const val ACTION_REFRESH = "com.livemic.action.REFRESH"
        const val ACTION_STATE_CHANGED = "com.livemic.action.STATE_CHANGED"

        const val EXTRA_MIC_RUNNING = "extra_mic_running"
        const val EXTRA_ROUTE_LABEL = "extra_route_label"
        const val EXTRA_MODE_LABEL = "extra_mode_label"

        private const val CHANNEL_ID = "micphone_controls_stable"
        private const val NOTIFICATION_ID = 1201
        private const val REQUEST_TOGGLE = 1202
        private const val REQUEST_CYCLE_MODE = 1203
        private const val REQUEST_OPEN_APP = 1204

        fun requestStart(context: Context) {
            val intent = Intent(context, MicForegroundService::class.java).setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun requestStop(context: Context) {
            val intent = Intent(context, MicForegroundService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun requestRefresh(context: Context) {
            val intent = Intent(context, MicForegroundService::class.java).setAction(ACTION_REFRESH)
            context.startService(intent)
        }
    }
}
