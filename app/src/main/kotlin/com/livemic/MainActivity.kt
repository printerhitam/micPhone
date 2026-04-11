package com.livemic

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.Gravity
import android.widget.AdapterView
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.livemic.audio.AppMode
import com.livemic.audio.AppSettingsStore
import com.livemic.audio.MicForegroundService
import com.livemic.audio.NativeAudioBridge
import com.livemic.audio.AudioRouteHelper
import com.livemic.audio.ProtectionTuning
import com.livemic.ui.IconStyler
import com.livemic.ui.ModeSpinnerAdapter
import com.livemic.ui.UiPalette

class MainActivity : AppCompatActivity() {

    private val sliderLabelVoicePickup = "Voice Pickup Sensitivity"
    private val sliderLabelNoiseShield = "Noise Protection Strength"
    private val sliderLabelRecovery = "Voice Return Speed"
    private val sliderLabelHissReduction = "Hiss Reduction"
    private val sliderLabelBass = "Bass"
    private val sliderLabelPresence = "Presence"
    private val sliderLabelTreble = "Treble"
    private val sliderLabelOutputVolume = "Mic Volume"

    private var palette = UiPalette.forTheme(false)

    private var isMicOn = false
    private var isDarkMode = false
    private var isTransitioning = false
    private var transitionTargetOn = false

    private lateinit var micToggleButton: Button
    private lateinit var micStateLabel: TextView
    private lateinit var volumeMeterLabel: TextView
    private lateinit var routeStatusLabel: TextView
    private lateinit var protectionStatusLabel: TextView
    private lateinit var selectedModeLabel: TextView
    private lateinit var micVolumeContainer: LinearLayout
    private lateinit var micVolumePlaceholder: View
    private lateinit var micVolumeValueLabel: TextView
    private lateinit var micVolumeSeekBar: SeekBar

    private lateinit var advancedToggleButton: Button
    private lateinit var advancedPanelLayout: LinearLayout
    private lateinit var modeSpinner: Spinner
    private lateinit var darkModeToggleButton: ImageButton

    private lateinit var gateSensitivitySeekBar: SeekBar
    private lateinit var guardStrengthSeekBar: SeekBar
    private lateinit var recoverySeekBar: SeekBar
    private lateinit var hissReductionSeekBar: SeekBar
    private lateinit var bassSeekBar: SeekBar
    private lateinit var presenceSeekBar: SeekBar
    private lateinit var trebleSeekBar: SeekBar

    private lateinit var gateSensitivityValueLabel: TextView
    private lateinit var guardStrengthValueLabel: TextView
    private lateinit var recoveryValueLabel: TextView
    private lateinit var hissReductionValueLabel: TextView
    private lateinit var bassValueLabel: TextView
    private lateinit var presenceValueLabel: TextView
    private lateinit var trebleValueLabel: TextView

    private val meterHandler = Handler(Looper.getMainLooper())
    private lateinit var settingsStore: AppSettingsStore

    private val requestRecordAudioCode = 1001
    private val requestNotificationCode = 1002
    private lateinit var routeHelper: AudioRouteHelper

    private var lastRoutePollMs = 0L
    private var lastProtectionPollMs = 0L
    private var cachedRouteLabel = "Unknown"
    private var cachedProtectionText = "Noise Protection: Ready"
    private var suppressModeSelectionEvents = false

    private val selectableModes = listOf(
        AppMode.BALANCED,
        AppMode.LIVE_SINGING,
        AppMode.LIVE_SINGING_OPEN,
        AppMode.STRONG_PROTECTION,
        AppMode.CUSTOM
    )

