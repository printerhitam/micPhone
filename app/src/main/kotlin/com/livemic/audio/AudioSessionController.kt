package com.livemic.audio

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

class AudioSessionController(
    private val audioManager: AudioManager,
    private val routeHelper: AudioRouteHelper
) {

    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var hasAudioFocus = false
    private var configured = false
    private var previousAudioMode = AudioManager.MODE_NORMAL
    private var previousSpeakerphoneState = false

    fun configure(onAudioFocusLoss: () -> Unit) {
        if (configured) return

        previousAudioMode = audioManager.mode
        previousSpeakerphoneState = audioManager.isSpeakerphoneOn

        audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
            if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                onAudioFocusLoss()
            }
        }

        hasAudioFocus = requestAudioFocus()
        audioManager.mode = AudioManager.MODE_NORMAL

        val shouldUseSpeaker = !routeHelper.isBluetoothOutputConnected() && !routeHelper.isWiredOutputConnected()
        @Suppress("DEPRECATION")
        run {
            audioManager.isSpeakerphoneOn = shouldUseSpeaker
        }

        configured = true
    }

    fun restore() {
        if (!configured) return

        @Suppress("DEPRECATION")
        run {
            audioManager.isSpeakerphoneOn = previousSpeakerphoneState
        }
        audioManager.mode = previousAudioMode
        abandonAudioFocus()
        audioFocusListener = null
        configured = false
    }

    private fun requestAudioFocus(): Boolean {
        val listener = audioFocusListener ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(listener)
                .build()
            audioFocusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                listener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = audioFocusRequest
            if (request != null) {
                audioManager.abandonAudioFocusRequest(request)
            }
            audioFocusRequest = null
        } else {
            val listener = audioFocusListener
            if (listener != null) {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(listener)
            }
        }
        hasAudioFocus = false
    }
}
