package com.livemic

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private var isMicOn = false
    private var isDarkMode = false
    private var isTransitioning = false
    private var transitionTargetOn = false
    private lateinit var micToggleButton: Button
    private lateinit var micStateLabel: TextView
    private lateinit var volumeMeterLabel: TextView
    private lateinit var darkModeSwitch: Switch
    private val meterHandler = Handler(Looper.getMainLooper())
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val prefsName = "micphone_prefs"
    private val darkModeKey = "dark_mode"

    private val requestRecordAudioCode = 1001
    private val micStateKey = "mic_state"

    // 1. Tell Kotlin to look for the C++ functions we wrote earlier
    external fun startEngine()
    external fun stopEngine()
    external fun getCurrentLevelDb(): Float

    companion object {
        init {
            // Load the C++ library compiled by CMake
            System.loadLibrary("livemic-lib")
        }
    }

    private val meterRunnable = object : Runnable {
        override fun run() {
            if (isMicOn) {
                updateVolumeMeter(getCurrentLevelDb())
                meterHandler.postDelayed(this, 80)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        isDarkMode = getSharedPreferences(prefsName, MODE_PRIVATE).getBoolean(darkModeKey, false)
        AppCompatDelegate.setDefaultNightMode(
            if (isDarkMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
        super.onCreate(savedInstanceState)
        isMicOn = savedInstanceState?.getBoolean(micStateKey) ?: false

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        micStateLabel = TextView(this)
        micStateLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        micStateLabel.gravity = Gravity.CENTER
        contentLayout.addView(micStateLabel)

        volumeMeterLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, 24, 0, 24)
        }
        contentLayout.addView(volumeMeterLabel)

        micToggleButton = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        updateMicButtonUi()
        contentLayout.addView(micToggleButton)

        darkModeSwitch = Switch(this).apply {
            text = "Dark Mode"
            isChecked = isDarkMode
            setOnCheckedChangeListener { _, checked ->
                if (isDarkMode == checked) return@setOnCheckedChangeListener
                isDarkMode = checked
                getSharedPreferences(prefsName, MODE_PRIVATE)
                    .edit()
                    .putBoolean(darkModeKey, checked)
                    .apply()
                AppCompatDelegate.setDefaultNightMode(
                    if (checked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
                )
                recreate()
            }
        }
        topBar.addView(darkModeSwitch)

        rootLayout.addView(topBar)
        rootLayout.addView(contentLayout)

        updateVolumeMeter(-90f)
        setContentView(rootLayout)

        if (isMicOn) {
            updateMicButtonUi()
            startMetering()
        }

        micToggleButton.setOnClickListener {
            if (isTransitioning) return@setOnClickListener

            if (isMicOn) {
                requestStopMic()
            } else {
                maybeStartMic()
            }
        }
    }

    private fun maybeStartMic() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), requestRecordAudioCode)
            return
        }

        requestStartMic()
    }

    private fun requestStartMic() {
        isTransitioning = true
        transitionTargetOn = true
        updateMicButtonUi()

        engineExecutor.execute {
            startEngine()
            runOnUiThread {
                isMicOn = true
                isTransitioning = false
                updateMicButtonUi()
                startMetering()
            }
        }
    }

    private fun requestStopMic() {
        isTransitioning = true
        transitionTargetOn = false
        updateMicButtonUi()

        engineExecutor.execute {
            stopEngine()
            runOnUiThread {
                isMicOn = false
                isTransitioning = false
                updateMicButtonUi()
                stopMetering()
                updateVolumeMeter(-90f)
            }
        }
    }

    private fun updateMicButtonUi() {
        if (!::micToggleButton.isInitialized) return

        if (isTransitioning) {
            micStateLabel.text = if (transitionTargetOn) "MIC STATE: TURNING ON..." else "MIC STATE: TURNING OFF..."
            micStateLabel.setTextColor(Color.parseColor("#F57C00"))
            micToggleButton.text = if (transitionTargetOn) "Starting..." else "Stopping..."
            micToggleButton.setBackgroundColor(Color.parseColor("#F57C00"))
            micToggleButton.setTextColor(Color.WHITE)
            return
        }

        if (isMicOn) {
            micStateLabel.text = "MIC STATE: ON"
            micStateLabel.setTextColor(Color.parseColor("#B00020"))
            micToggleButton.text = "Mic is ON - Tap to turn OFF"
            micToggleButton.setBackgroundColor(Color.parseColor("#B00020"))
            micToggleButton.setTextColor(Color.WHITE)
        } else {
            micStateLabel.text = "MIC STATE: OFF"
            micStateLabel.setTextColor(Color.parseColor("#1B5E20"))
            micToggleButton.text = "Start micPhone"
            micToggleButton.setBackgroundColor(Color.parseColor("#1B5E20"))
            micToggleButton.setTextColor(Color.WHITE)
        }
    }

    private fun startMetering() {
        meterHandler.removeCallbacks(meterRunnable)
        meterHandler.post(meterRunnable)
    }

    private fun stopMetering() {
        meterHandler.removeCallbacks(meterRunnable)
    }

    private fun updateVolumeMeter(db: Float) {
        val clamped = db.coerceIn(-90f, 0f)
        val normalized = (clamped + 90f) / 90f
        val barCount = (normalized * 8f).toInt().coerceIn(0, 8)
        val bars = "#".repeat(barCount).padEnd(8, '-')
        volumeMeterLabel.text = "Voice Level: ${String.format("%.1f", clamped)} dB\n[$bars]"
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestRecordAudioCode && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            requestStartMic()
        }
    }

    override fun onDestroy() {
        stopMetering()
        if (isMicOn && !isChangingConfigurations) {
            engineExecutor.execute {
                stopEngine()
            }
            isMicOn = false
        }
        engineExecutor.shutdown()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(micStateKey, isMicOn)
        super.onSaveInstanceState(outState)
    }
}