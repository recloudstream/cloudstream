package com.lagradost.cloudstream3.ui.player

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import android.content.Context
import android.content.DialogInterface
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AlphaAnimation
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.button.MaterialButton
import com.lagradost.cloudstream3.CommonActivity.keyEventListener
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.databinding.FragmentPlayerBinding
import com.lagradost.cloudstream3.databinding.PlayerCustomLayoutBinding
import com.lagradost.cloudstream3.databinding.SpeedDialogBinding
import com.lagradost.cloudstream3.databinding.SubtitleOffsetBinding
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer.Companion.subsProvidersIsActive
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.AppContextUtils.isUsingMobileData
import com.lagradost.cloudstream3.utils.AppContextUtils.shouldShowPlayerMetadata
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.attachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.detachBackPressedCallback
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.hideSystemUI
import com.lagradost.cloudstream3.utils.UIHelper.popCurrentPage
import com.lagradost.cloudstream3.utils.UIHelper.toPx
import com.lagradost.cloudstream3.utils.setText
import com.lagradost.cloudstream3.utils.txt
import kotlin.math.roundToInt

private const val SUBTITLE_DELAY_BUNDLE_KEY = "subtitle_delay"

@OptIn(UnstableApi::class)
open class FullScreenPlayer : AbstractPlayerFragment<FragmentPlayerBinding>(
    BindingCreator.Bind(FragmentPlayerBinding::bind)
) {
    override fun pickLayout(): Int = R.layout.fragment_player
    protected open var lockRotation = true
    protected var playerBinding: PlayerCustomLayoutBinding? = null

    protected var isShowing = false
    protected var isLocked = false
    protected var timestampShowState = false
    private var metadataVisibilityToken = 0
    protected var hasEpisodes = false
        private set

    protected var currentQualityProfile = 1

    protected var androidTVInterfaceOffSeekTime = 10000L
    protected var androidTVInterfaceOnSeekTime = 30000L
    protected var playBackSpeedEnabled = false
    protected var playerResizeEnabled = false
    protected var playerRotateEnabled = false
    protected var rotatedManually = false
    private var hideControlsNames = false
    protected var subtitleDelay
        set(value) = try {
            player.setSubtitleOffset(value)
        } catch (e: Exception) {
            logError(e)
        }
        get() = try {
            player.getSubtitleOffset()
        } catch (e: Exception) {
            logError(e)
            0L
        }

    private var isShowingEpisodeOverlay: Boolean = false
    private var previousPlayStatus: Boolean = false

    override fun fixLayout(view: View) = Unit

    protected var selectSourceDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var selectTrackDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var selectSpeedDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var selectSubtitlesDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var selectCompressorDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var selectResizeDialog: Dialog? = null
        set(value) {
            val prevField = field
            field = value
            if (value == null && prevField != null) {
                autoHide()
            }
        }
    protected var playBackCompressorEnabled = false

    fun isDialogOpen() =
        selectSourceDialog?.isShowing == true
                || selectTrackDialog?.isShowing == true
                || selectSpeedDialog?.isShowing == true
                || selectSubtitlesDialog?.isShowing == true
                || selectCompressorDialog?.isShowing == true
                || selectResizeDialog?.isShowing == true
                || isShowingEpisodeOverlay

    private fun scheduleMetadataVisibility() {
        val metadataScrim = playerBinding?.playerMetadataScrim ?: return
        val ctx = metadataScrim.context ?: return

        if (!ctx.shouldShowPlayerMetadata()) {
            metadataScrim.isVisible = false
            metadataVisibilityToken++
            return
        }

        if (isLayout(PHONE)) {
            metadataScrim.isVisible = false
            metadataVisibilityToken++
            return
        }

        val isPaused = currentPlayerStatus == CSPlayerLoading.IsPaused
        val token = ++metadataVisibilityToken

        if (isPaused) {
            metadataScrim.postDelayed({
                if (token != metadataVisibilityToken) return@postDelayed
                if (metadataScrim.isVisible) return@postDelayed
                if (currentPlayerStatus != CSPlayerLoading.IsPaused) return@postDelayed
                if (isDialogOpen()) return@postDelayed

                metadataScrim.alpha = 0f
                metadataScrim.isVisible = true
                metadataScrim.animate()
                    .alpha(1f)
                    .setDuration(500L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                hidePlayerUI()
            }, 8000L)
        } else {
            if (metadataScrim.isVisible) {
                metadataScrim.animate()
                    .alpha(0f)
                    .setDuration(300L)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction {
                        metadataScrim.alpha = 0f
                        metadataScrim.isVisible = false
                    }
                    .start()
            }
        }
    }

    override fun onDestroyView() {
        playerHostView?.releaseOverlayLayoutListener()
        playerBinding = null
        super.onDestroyView()
    }

    open fun showMirrorsDialogue() {
        throw NotImplementedError()
    }

    open fun showTracksDialogue() {
        throw NotImplementedError()
    }

    open fun openOnlineSubPicker(
        context: Context,
        loadResponse: LoadResponse?,
        dismissCallback: (() -> Unit)
    ) {
        throw NotImplementedError()
    }

    open fun showEpisodesOverlay() {
        throw NotImplementedError()
    }

    open fun isThereEpisodes(): Boolean {
        return false
    }

    override fun exitedPipMode() {
        animateLayoutChanges()
    }

    private fun animateLayoutChangesForSubtitles() =
        playerBinding?.bottomPlayerBar?.post {
            val sView = subView ?: return@post
            val sStyle = CustomDecoder.style
            val binding = playerBinding ?: return@post

            val move = if (isShowing) minOf(
                -sStyle.elevation.toPx,
                binding.previewFrameLayout.height - binding.bottomPlayerBar.height
            ) else -sStyle.elevation.toPx

            sView.animateY(move.toFloat())
        }

    private fun View.animateY(value: Float) {
        ObjectAnimator.ofFloat(this, "translationY", value).apply {
            duration = 200
            start()
        }
    }

    private fun View.animateX(value: Float) {
        ObjectAnimator.ofFloat(this, "translationX", value).apply {
            duration = 200
            start()
        }
    }

    protected fun animateLayoutChanges() {
        playerBinding?.apply {
            if (isLayout(PHONE)) {
                exoProgress.isEnabled = isShowing
            }

            if (isShowing) {
                updateUIVisibility()
            } else {
                toggleEpisodesOverlay(false)
                playerHolder.postDelayed({ updateUIVisibility() }, 200)
            }

            val titleMove = if (isShowing) 0f else -50.toPx.toFloat()

            listOfNotNull(
                playerVideoTitleHolder,
                playerVideoTitleRez,
                playerVideoInfo,
                playerGoBackHolder,
                playerVideoClock,
            ).forEach {
                it.animateY(titleMove)
            }

            playerMetadataScrim.animateY(1f)

            val playerBarMove = if (isShowing) 0f else 50.toPx.toFloat()
            bottomPlayerBar.animateY(playerBarMove)

            if (isLayout(PHONE)) {
                playerEpisodesButton.animateX(if (isShowing) 0f else 50.toPx.toFloat())
            }

            val fadeTo = if (isShowing) 1f else 0f
            val fadeAnimation = AlphaAnimation(1f - fadeTo, fadeTo)

            fadeAnimation.duration = 100
            fadeAnimation.fillAfter = true

            animateLayoutChangesForSubtitles()

            val playerSourceMove = if (isShowing) 0f else -50.toPx.toFloat()

            playerOpenSource.animateY(playerSourceMove)

            if (!isLocked) {
                playerHostView?.gestureHelper?.animateCenterControls(fadeTo)
                shadowOverlay.isVisible = true
                shadowOverlay.startAnimation(fadeAnimation)
                downloadBothHeader.startAnimation(fadeAnimation)
            }

            bottomPlayerBar.startAnimation(fadeAnimation)
            playerOpenSource.startAnimation(fadeAnimation)
            playerTopHolder.startAnimation(fadeAnimation)
        }
    }

    override fun subtitlesChanged() {
        val tracks = player.getVideoTracks()
        val isBuiltinSubtitles = tracks.currentTextTracks.all { track ->
            track.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES
        }
        playerBinding?.playerSubtitleOffsetBtt?.isGone =
            isBuiltinSubtitles || tracks.currentTextTracks.isEmpty()
    }

    private fun restoreOrientationWithSensor(activity: Activity) {
        val currentOrientation = activity.resources.configuration.orientation
        val orientation = when (currentOrientation) {
            Configuration.ORIENTATION_LANDSCAPE ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

            Configuration.ORIENTATION_PORTRAIT ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

            else -> playerHostView?.dynamicOrientation() ?: return
        }
        activity.requestedOrientation = orientation
    }

    private fun toggleOrientationWithSensor(activity: Activity) {
        val currentOrientation = activity.resources.configuration.orientation
        val orientation: Int = when (currentOrientation) {
            Configuration.ORIENTATION_LANDSCAPE ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

            Configuration.ORIENTATION_PORTRAIT ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

            else -> playerHostView?.dynamicOrientation() ?: return
        }
        activity.requestedOrientation = orientation
    }

    private fun lockOrientation(activity: Activity) {
        val display = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
            @Suppress("DEPRECATION")
            (activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        else activity.display!!
        val rotation = display.rotation
        val currentOrientation = activity.resources.configuration.orientation
        val orientation: Int
        when (currentOrientation) {
            Configuration.ORIENTATION_LANDSCAPE ->
                orientation =
                    if (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_90)
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE

            Configuration.ORIENTATION_PORTRAIT ->
                orientation =
                    if (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_270)
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT

            else -> orientation = playerHostView?.dynamicOrientation() ?: return
        }
        activity.requestedOrientation = orientation
    }

    private fun updateOrientation(ignoreDynamicOrientation: Boolean = false) {
        activity?.apply {
            if (lockRotation) {
                if (isLocked) {
                    lockOrientation(this)
                } else {
                    if (ignoreDynamicOrientation || rotatedManually) {
                        restoreOrientationWithSensor(this)
                    } else {
                        this.requestedOrientation =
                            playerHostView?.dynamicOrientation() ?: return@apply
                    }
                }
            }
        }
    }

    private fun setupKeyEventListener() {
        keyEventListener = { (event, hasNavigated) ->
            when {
                event == null -> false
                event.action == KeyEvent.ACTION_DOWN &&
                        (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                                event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) ->
                    playerHostView?.handleVolumeKey(event.keyCode) ?: false

                player.isActive() -> handleKeyEvent(event, hasNavigated)
                else -> false
            }
        }
    }

    override fun onResume() {
        playerHostView?.enterFullscreen { updateOrientation() }
        setupKeyEventListener()
        playerHostView?.verifyVolume()
        activity?.attachBackPressedCallback("FullScreenPlayer") {
            if (isShowingEpisodeOverlay) {
                if (isLayout(TV or EMULATOR)) {
                    playerPausePlay?.requestFocus()
                }
                toggleEpisodesOverlay(show = false)
                return@attachBackPressedCallback
            } else if (isShowing && isLayout(TV or EMULATOR)) {
                onClickChange()
            } else {
                activity?.popCurrentPage("FullScreenPlayer")
            }
        }
        playerHostView?.requestUpdateBrightnessOverlayOnNextLayout()
        super.onResume()
    }

    override fun onStop() {
        activity?.detachBackPressedCallback("FullScreenPlayer")
        super.onStop()
    }

    override fun onDestroy() {
        playerHostView?.exitFullscreen()
        super.onDestroy()
    }

    private fun setPlayBackSpeed(speed: Float) {
        try {
            DataStoreHelper.playBackSpeed = speed
            playerBinding?.playerSpeedBtt?.text =
                getString(R.string.player_speed_text_format).format(speed)
                    .replace(".0x", "x")
        } catch (e: Exception) {
            logError(e)
        }

        player.setPlaybackSpeed(speed)
    }

    private fun skipOp() {
        player.seekTime(85000)
    }

    private fun showResizeDialog() {
        val act = activity ?: return
        val entries = PlayerResize.entries
        val names = entries.map { getString(it.nameRes) }.toTypedArray()
        val currentIndex = (playerHostView?.resizeMode ?: 0).coerceIn(0, entries.lastIndex)

        val dialog = AlertDialog.Builder(act, R.style.AlertDialogCustom)
            .setTitle(R.string.player_aspect_ratio_resize)
            .setSingleChoiceItems(names, currentIndex) { d, which ->
                resize(entries[which], true)
                d.dismiss()
            }
            .setOnDismissListener {
                activity?.hideSystemUI()
                selectResizeDialog = null
            }
            .create()

        selectResizeDialog = dialog
        dialog.show()
    }

    private fun showSubtitleOffsetDialog() {
        val ctx = context ?: return
        player.handleEvent(
            CSPlayerEvent.Pause,
            PlayerEventSource.UI
        )

        val binding = SubtitleOffsetBinding.inflate(LayoutInflater.from(ctx), null, false)

        val dialog = Dialog(ctx, R.style.DialogFullscreenPlayer).apply {
            setContentView(binding.root)
        }
        this.selectSubtitlesDialog = dialog
        dialog.show()

        val isPortrait =
            ctx.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        fixSystemBarsPadding(binding.root, fixIme = isPortrait)

        var currentOffset = subtitleDelay
        binding.apply {
            var subtitleAdapter: SubtitleOffsetItemAdapter? = null

            subtitleOffsetInput.doOnTextChanged { text, _, _, _ ->
                text?.toString()?.toLongOrNull()?.let { time ->
                    currentOffset = time

                    val playerPosition = player.getPosition() ?: 0
                    val totalPosition = playerPosition + currentOffset
                    subtitleAdapter?.updateTime(totalPosition)

                    subtitleAdapter?.getLatestActiveItem(totalPosition)
                        ?.let { subtitlePos ->
                            subtitleOffsetRecyclerview.scrollToPosition(subtitlePos)
                        }

                    val str = when {
                        time > 0L -> {
                            txt(R.string.subtitle_offset_extra_hint_before_format, time)
                        }

                        time < 0L -> {
                            txt(R.string.subtitle_offset_extra_hint_later_format, -time)
                        }

                        else -> {
                            txt(R.string.subtitle_offset_extra_hint_none_format)
                        }
                    }
                    subtitleOffsetSubTitle.setText(str)
                }
            }
            subtitleOffsetInput.text =
                Editable.Factory.getInstance()?.newEditable(currentOffset.toString())

            val subtitles = player.getSubtitleCues().toMutableList()

            subtitleOffsetRecyclerview.isVisible = subtitles.isNotEmpty()
            noSubtitlesLoadedNotice.isVisible = subtitles.isEmpty()

            val initialSubtitlePosition = (player.getPosition() ?: 0) + currentOffset
            subtitleAdapter =
                SubtitleOffsetItemAdapter(initialSubtitlePosition) { subtitleCue ->
                    val playerPosition = player.getPosition() ?: 0
                    subtitleOffsetInput.text = Editable.Factory.getInstance()
                        ?.newEditable((subtitleCue.startTimeMs - playerPosition).toString())
                }.apply {
                    submitList(subtitles)
                }

            subtitleOffsetRecyclerview.adapter = subtitleAdapter
            (subtitleOffsetRecyclerview.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations =
                false

            val firstSubtitle = subtitleAdapter.getLatestActiveItem(initialSubtitlePosition)
            subtitleOffsetRecyclerview.scrollToPosition(firstSubtitle)

            val buttonChange = 100L
            val buttonChangeMore = 1000L

            fun changeBy(by: Long) {
                val current = (subtitleOffsetInput.text?.toString()?.toLongOrNull() ?: 0) + by
                subtitleOffsetInput.text =
                    Editable.Factory.getInstance()?.newEditable(current.toString())
            }

            subtitleOffsetAdd.setOnClickListener {
                changeBy(buttonChange)
            }
            subtitleOffsetAddMore.setOnClickListener {
                changeBy(buttonChangeMore)
            }
            subtitleOffsetSubtract.setOnClickListener {
                changeBy(-buttonChange)
            }
            subtitleOffsetSubtractMore.setOnClickListener {
                changeBy(-buttonChangeMore)
            }

            dialog.setOnDismissListener {
                selectSubtitlesDialog = null
                activity?.hideSystemUI()
            }
            applyBtt.setOnClickListener {
                selectSubtitlesDialog = null
                subtitleDelay = currentOffset
                dialog.dismissSafe(activity)
                player.seekTime(1L)
            }
            resetBtt.setOnClickListener {
                selectSubtitlesDialog = null
                subtitleDelay = 0
                dialog.dismissSafe(activity)
                player.seekTime(1L)
            }
            cancelBtt.setOnClickListener {
                selectSubtitlesDialog = null
                dialog.dismissSafe(activity)
            }
        }
    }

    @SuppressLint("SetTextI18n")
    fun updateSpeedDialogBinding(binding: SpeedDialogBinding) {
        val speed = player.getPlaybackSpeed()
        binding.speedText.text = "%.2fx".format(speed).replace(".0x", "x")
        binding.speedBar.value =
            (speed.coerceIn(0.1f, 2.0f) / binding.speedBar.stepSize).roundToInt()
                .toFloat() * binding.speedBar.stepSize
    }

    private fun showSpeedDialog() {
        val act = activity ?: return
        val isPlaying = player.getIsPlaying()
        player.handleEvent(CSPlayerEvent.Pause, PlayerEventSource.UI)

        val binding: SpeedDialogBinding = SpeedDialogBinding.inflate(
            LayoutInflater.from(act)
        )

        updateSpeedDialogBinding(binding)
        for ((view, speed) in arrayOf(
            binding.speed25 to 0.25f,
            binding.speed100 to 1.0f,
            binding.speed125 to 1.25f,
            binding.speed150 to 1.5f,
            binding.speed200 to 2.0f,
        )) {
            view.setOnClickListener {
                setPlayBackSpeed(speed)
                updateSpeedDialogBinding(binding)
            }
        }

        binding.speedMinus.setOnClickListener {
            setPlayBackSpeed(maxOf((player.getPlaybackSpeed() - 0.1f), 0.1f))
            updateSpeedDialogBinding(binding)
        }

        binding.speedPlus.setOnClickListener {
            setPlayBackSpeed(minOf((player.getPlaybackSpeed() + 0.1f), 2.0f))
            updateSpeedDialogBinding(binding)
        }

        binding.speedBar.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                setPlayBackSpeed(value)
                updateSpeedDialogBinding(binding)
            }
        }

        val dismiss = DialogInterface.OnDismissListener {
            activity?.hideSystemUI()
            if (isPlaying) {
                player.handleEvent(CSPlayerEvent.Play, PlayerEventSource.UI)
            }
            selectSpeedDialog = null
        }

        val builder =
            AlertDialog.Builder(act, R.style.AlertDialogCustom)
                .setView(binding.root)
        builder.setOnDismissListener(dismiss)
        val dialog = builder.create()
        this.selectSpeedDialog = dialog
        dialog.show()
    }

    @SuppressLint("ResourceType")
    private fun showCompressorDialog() {
        val act = activity ?: return
        val compressor = (player as? CS3IPlayer)?.compressor ?: return

        restoreCompressorSettings()

        data class Snap(val enabled: Boolean, val threshold: Float, val makeupGain: Float)
        val snap = Snap(compressor.enabled, compressor.threshold, compressor.makeupGain)

        val binding = com.lagradost.cloudstream3.databinding.CompressorDialogBinding
            .inflate(android.view.LayoutInflater.from(act))

        fun updateCurrentLabel() {
            binding.compressorCurrentLabel.text = if (compressor.enabled) {
                act.getString(
                    R.string.compressor_on_format,
                    compressor.threshold.toInt(),
                    compressor.makeupGain.toInt()
                )
            } else {
                act.getString(R.string.compressor_off)
            }
        }

        fun updateThresholdLabel() {
            binding.compressorThresholdLabel.text =
                act.getString(R.string.compressor_threshold_label, compressor.threshold.toInt())
        }

        fun updateMakeupLabel() {
            binding.compressorMakeupLabel.text =
                act.getString(R.string.compressor_makeup_label, compressor.makeupGain.toInt())
        }

        fun updateThresholdHint() {
            binding.compressorThresholdHint.text =
                act.getString(R.string.compressor_threshold_hint, compressor.threshold.toInt())
        }

        fun updateMakeupHint() {
            binding.compressorMakeupHint.text =
                act.getString(R.string.compressor_makeup_hint, compressor.makeupGain.toInt())
        }

        fun syncEnableButtons() {
            val ctx = context ?: return
            listOf(
                binding.compressorEnableBtt to compressor.enabled,
                binding.compressorDisableBtt to !compressor.enabled,
            ).forEach { (btn, active) ->
                val styleAttr = if (active) R.style.WhiteButton else R.style.BlackButton
                val ta = ctx.obtainStyledAttributes(
                    styleAttr,
                    intArrayOf(
                        com.google.android.material.R.attr.backgroundTint,
                        android.R.attr.textColor,
                    )
                )
                btn.backgroundTintList = ta.getColorStateList(0)
                ta.getColorStateList(1)?.let { btn.setTextColor(it) }
                ta.recycle()
            }
            updateCurrentLabel()
        }

        val allPresets = listOf(
            binding.compressorPresetLight,
            binding.compressorPresetDialog,
            binding.compressorPresetHeavy,
        )

        fun syncPresetButtons(active: com.google.android.material.button.MaterialButton?) {
            val ctx = context ?: return
            allPresets.forEach { btn ->
                val isActive = btn == active
                val ta = ctx.obtainStyledAttributes(
                    if (isActive) R.style.WhiteButton else R.style.BlackButton,
                    intArrayOf(
                        com.google.android.material.R.attr.backgroundTint,
                        android.R.attr.textColor,
                    )
                )
                btn.backgroundTintList = ta.getColorStateList(0)
                ta.getColorStateList(1)?.let { btn.setTextColor(it) }
                ta.recycle()
            }
        }

        fun matchingPresetButton(): com.google.android.material.button.MaterialButton? = when {
            compressor.threshold == -18f && compressor.makeupGain == 4f -> binding.compressorPresetLight
            compressor.threshold == -24f && compressor.makeupGain == 12f -> binding.compressorPresetDialog
            compressor.threshold == -30f && compressor.makeupGain == 16f -> binding.compressorPresetHeavy
            else -> null
        }

        fun applyPreset(
            threshold: Float,
            makeup: Float,
            activeBtn: com.google.android.material.button.MaterialButton
        ) {
            compressor.threshold = threshold
            compressor.makeupGain = makeup
            binding.compressorThresholdBar.value = threshold.coerceIn(-30f, 0f)
            binding.compressorRatioBar.value = makeup.coerceIn(0f, 24f)
            updateThresholdLabel()
            updateMakeupLabel()
            updateThresholdHint()
            updateMakeupHint()
            updateCurrentLabel()
            syncPresetButtons(activeBtn)
        }

        binding.compressorThresholdBar.value = compressor.threshold.coerceIn(-30f, 0f)
        binding.compressorRatioBar.value = compressor.makeupGain.coerceIn(0f, 24f)
        updateThresholdLabel()
        updateMakeupLabel()
        updateThresholdHint()
        updateMakeupHint()
        syncEnableButtons()
        syncPresetButtons(matchingPresetButton())

        binding.compressorEnableBtt.setOnClickListener {
            compressor.enabled = true
            syncEnableButtons()
        }
        binding.compressorDisableBtt.setOnClickListener {
            compressor.enabled = false
            syncEnableButtons()
        }

        binding.compressorThresholdBar.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                compressor.threshold = value
                updateThresholdLabel()
                updateThresholdHint()
                updateCurrentLabel()
                syncPresetButtons(matchingPresetButton())
            }
        }
        binding.thresholdMinus.setOnClickListener {
            val v = (compressor.threshold - 1f).coerceIn(-30f, 0f)
            compressor.threshold = v
            binding.compressorThresholdBar.value = v
            updateThresholdLabel()
            updateThresholdHint()
            updateCurrentLabel()
            syncPresetButtons(matchingPresetButton())
        }
        binding.thresholdPlus.setOnClickListener {
            val v = (compressor.threshold + 1f).coerceIn(-30f, 0f)
            compressor.threshold = v
            binding.compressorThresholdBar.value = v
            updateThresholdLabel()
            updateThresholdHint()
            updateCurrentLabel()
            syncPresetButtons(matchingPresetButton())
        }

        binding.compressorRatioBar.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                compressor.makeupGain = value
                updateMakeupLabel()
                updateMakeupHint()
                updateCurrentLabel()
                syncPresetButtons(matchingPresetButton())
            }
        }
        binding.ratioMinus.setOnClickListener {
            val v = (compressor.makeupGain - 1f).coerceIn(0f, 24f)
            compressor.makeupGain = v
            binding.compressorRatioBar.value = v
            updateMakeupLabel()
            updateMakeupHint()
            updateCurrentLabel()
            syncPresetButtons(matchingPresetButton())
        }
        binding.ratioPlus.setOnClickListener {
            val v = (compressor.makeupGain + 1f).coerceIn(0f, 24f)
            compressor.makeupGain = v
            binding.compressorRatioBar.value = v
            updateMakeupLabel()
            updateMakeupHint()
            updateCurrentLabel()
            syncPresetButtons(matchingPresetButton())
        }

        binding.compressorPresetLight.setOnClickListener {
            applyPreset(-18f, 4f, binding.compressorPresetLight)
        }
        binding.compressorPresetDialog.setOnClickListener {
            applyPreset(-24f, 12f, binding.compressorPresetDialog)
        }
        binding.compressorPresetHeavy.setOnClickListener {
            applyPreset(-30f, 16f, binding.compressorPresetHeavy)
        }

        val dialog = AlertDialog.Builder(act, R.style.AlertDialogCustom)
            .setView(binding.root)
            .setOnDismissListener {
                activity?.hideSystemUI()
                selectCompressorDialog = null
            }
            .create()
        selectCompressorDialog = dialog

        binding.applyBtt.setOnClickListener {
            saveCompressorSettings(compressor)
            dialog.dismiss()
        }
        binding.resetBtt.setOnClickListener {
            applyPreset(-24f, 12f, binding.compressorPresetDialog)
            compressor.enabled = true
            syncEnableButtons()
        }
        binding.cancelBtt.setOnClickListener {
            compressor.enabled = snap.enabled
            compressor.threshold = snap.threshold
            compressor.makeupGain = snap.makeupGain
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun saveCompressorSettings(c: DynamicRangeCompressor) {
        setKey(COMPRESSOR_ENABLED_KEY, c.enabled)
        setKey(COMPRESSOR_THRESHOLD_KEY, c.threshold)
        setKey(COMPRESSOR_RATIO_KEY, c.ratio)
        setKey(COMPRESSOR_ATTACK_KEY, c.attackMs)
        setKey(COMPRESSOR_RELEASE_KEY, c.releaseMs)
        setKey(COMPRESSOR_MAKEUP_KEY, c.makeupGain)
    }

    protected fun restoreCompressorSettings() {
        val c = (player as? CS3IPlayer)?.compressor ?: return
        c.restoreSavedSettings()
    }

    private fun onClickChange() {
        isShowing = !isShowing
        if (isShowing) autoHide()
        activity?.hideSystemUI()
        animateLayoutChanges()
        if (playerBinding?.playerEpisodeOverlay?.isGone == true) playerBinding?.playerPausePlay?.requestFocus()
    }

    private fun toggleLock() {
        if (!isShowing) {
            onClickChange()
        }

        isLocked = !isLocked
        playerHostView?.isLocked = isLocked
        updateOrientation(true)

        if (isLocked && isShowing) {
            playerBinding?.playerHolder?.postDelayed({
                if (isLocked && isShowing) {
                    onClickChange()
                }
            }, 200)
        }

        val fadeTo = if (isLocked) 0f else 1f
        playerHostView?.gestureHelper?.animateCenterControls(fadeTo)
        playerBinding?.apply {
            val fadeAnimation = AlphaAnimation(playerVideoTitleHolder.alpha, fadeTo).apply {
                duration = 100
                fillAfter = true
            }

            updateUIVisibility()
            downloadBothHeader.startAnimation(fadeAnimation)

            if (hasEpisodes)
                playerEpisodesButton.startAnimation(fadeAnimation)

            playerVideoTitleRez.startAnimation(fadeAnimation)
            playerVideoInfo.startAnimation(fadeAnimation)
            playerEpisodeFiller.startAnimation(fadeAnimation)
            playerVideoTitleHolder.startAnimation(fadeAnimation)
            playerTopHolder.startAnimation(fadeAnimation)
            playerLockHolder.startAnimation(fadeAnimation)
            shadowOverlay.isVisible = true
            shadowOverlay.startAnimation(fadeAnimation)
        }
        updateLockUI()
    }

    private fun updateUIVisibility() {
        val isGone = isLocked || !isShowing
        var togglePlayerTitleGone = isGone
        context?.let {
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(it)
            val limitTitle = settingsManager.getInt(getString(R.string.prefer_limit_title_key), 0)
            if (limitTitle < 0) {
                togglePlayerTitleGone = true
            }
        }
        playerBinding?.apply {
            playerLockHolder.isGone = isGone
            playerVideoBar.isGone = isGone

            playerPausePlayHolderHolder.isGone =
                isGone || currentPlayerStatus == CSPlayerLoading.IsBuffering
            playerTopHolder.isGone = isGone
            val showPlayerEpisodes = !isGone && isThereEpisodes()
            playerEpisodesButtonRoot.isVisible = showPlayerEpisodes
            playerEpisodesButton.isVisible = showPlayerEpisodes
            playerVideoTitleHolder.isGone = togglePlayerTitleGone || playerVideoTitle.text.isBlank()
            playerVideoTitleRez.isGone = isGone || playerVideoTitleRez.text.isBlank()
            playerEpisodeFiller.isGone = isGone
            playerCenterMenu.isGone = isGone
            playerLock.isGone = !isShowing
            playerGoBackHolder.isGone = isGone
            playerSourcesBtt.isGone = isGone
            shadowOverlay.isGone = isGone
            playerSkipEpisode.isClickable = !isGone
        }
    }

    private fun updateLockUI() {
        playerBinding?.apply {
            playerLock.setIconResource(if (isLocked) R.drawable.video_locked else R.drawable.video_unlocked)
            val color = if (isLocked) context?.colorFromAttribute(R.attr.colorPrimary)
            else Color.WHITE
            if (color != null) {
                playerLock.setTextColor(color)
                playerLock.iconTint = ColorStateList.valueOf(color)
                playerLock.rippleColor =
                    ColorStateList.valueOf(Color.argb(50, color.red, color.green, color.blue))
            }
        }
    }

    protected fun autoHide() {
        metadataVisibilityToken++
        playerHostView?.scheduleAutoHide()
        scheduleMetadataVisibility()
    }

    override fun onAutoHideUI() {
        if (player.getIsPlaying()) onClickChange()
    }

    protected fun hidePlayerUI() {
        if (isShowing) {
            isShowing = false
            animateLayoutChanges()
        }
    }

    override fun isUIShowing(): Boolean = isShowing

    override fun onSingleTap() {
        onClickChange()
    }

    override fun onTouchDown() {
        if (isShowingEpisodeOverlay) toggleEpisodesOverlay(show = false)
    }

    @SuppressLint("SetTextI18n")
    override fun onSeekPreviewText(text: String?) {
        playerBinding?.playerTimeText?.apply {
            isVisible = text != null
            if (text != null) this.text = text
        }
    }

    override fun onHidePlayerUI() {
        hidePlayerUI()
    }

    override fun onGestureEnd(hadSwipe: Boolean, wasUiShowing: Boolean) {
        if (!player.getIsPlaying() && hadSwipe && wasUiShowing && !isShowing) {
            isShowing = true
            animateLayoutChanges()
        }
        autoHide()
    }

    override fun playerStatusChanged() {
        super.playerStatusChanged()
        scheduleMetadataVisibility()
    }

    override fun onHoldSpeedUp(show: Boolean) {
        if (show && isShowing) onClickChange()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        val gh = playerHostView?.gestureHelper ?: return
        val matrix = gh.zoomMatrix
        val animation = gh.matrixAnimation
        if ((animation == null || !animation.isRunning) && matrix != null) {
            playerView?.post {
                gh.applyZoomMatrix(matrix, true)
                playerHostView?.requestUpdateBrightnessOverlayOnNextLayout()
            }
        }
    }

    override fun resize(resize: PlayerResize, showToast: Boolean) {
        super.resize(resize, showToast)
        playerHostView?.requestUpdateBrightnessOverlayOnNextLayout()
    }

    private fun handleKeyDownEvent(keyCode: Int): Boolean? {
        when (keyCode) {
            KeyEvent.KEYCODE_FORWARD, KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                player.handleEvent(CSPlayerEvent.SeekForward)
            }

            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                player.handleEvent(CSPlayerEvent.SeekBack)
            }

            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_NUMPAD_2, KeyEvent.KEYCODE_CHANNEL_UP -> {
                player.handleEvent(CSPlayerEvent.NextEpisode)
            }

            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_NUMPAD_1, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                player.handleEvent(CSPlayerEvent.PrevEpisode)
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                player.handleEvent(CSPlayerEvent.Pause)
            }

            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_BUTTON_START -> {
                player.handleEvent(CSPlayerEvent.Play)
            }

            KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_NUMPAD_7, KeyEvent.KEYCODE_7 -> {
                toggleLock()
            }

            KeyEvent.KEYCODE_H -> {
                onClickChange()
            }

            KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_VOLUME_MUTE -> {
                player.handleEvent(CSPlayerEvent.ToggleMute)
            }

            KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_NUMPAD_9, KeyEvent.KEYCODE_9 -> {
                showMirrorsDialogue()
            }

            KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_NUMPAD_8, KeyEvent.KEYCODE_8 -> {
                val context = context
                if (subsProvidersIsActive && context != null) {
                    openOnlineSubPicker(context, null) {}
                }
            }

            KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_NUMPAD_3, KeyEvent.KEYCODE_3 -> {
                showSpeedDialog()
            }

            KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_NUMPAD_0, KeyEvent.KEYCODE_0 -> {
                nextResize()
            }

            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_NUMPAD_4, KeyEvent.KEYCODE_4 -> {
                skipOp()
            }

            KeyEvent.KEYCODE_V, KeyEvent.KEYCODE_NUMPAD_5, KeyEvent.KEYCODE_5 -> {
                player.handleEvent(CSPlayerEvent.SkipCurrentChapter)
            }

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_P, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                player.handleEvent(CSPlayerEvent.PlayPauseToggle)
            }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (isShowing || isDialogOpen()) {
                    return null
                }
                if (timestampShowState) {
                    player.handleEvent(CSPlayerEvent.SkipCurrentChapter)
                } else if (!isLocked) {
                    player.handleEvent(CSPlayerEvent.PlayPauseToggle)
                }
                onClickChange()
            }

            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isShowing || isShowingEpisodeOverlay) {
                    return null
                }
                onClickChange()
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!isShowing && !isLocked && !isShowingEpisodeOverlay) {
                    player.seekTime(-androidTVInterfaceOffSeekTime)
                    return true
                } else if (playerBinding?.playerPausePlay?.isFocused == true) {
                    player.seekTime(-androidTVInterfaceOnSeekTime)
                    return true
                } else {
                    return null
                }
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!isShowing && !isLocked && !isShowingEpisodeOverlay) {
                    player.seekTime(androidTVInterfaceOffSeekTime)
                } else if (playerBinding?.playerPausePlay?.isFocused == true) {
                    player.seekTime(androidTVInterfaceOnSeekTime)
                } else {
                    return null
                }
            }

            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (playerHostView?.handleVolumeKey(keyCode) != true) {
                    return null
                }
            }

            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS -> {
                if (isLocked || !isThereEpisodes()) {
                    return null
                }
                toggleEpisodesOverlay(true)
            }

            else -> return null
        }
        return true
    }

    private fun handleKeyEvent(event: KeyEvent, hasNavigated: Boolean): Boolean {
        if (hasNavigated) {
            autoHide()
            return false
        }
        val keyCode = event.keyCode

        if (event.action == KeyEvent.ACTION_DOWN) {
            val value = handleKeyDownEvent(keyCode)
            if (value != null) {
                return value
            }
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
            KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP_LEFT,
            KeyEvent.KEYCODE_DPAD_UP_RIGHT -> {
                if (!isShowing) {
                    return true
                } else {
                    autoHide()
                }
            }
        }

        return false
    }

    protected fun uiReset() {
        metadataVisibilityToken++
        playerBinding?.playerMetadataScrim?.let {
            it.animate().cancel()
            it.alpha = 0f
            it.isVisible = false
        }
        isShowing = false
        toggleEpisodesOverlay(false)
        playerBinding?.apply {
            playerSkipEpisode.isVisible = false
            playerGoForwardRoot.isVisible = false
            playerTracksBtt.isVisible = false
            playerSkipOp.isVisible = false
            shadowOverlay.isVisible = false
        }
        updateLockUI()
        updateUIVisibility()
        animateLayoutChanges()
        playerHostView?.gestureHelper?.resetFastForwardText()
        playerHostView?.gestureHelper?.resetRewindText()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(SUBTITLE_DELAY_BUNDLE_KEY, subtitleDelay)
        super.onSaveInstanceState(outState)
    }

    override fun onBindingCreated(binding: FragmentPlayerBinding, savedInstanceState: Bundle?) {
        playerBinding =
            PlayerCustomLayoutBinding.bind(binding.root.findViewById(R.id.player_holder))

        super.onBindingCreated(binding, savedInstanceState)

        playerHostView?.isFullScreen = true
        playerHostView?.videoOutline = playerBinding?.videoOutline
        playerHostView?.requestUpdateBrightnessOverlayOnNextLayout()

        val view = binding.root
        setPlayBackSpeed(DataStoreHelper.playBackSpeed)
        savedInstanceState?.getLong(SUBTITLE_DELAY_BUNDLE_KEY)?.let {
            subtitleDelay = it
        }

        setupKeyEventListener()

        try {
            context?.let { ctx ->
                val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)

                androidTVInterfaceOffSeekTime =
                    settingsManager.getInt(
                        ctx.getString(R.string.android_tv_interface_off_seek_key),
                        10
                    )
                        .toLong() * 1000L
                androidTVInterfaceOnSeekTime =
                    settingsManager.getInt(
                        ctx.getString(R.string.android_tv_interface_on_seek_key),
                        10
                    )
                        .toLong() * 1000L

                playBackSpeedEnabled = settingsManager.getBoolean(
                    ctx.getString(R.string.playback_speed_enabled_key),
                    false
                )
                playBackCompressorEnabled = settingsManager.getBoolean(
                    ctx.getString(R.string.compressor_enabled_key),
                    false
                )
                playerRotateEnabled = settingsManager.getBoolean(
                    ctx.getString(R.string.rotate_video_key),
                    false
                )
                playerResizeEnabled =
                    settingsManager.getBoolean(
                        ctx.getString(R.string.player_resize_enabled_key),
                        true
                    )
                hideControlsNames = settingsManager.getBoolean(
                    ctx.getString(R.string.hide_player_control_names_key),
                    false
                )

                val profiles = QualityDataHelper.getProfiles()
                val type = if (ctx.isUsingMobileData())
                    QualityDataHelper.QualityProfileType.Data
                else QualityDataHelper.QualityProfileType.WiFi

                currentQualityProfile =
                    profiles.firstOrNull { it.types.contains(type) }?.id
                        ?: profiles.firstOrNull()?.id
                                ?: currentQualityProfile
            }
            playerBinding?.apply {
                playerSpeedBtt.isVisible = playBackSpeedEnabled
                playerCompressorBtt.isVisible = playBackCompressorEnabled
                if (playBackCompressorEnabled) {
                    restoreCompressorSettings()
                }
                playerResizeBtt.isVisible = playerResizeEnabled
                playerRotateBtt.isVisible =
                    if (isLayout(TV or EMULATOR)) false else playerRotateEnabled
                if (hideControlsNames) {
                    hideControlsNames()
                }
            }
        } catch (e: Exception) {
            logError(e)
        }

        playerBinding?.apply {
            if (isLayout(TV or EMULATOR)) {
                mapOf(
                    playerGoBack to playerGoBackText,
                    playerRestart to playerRestartText,
                    playerGoForward to playerGoForwardText,
                    downloadHeaderToggle to downloadHeaderToggleText,
                    playerEpisodesButton to playerEpisodesButtonText
                ).forEach { (button, text) ->
                    button.setOnFocusChangeListener { _, hasFocus ->
                        if (!hasFocus) {
                            text.isSelected = false
                            text.isVisible = false
                            return@setOnFocusChangeListener
                        }
                        if (button.id == R.id.player_episodes_button) {
                            toggleEpisodesOverlay(show = true)
                        } else {
                            toggleEpisodesOverlay(show = false)
                        }
                        text.isSelected = true
                        text.isVisible = true
                    }
                }
            }

            skipChapterButton.setOnClickListener {
                if (skipChapterButton.hasFocus()) {
                    playerPausePlay.requestFocus()
                }
                player.handleEvent(CSPlayerEvent.SkipCurrentChapter)
            }

            playerRotateBtt.setOnClickListener {
                autoHide()
                toggleRotate()
            }

            playerResizeBtt.setOnClickListener {
                autoHide()
                nextResize()
            }

            playerResizeBtt.setOnLongClickListener {
                showResizeDialog()
                true
            }

            playerSpeedBtt.setOnClickListener {
                autoHide()
                showSpeedDialog()
            }

            playerCompressorBtt.setOnClickListener {
                autoHide()
                showCompressorDialog()
            }

            playerSkipOp.setOnClickListener {
                autoHide()
                skipOp()
            }

            playerSkipEpisode.setOnClickListener {
                autoHide()
                player.handleEvent(CSPlayerEvent.NextEpisode)
            }

            playerGoForward.setOnClickListener {
                autoHide()
                player.handleEvent(CSPlayerEvent.NextEpisode)
            }

            playerRestart.setOnClickListener {
                autoHide()
                player.handleEvent(CSPlayerEvent.Restart)
            }

            playerLock.setOnClickListener {
                autoHide()
                toggleLock()
            }

            playerSubtitleOffsetBtt.setOnClickListener {
                showSubtitleOffsetDialog()
            }

            playerGoBack.setOnClickListener {
                activity?.popCurrentPage("FullScreenPlayer")
            }

            playerSourcesBtt.setOnClickListener {
                showMirrorsDialogue()
            }

            playerTracksBtt.setOnClickListener {
                showTracksDialogue()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                playerControlsScroll.setOnScrollChangeListener { _, _, _, _, _ ->
                    autoHide()
                }
            }

            exoProgress.registerPlayerView(playerView)

            @SuppressLint("ClickableViewAccessibility")
            exoProgress.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_MOVE -> {
                        playerHostView?.cancelAutoHide()
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_BUTTON_RELEASE -> {
                        autoHide()
                    }
                }
                return@setOnTouchListener false
            }
            playerEpisodesButton.setOnClickListener {
                toggleEpisodesOverlay(show = true)
            }
        }
        try {
            uiReset()
        } catch (e: Exception) {
            logError(e)
        }
    }

    private fun toggleRotate() {
        activity?.let {
            toggleOrientationWithSensor(it)
            rotatedManually = true
        }
    }

    private fun PlayerCustomLayoutBinding.hideControlsNames() {
        fun iterate(layout: LinearLayout) {
            layout.children.forEach {
                if (it is MaterialButton) {
                    it.textSize = 0f
                    it.iconPadding = 0
                    it.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    it.setPadding(0, 0, 0, 0)
                } else if (it is LinearLayout) {
                    iterate(it)
                }
            }
        }
        iterate(playerLockHolder.parent as LinearLayout)
    }

    override fun playerDimensionsLoaded(width: Int, height: Int) {
        if (isLayout(TV or EMULATOR)) return
        if (width <= 0 || height <= 0) return
        updateOrientation()
    }

    private fun toggleEpisodesOverlay(show: Boolean) {
        if (show && !isShowingEpisodeOverlay) {
            previousPlayStatus = player.getIsPlaying()
            player.handleEvent(CSPlayerEvent.Pause)
            showEpisodesOverlay()
            isShowingEpisodeOverlay = true
            animateEpisodesOverlay(true)
        } else if (isShowingEpisodeOverlay) {
            if (previousPlayStatus) player.handleEvent(CSPlayerEvent.Play)
            isShowingEpisodeOverlay = false
            animateEpisodesOverlay(false)
        }
    }

    private fun animateEpisodesOverlay(show: Boolean) {
        playerBinding?.playerEpisodeOverlay?.let { overlay ->
            overlay.animate().cancel()
            (overlay.parent as? ViewGroup)?.layoutTransition = null

            val offset = 50 * overlay.resources.displayMetrics.density

            overlay.translationX = if (show) offset else 0f
            playerBinding?.playerEpisodeOverlay?.isVisible = true

            overlay.animate()
                .translationX(if (show) 0f else offset)
                .alpha(if (show) 1f else 0f)
                .setDuration(300)
                .setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
                    if (!show) {
                        playerBinding?.playerEpisodeOverlay?.isGone = true
                    }
                }
                .start()
        }
    }
}