    private val serviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != MicForegroundService.ACTION_STATE_CHANGED) return
            val running = intent.getBooleanExtra(MicForegroundService.EXTRA_MIC_RUNNING, false)
            applyMicRunningState(running)
            refreshRouteAndProtectionStatus(force = true)
        }
    }

    private val meterRunnable = object : Runnable {
        override fun run() {
            if (isMicOn) {
                updateVolumeMeter(NativeAudioBridge.getCurrentLevelDb())
                meterHandler.postDelayed(this, 80)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        settingsStore = AppSettingsStore(this)
        isDarkMode = settingsStore.isDarkMode()
        AppCompatDelegate.setDefaultNightMode(
            if (isDarkMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
        super.onCreate(savedInstanceState)

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        routeHelper = AudioRouteHelper(audioManager)

        palette = UiPalette.forTheme(isDarkMode)
        isMicOn = settingsStore.isMicRunning()

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(16))
            setBackgroundColor(palette.surfaceColor)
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
            ).apply {
                bottomMargin = dp(10)
            }
        }

        darkModeToggleButton = ImageButton(this).apply {
            setImageResource(if (isDarkMode) R.drawable.ic_light_mode else R.drawable.ic_dark_mode)
            contentDescription = "Toggle dark mode"
            background = createRoundedBackground(palette.buttonNeutralColor, palette.buttonNeutralStrokeColor)
            setColorFilter(palette.textPrimaryColor)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener {
                isDarkMode = !isDarkMode
                settingsStore.setDarkMode(isDarkMode)
                AppCompatDelegate.setDefaultNightMode(
                    if (isDarkMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
                )
                recreate()
            }
        }
        topBar.addView(darkModeToggleButton)

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(0, dp(2), 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        contentLayout.addView(buildHeroCard())
        contentLayout.addView(buildStatusCard())
        contentLayout.addView(buildModeCard())

        rootLayout.addView(topBar)
        rootLayout.addView(contentLayout)

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
            addView(rootLayout)
        }

        setContentView(scrollView)

        updateVolumeMeter(-90f)
        applySavedTuning()
        bindModeSelector()
        bindAdvancedToggle()
        bindTuningControls()
        refreshRouteAndProtectionStatus(force = true)

        if (isMicOn) {
            updateMicButtonUi()
            startMetering()
        }

        micToggleButton.setOnClickListener {
            if (isTransitioning) return@setOnClickListener
            if (isMicOn) requestStopMic() else maybeStartMic()
        }
    }

    private fun buildHeroCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            background = createCardBackground()
        }

        val titleLabel = TextView(this).apply {
            text = "micPhone"
            gravity = Gravity.CENTER
            setTextColor(palette.textPrimaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setPadding(0, 0, 0, dp(4))
        }
        card.addView(titleLabel)

        val subtitleLabel = TextView(this).apply {
            text = "Use your phone as a live microphone"
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(14))
        }
        card.addView(subtitleLabel)

        micStateLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setTextColor(palette.textPrimaryColor)
        }
        card.addView(micStateLabel)

        micToggleButton = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isAllCaps = false
        }
        updateMicButtonUi()
        card.addView(micToggleButton)

        micVolumeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (isMicOn) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(8)
            }
        }

        micVolumeValueLabel = TextView(this).apply {
            text = "$sliderLabelOutputVolume: 100%"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.textPrimaryColor)
            setPadding(0, 0, 0, dp(2))
        }
        micVolumeContainer.addView(micVolumeValueLabel)

        micVolumeSeekBar = SeekBar(this).apply {
            max = 150
            progress = 100
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        micVolumeContainer.addView(micVolumeSeekBar)
        card.addView(micVolumeContainer)

        micVolumePlaceholder = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(60)
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(8)
            }
            visibility = if (isMicOn) View.GONE else View.VISIBLE
        }
        card.addView(micVolumePlaceholder)

        return card
    }

    private fun buildStatusCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            minimumHeight = dp(150)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            background = createCardBackground()
        }

        val statusHeader = TextView(this).apply {
            text = "Live Status"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(palette.textSecondaryColor)
            setPadding(0, 0, 0, dp(4))
        }
        card.addView(statusHeader)

        volumeMeterLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(palette.textPrimaryColor)
            setPadding(0, 0, 0, dp(2))
        }
        card.addView(volumeMeterLabel)

        routeStatusLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(palette.textPrimaryColor)
            setPadding(0, 0, 0, dp(2))
        }
        card.addView(routeStatusLabel)

        selectedModeLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.textSecondaryColor)
            setPadding(0, 0, 0, dp(1))
        }
        card.addView(selectedModeLabel)

        protectionStatusLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(palette.textSecondaryColor)
            setPadding(0, dp(4), 0, 0)
            text = "Protection: Standby"
        }
        card.addView(protectionStatusLabel)

        return card
    }

    private fun buildModeCard(): LinearLayout {
        val modeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            background = createCardBackground()
        }

        val tuningHeaderLabel = TextView(this).apply {
            text = "Listening Mode"
            gravity = Gravity.CENTER
            setTextColor(palette.textPrimaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(0, dp(2), 0, dp(6))
        }
        modeCard.addView(tuningHeaderLabel)

        val tuningHintLabel = TextView(this).apply {
            text = "Playback Mode"
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(8))
        }
        modeCard.addView(tuningHintLabel)

        modeSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
            background = createRoundedBackground(palette.buttonNeutralColor, palette.buttonNeutralStrokeColor)
            setPadding(dp(10), dp(8), dp(10), dp(8))

            val labels = selectableModes.map { it.label }
            val spinnerAdapter = ModeSpinnerAdapter(this@MainActivity, labels, palette)
            adapter = spinnerAdapter
        }
        modeCard.addView(modeSpinner)

        advancedToggleButton = Button(this).apply {
            text = "Mic Settings"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(4)
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = createRoundedBackground(palette.buttonNeutralColor, palette.buttonNeutralStrokeColor)
            setTextColor(palette.textPrimaryColor)
            isAllCaps = false
        }
        IconStyler.setTintedStartIcon(advancedToggleButton, R.drawable.ic_mic_settings, palette.textPrimaryColor, dp(10))
        modeCard.addView(advancedToggleButton)

        advancedPanelLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = LinearLayout.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        modeCard.addView(advancedPanelLayout)

        gateSensitivityValueLabel = createTuningValueLabel(sliderLabelVoicePickup)
        advancedPanelLayout.addView(gateSensitivityValueLabel)
        gateSensitivitySeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(gateSensitivitySeekBar)

        guardStrengthValueLabel = createTuningValueLabel(sliderLabelNoiseShield)
        advancedPanelLayout.addView(guardStrengthValueLabel)
        guardStrengthSeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(guardStrengthSeekBar)

        recoveryValueLabel = createTuningValueLabel(sliderLabelRecovery)
        advancedPanelLayout.addView(recoveryValueLabel)
        recoverySeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(recoverySeekBar)

        hissReductionValueLabel = createTuningValueLabel(sliderLabelHissReduction)
        advancedPanelLayout.addView(hissReductionValueLabel)
        hissReductionSeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(hissReductionSeekBar)

        bassValueLabel = createTuningValueLabel(sliderLabelBass)
        advancedPanelLayout.addView(bassValueLabel)
        bassSeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(bassSeekBar)

        presenceValueLabel = createTuningValueLabel(sliderLabelPresence)
        advancedPanelLayout.addView(presenceValueLabel)
        presenceSeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(presenceSeekBar)

        trebleValueLabel = createTuningValueLabel(sliderLabelTreble)
        advancedPanelLayout.addView(trebleValueLabel)
        trebleSeekBar = createTuningSeekBar()
        advancedPanelLayout.addView(trebleSeekBar)

        return modeCard
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun maybeStartMic() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), requestRecordAudioCode)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                requestNotificationCode
            )
        }

        requestStartMic()
    }

    private fun requestStartMic() {
        isTransitioning = true
        transitionTargetOn = true
        updateMicButtonUi()
        runAudioTuningUpdate()
        MicForegroundService.requestStart(this)
    }

    private fun requestStopMic() {
        isTransitioning = true
        transitionTargetOn = false
        updateMicButtonUi()
        MicForegroundService.requestStop(this)
    }

    private fun createTuningValueLabel(title: String): TextView {
        return TextView(this).apply {
            text = "$title: 50%"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.textPrimaryColor)
            setPadding(0, dp(8), 0, dp(2))
        }
    }

    private fun createTuningSeekBar(): SeekBar {
        return SeekBar(this).apply {
            max = 100
            progress = 50
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun createCardBackground(): GradientDrawable {
        return createRoundedBackground(palette.cardColor, palette.cardStrokeColor, 18f)
    }

    private fun createRoundedBackground(fillColor: Int, strokeColor: Int, cornerRadiusDp: Float = 14f): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                cornerRadiusDp,
                resources.displayMetrics
            )
            setColor(fillColor)
            setStroke(
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    1f,
                    resources.displayMetrics
                ).toInt(),
                strokeColor
            )
        }
    }

    private fun applySavedTuning() {
        val tuning = settingsStore.getProtectionTuning()
        gateSensitivitySeekBar.progress = tuning.gate
        guardStrengthSeekBar.progress = tuning.guard
        recoverySeekBar.progress = tuning.recovery
        hissReductionSeekBar.progress = tuning.hiss
        bassSeekBar.progress = tuning.eqLow
        presenceSeekBar.progress = tuning.eqMid
        trebleSeekBar.progress = tuning.eqHigh
        micVolumeSeekBar.progress = settingsStore.getOutputVolume()

        updateTuningValueLabels()
        runAudioTuningUpdate()

        val savedMode = settingsStore.getSelectedMode()
        updateSelectedModeUi(savedMode)
    }

    private fun bindModeSelector() {
        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressModeSelectionEvents) return
                val mode = selectableModes.getOrNull(position) ?: return
                if (mode == AppMode.CUSTOM) {
                    updateSelectedModeUi(AppMode.CUSTOM)
                    persistSelectedMode(AppMode.CUSTOM)
                    return
                }
                applyPresetMode(mode)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun bindAdvancedToggle() {
        advancedToggleButton.setOnClickListener {
            val expanded = advancedPanelLayout.visibility == LinearLayout.VISIBLE
            advancedPanelLayout.visibility = if (expanded) LinearLayout.GONE else LinearLayout.VISIBLE
            advancedToggleButton.text = if (expanded) "Mic Settings" else "Hide Mic Settings"
        }
    }

    private fun applyPresetMode(mode: AppMode) {
        val tuning = mode.tuning ?: return
        gateSensitivitySeekBar.progress = tuning.gate
        guardStrengthSeekBar.progress = tuning.guard
        recoverySeekBar.progress = tuning.recovery
        hissReductionSeekBar.progress = tuning.hiss
        bassSeekBar.progress = tuning.eqLow
        presenceSeekBar.progress = tuning.eqMid
        trebleSeekBar.progress = tuning.eqHigh
        updateSelectedModeUi(mode)
        persistSelectedMode(mode)
    }

    private fun updateSelectedModeUi(mode: AppMode) {
        selectedModeLabel.text = "Mode: ${mode.label}"
        val selectedIndex = selectableModes.indexOf(mode)
        if (selectedIndex >= 0 && ::modeSpinner.isInitialized && modeSpinner.selectedItemPosition != selectedIndex) {
            suppressModeSelectionEvents = true
            modeSpinner.setSelection(selectedIndex, false)
            modeSpinner.post { suppressModeSelectionEvents = false }
        }
    }

    private fun persistSelectedMode(mode: AppMode) {
        settingsStore.setSelectedMode(mode)
        if (isMicOn) {
            MicForegroundService.requestRefresh(this)
        }
    }

    private fun currentTuningFromUi(): ProtectionTuning {
        return ProtectionTuning(
            gate = gateSensitivitySeekBar.progress,
            guard = guardStrengthSeekBar.progress,
            recovery = recoverySeekBar.progress,
            hiss = hissReductionSeekBar.progress,
            eqLow = bassSeekBar.progress,
            eqMid = presenceSeekBar.progress,
            eqHigh = trebleSeekBar.progress
        )
    }

    private fun syncPresetModeWithCurrentValues() {
        val mode = AppMode.detectFrom(currentTuningFromUi())
        updateSelectedModeUi(mode)
        persistSelectedMode(mode)
    }

    private fun bindTuningControls() {
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateTuningValueLabels()
                runAudioTuningUpdate()
                persistTuningValues()
                if (fromUser) {
                    syncPresetModeWithCurrentValues()
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }

        gateSensitivitySeekBar.setOnSeekBarChangeListener(listener)
        guardStrengthSeekBar.setOnSeekBarChangeListener(listener)
        recoverySeekBar.setOnSeekBarChangeListener(listener)
        hissReductionSeekBar.setOnSeekBarChangeListener(listener)
        bassSeekBar.setOnSeekBarChangeListener(listener)
        presenceSeekBar.setOnSeekBarChangeListener(listener)
        trebleSeekBar.setOnSeekBarChangeListener(listener)

        micVolumeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val safeProgress = progress.coerceIn(0, 150)
                updateOutputVolumeLabel(safeProgress)
                NativeAudioBridge.setOutputGain(volumeGainFromProgress(safeProgress))
                settingsStore.setOutputVolume(safeProgress)
                if (isMicOn) {
                    MicForegroundService.requestRefresh(this@MainActivity)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        updateOutputVolumeLabel(micVolumeSeekBar.progress)
    }

    private fun persistTuningValues() {
        settingsStore.saveProtectionTuning(currentTuningFromUi())
    }

    private fun runAudioTuningUpdate() {
        val gate = gateSensitivitySeekBar.progress / 100f
        val guard = guardStrengthSeekBar.progress / 100f
        val recovery = recoverySeekBar.progress / 100f
        val hissReduction = hissReductionSeekBar.progress / 100f

        NativeAudioBridge.setProtectionTuning(gate, guard, recovery)
        NativeAudioBridge.setHissReduction(hissReduction)

        val eqLow = eqGainFromProgress(bassSeekBar.progress)
        val eqMid = eqGainFromProgress(presenceSeekBar.progress)
        val eqHigh = eqGainFromProgress(trebleSeekBar.progress)
        NativeAudioBridge.setEqualizerBands(eqLow, eqMid, eqHigh)
        NativeAudioBridge.setOutputGain(volumeGainFromProgress(micVolumeSeekBar.progress))

        if (isMicOn) {
            MicForegroundService.requestRefresh(this)
        }
    }

    private fun eqGainFromProgress(progress: Int): Float {
        return 1.0f + ((progress - 50) / 50.0f) * 0.6f
    }

    private fun volumeGainFromProgress(progress: Int): Float {
        return (progress.coerceIn(0, 150) / 100.0f).coerceIn(0.0f, 1.5f)
    }

    private fun updateOutputVolumeLabel(progress: Int) {
        if (!::micVolumeValueLabel.isInitialized) return
        micVolumeValueLabel.text = "$sliderLabelOutputVolume: ${progress.coerceIn(0, 150)}%"
    }

    private fun updateTuningValueLabels() {
        gateSensitivityValueLabel.text = "$sliderLabelVoicePickup: ${gateSensitivitySeekBar.progress}%"
        guardStrengthValueLabel.text = "$sliderLabelNoiseShield: ${guardStrengthSeekBar.progress}%"
        recoveryValueLabel.text = "$sliderLabelRecovery: ${recoverySeekBar.progress}%"
        hissReductionValueLabel.text = "$sliderLabelHissReduction: ${hissReductionSeekBar.progress}%"
        bassValueLabel.text = "$sliderLabelBass: ${bassSeekBar.progress}%"
        presenceValueLabel.text = "$sliderLabelPresence: ${presenceSeekBar.progress}%"
        trebleValueLabel.text = "$sliderLabelTreble: ${trebleSeekBar.progress}%"
    }

    private fun refreshRouteAndProtectionStatus(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()

        if (force || now - lastRoutePollMs >= 1000L) {
            cachedRouteLabel = routeHelper.getOutputRouteLabel()
            routeStatusLabel.text = "Output: $cachedRouteLabel"
            lastRoutePollMs = now
        }

        if (!isMicOn) {
            cachedProtectionText = "Protection: Standby"
            protectionStatusLabel.text = cachedProtectionText
            return
        }

        if (force || now - lastProtectionPollMs >= 240L) {
            val attenuationDb = NativeAudioBridge.getProtectionAttenuationDb()
            val state = if (attenuationDb < -3.0f) "Working" else "Ready"
            cachedProtectionText = "Protection: $state (${String.format("%.1f", attenuationDb)} dB)"
            protectionStatusLabel.text = cachedProtectionText
            lastProtectionPollMs = now
        }
    }

    private fun updateMicButtonUi() {
        if (!::micToggleButton.isInitialized) return

        if (isTransitioning) {
            micStateLabel.text = if (transitionTargetOn) "Microphone is starting..." else "Microphone is stopping..."
            micStateLabel.setTextColor(palette.textSecondaryColor)
            micToggleButton.text = if (transitionTargetOn) "Starting..." else "Stopping..."
            micToggleButton.background = createRoundedBackground(palette.actionWarningColor, palette.actionWarningColor, 16f)
            micToggleButton.setTextColor(android.graphics.Color.WHITE)
            IconStyler.setTintedStartIcon(micToggleButton, R.drawable.ic_mic_settings, android.graphics.Color.WHITE, dp(10))
            setMicVolumeVisible(true)
            return
        }

        if (isMicOn) {
            micStateLabel.text = "Microphone is live"
            micStateLabel.setTextColor(palette.textPrimaryColor)
            micToggleButton.text = "Stop Microphone"
            micToggleButton.background = createRoundedBackground(palette.actionDangerColor, palette.actionDangerColor, 16f)
            micToggleButton.setTextColor(android.graphics.Color.WHITE)
            IconStyler.setTintedStartIcon(micToggleButton, R.drawable.ic_mic_off, android.graphics.Color.WHITE, dp(10))
            setMicVolumeVisible(true)
        } else {
            micStateLabel.text = "Microphone is off"
            micStateLabel.setTextColor(palette.textPrimaryColor)
            micToggleButton.text = "Start Microphone"
            micToggleButton.background = createRoundedBackground(palette.actionPrimaryColor, palette.actionPrimaryColor, 16f)
            micToggleButton.setTextColor(android.graphics.Color.WHITE)
            IconStyler.setTintedStartIcon(micToggleButton, R.drawable.ic_mic_on, android.graphics.Color.WHITE, dp(10))
            setMicVolumeVisible(false)
        }
    }

    private fun setMicVolumeVisible(visible: Boolean) {
        if (!::micVolumeContainer.isInitialized || !::micVolumePlaceholder.isInitialized) return
        micVolumeContainer.visibility = if (visible) View.VISIBLE else View.GONE
        micVolumePlaceholder.visibility = if (visible) View.GONE else View.VISIBLE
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
        volumeMeterLabel.text = "${String.format("%.1f", clamped)} dB"
        refreshRouteAndProtectionStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestRecordAudioCode) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                maybeStartMic()
            }
            return
        }

        if (requestCode == requestNotificationCode) return
    }

    override fun onStart() {
        super.onStart()
        registerMicStateReceiver()
    }

    override fun onResume() {
        super.onResume()
        syncMicStateFromPrefs()
        refreshRouteAndProtectionStatus(force = true)
    }

    override fun onStop() {
        unregisterReceiver(serviceStateReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        stopMetering()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
    }

    private fun registerMicStateReceiver() {
        val filter = IntentFilter(MicForegroundService.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(
            this,
            serviceStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun syncMicStateFromPrefs() {
        val running = settingsStore.isMicRunning()
        applyMicRunningState(running)
    }

    private fun applyMicRunningState(running: Boolean) {
        isMicOn = running
        isTransitioning = false
        transitionTargetOn = false
        updateMicButtonUi()
        if (isMicOn) {
            startMetering()
        } else {
            stopMetering()
            updateVolumeMeter(-90f)
        }
    }
}
