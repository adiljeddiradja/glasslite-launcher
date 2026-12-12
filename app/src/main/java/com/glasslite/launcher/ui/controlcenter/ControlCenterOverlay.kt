package com.glasslite.launcher.ui.controlcenter

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.glasslite.launcher.R
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView
import com.glasslite.launcher.ui.custom.VerticalGlassSlider
import com.glasslite.launcher.ui.settings.SettingsActivity
import java.util.Locale
import kotlin.math.roundToInt

/**
 * iOS Liquid Glass Control Center overlay matching docs/uiux/image copy.png:
 * - Header "Control Center" + [X] close button
 * - 2x2 glowing Connectivity panel (Airplane, Cellular, Wi-Fi, Bluetooth)
 * - 2 tall vertical glass sliders (Brightness & Media Volume)
 * - Flashlight, Silent Mode, wide "GlassLite Settings" pill
 * - Media player (Prev/Play-Pause/Next), Camera, Screen Record, and live RAM badge
 */
class ControlCenterOverlay(
    private val activity: Activity,
    private val rootView: View,
    private val homeWorkspace: View,
    private val prefsManager: PrefsManager
) {
    private val backdropBlurImage: ImageView = rootView.findViewById(R.id.iv_cc_backdrop_blur)
    private val contentContainer: View = rootView.findViewById(R.id.control_center_content)
    private val btnClose: View = rootView.findViewById(R.id.btn_cc_close)

    private val connectivityTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_connectivity)
    private val brightnessSlider: VerticalGlassSlider = rootView.findViewById(R.id.slider_cc_brightness)
    private val volumeSlider: VerticalGlassSlider = rootView.findViewById(R.id.slider_cc_volume)
    private val flashlightTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_flashlight)
    private val ringerTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_ringer)
    private val settingsTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_settings)
    private val mediaTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_media)
    private val cameraTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_camera)
    private val screenRecordTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_screen_record)
    private val ramBadgeGlass: LiquidGlassView = rootView.findViewById(R.id.cc_badge_ram)

    private val ivFlashlight: ImageView = rootView.findViewById(R.id.iv_cc_flashlight)
    private val tvFlashlight: TextView = rootView.findViewById(R.id.tv_cc_flashlight)
    private val ivRinger: ImageView = rootView.findViewById(R.id.iv_cc_ringer)
    private val tvRinger: TextView = rootView.findViewById(R.id.tv_cc_ringer)
    private val btnMediaPlayPause: ImageView = rootView.findViewById(R.id.btn_cc_media_play_pause)
    private val tvRamBadge: TextView = rootView.findViewById(R.id.tv_cc_ram_badge)
    private val dismissArea: View = rootView.findViewById(R.id.cc_dismiss_area)

    private val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val activityManager =
        activity.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val memoryInfo = ActivityManager.MemoryInfo()
    private val interpolator = DecelerateInterpolator()

    private val glassTiles: List<LiquidGlassView> = listOf(
        connectivityTile,
        brightnessSlider,
        volumeSlider,
        flashlightTile,
        ringerTile,
        settingsTile,
        mediaTile,
        cameraTile,
        screenRecordTile,
        ramBadgeGlass
    )

    private var boundBlurEngine: WallpaperBlurEngine? = null
    private var isTorchOn = false
    private var promptedBrightnessPermission = false

    var isOpen: Boolean = false
        private set

    init {
        for (tile in glassTiles) {
            tile.applyControlCenterStyle()
        }
        btnClose.setOnClickListener { close() }
        setupConnectivityActions()
        setupSliders()
        setupQuickToggles()
        setupMediaControls()
        setupDismissGestures()
    }

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        boundBlurEngine = blurEngine
        updateBackdropBlur()
        for (tile in glassTiles) {
            tile.setThemePreset(themePreset)
            tile.bindBlurEngine(blurEngine)
            tile.applyControlCenterStyle()
        }
    }

    private fun updateBackdropBlur() {
        val bmp = boundBlurEngine?.cachedBlurredWallpaper?.takeUnless { it.isRecycled }
        backdropBlurImage.setImageBitmap(bmp)
    }

    fun applyInsets(top: Int, bottom: Int, left: Int, right: Int) {
        val density = rootView.resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padTop = (14 * density).toInt() + top
        val padBottom = (16 * density).toInt() + bottom
        contentContainer.setPadding(padH + left, padTop, padH + right, padBottom)
    }

    fun open() {
        if (isOpen) return
        isOpen = true
        promptedBrightnessPermission = false
        updateBackdropBlur()
        syncSystemStates()

        rootView.animate().cancel()
        contentContainer.animate().cancel()
        homeWorkspace.animate().cancel()
        rootView.visibility = View.VISIBLE

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 1f
            contentContainer.translationY = 0f
            homeWorkspace.alpha = 0f
            invalidateTiles()
            return
        }

        val startOffset = -(rootView.height.takeIf { it > 0 } ?: 800) * 0.14f
        rootView.alpha = 0f
        contentContainer.translationY = startOffset
        homeWorkspace.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        rootView.animate()
            .alpha(1f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        contentContainer.animate()
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction { invalidateTiles() }
            .start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false

        rootView.animate().cancel()
        contentContainer.animate().cancel()
        homeWorkspace.animate().cancel()

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 0f
            contentContainer.translationY = 0f
            homeWorkspace.alpha = 1f
            rootView.visibility = View.GONE
            return
        }

        val endOffset = -(rootView.height.takeIf { it > 0 } ?: 800) * 0.12f
        homeWorkspace.animate()
            .alpha(1f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        rootView.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        contentContainer.animate()
            .translationY(endOffset)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                if (!isOpen) {
                    rootView.visibility = View.GONE
                    contentContainer.translationY = 0f
                }
            }
            .start()
    }

    private fun setupConnectivityActions() {
        rootView.findViewById<View>(R.id.btn_cc_wifi).setOnClickListener {
            close()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                safeStartActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) {
                    safeStartActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                }
            } else {
                safeStartActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        }

        rootView.findViewById<View>(R.id.btn_cc_bluetooth).setOnClickListener {
            close()
            safeStartActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        rootView.findViewById<View>(R.id.btn_cc_mobile_data).setOnClickListener {
            close()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                safeStartActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) {
                    safeStartActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
                }
            } else {
                safeStartActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
            }
        }

        rootView.findViewById<View>(R.id.btn_cc_airplane).setOnClickListener {
            close()
            safeStartActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
        }
    }

    private fun setupSliders() {
        brightnessSlider.onProgressChanged = { progress, _ ->
            applyBrightness(progress)
        }

        volumeSlider.onProgressChanged = { progress, _ ->
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val targetVol = (progress * maxVol).roundToInt().coerceIn(0, maxVol)
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
            } catch (_: SecurityException) {
                // Ignore if device restricts volume modification.
            }
        }
    }

    private fun setupQuickToggles() {
        flashlightTile.setOnClickListener { toggleFlashlight() }
        ringerTile.setOnClickListener { cycleRingerMode() }

        settingsTile.setOnClickListener {
            close()
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        }

        cameraTile.setOnClickListener {
            close()
            safeStartActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) {
                safeStartActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            }
        }

        screenRecordTile.setOnClickListener {
            close()
            // Open system screen-cast / display quick settings where Realme UI hosts screen recording.
            safeStartActivity(Intent(Settings.ACTION_CAST_SETTINGS)) {
                safeStartActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            }
        }
    }

    private fun setupMediaControls() {
        rootView.findViewById<View>(R.id.btn_cc_media_prev).setOnClickListener {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        btnMediaPlayPause.setOnClickListener {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            btnMediaPlayPause.postDelayed({ updateMediaPlayIcon() }, 120L)
        }
        rootView.findViewById<View>(R.id.btn_cc_media_next).setOnClickListener {
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        try {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        } catch (_: Throwable) {
            // Ignore if no active media session accepts key events.
        }
    }

    private fun updateMediaPlayIcon() {
        btnMediaPlayPause.setImageResource(
            if (audioManager.isMusicActive) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDismissGestures() {
        val density = rootView.resources.displayMetrics.density
        val minSwipeUpPx = 48f * density

        val dismissDetector = GestureDetector(
            activity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    close()
                    return true
                }

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    val startY = e1?.y ?: return false
                    if ((startY - e2.y) > minSwipeUpPx && velocityY < -400f * density) {
                        close()
                        return true
                    }
                    return false
                }
            }
        )

        dismissArea.setOnTouchListener { _, event ->
            dismissDetector.onTouchEvent(event)
            true
        }
    }

    private fun syncSystemStates() {
        val currentBrightness = try {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Throwable) {
            128
        }
        brightnessSlider.progress = (currentBrightness / 255f).coerceIn(0f, 1f)

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeSlider.progress = (curVol.toFloat() / maxVol).coerceIn(0f, 1f)

        activityManager.getMemoryInfo(memoryInfo)
        val freeGb = memoryInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        tvRamBadge.text = activity.getString(
            R.string.cc_ram_badge,
            String.format(Locale.getDefault(), "%.1f GB", freeGb)
        )

        updateRingerUi()
        updateFlashlightUi()
        updateMediaPlayIcon()
    }

    private fun applyBrightness(progress: Float) {
        if (!Settings.System.canWrite(activity)) {
            if (!promptedBrightnessPermission) {
                promptedBrightnessPermission = true
                Toast.makeText(activity, R.string.cc_brightness_permission, Toast.LENGTH_SHORT).show()
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${activity.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                safeStartActivity(intent)
            }
            return
        }

        val value = (progress * 255f).roundToInt().coerceIn(8, 255)
        try {
            Settings.System.putInt(
                activity.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                activity.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                value
            )
            val lp = activity.window.attributes
            lp.screenBrightness = (value / 255f).coerceIn(0.03f, 1f)
            activity.window.attributes = lp
        } catch (_: Throwable) {
            // Ignore write failures on restricted OEM builds.
        }
    }

    private fun toggleFlashlight() {
        val cameraId = findTorchCameraId()
        if (cameraId == null) {
            Toast.makeText(activity, R.string.cc_flashlight_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val nextState = !isTorchOn
        try {
            cameraManager.setTorchMode(cameraId, nextState)
            isTorchOn = nextState
            updateFlashlightUi()
        } catch (_: Throwable) {
            Toast.makeText(activity, R.string.cc_flashlight_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun findTorchCameraId(): String? {
        return try {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun updateFlashlightUi() {
        val activeColor = Color.parseColor("#FFFFD54F")
        ivFlashlight.setColorFilter(if (isTorchOn) activeColor else Color.WHITE)
        tvFlashlight.setText(if (isTorchOn) R.string.cc_on else R.string.cc_off)
    }

    private fun cycleRingerMode() {
        val nextMode = when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        try {
            audioManager.ringerMode = nextMode
        } catch (_: SecurityException) {
            try {
                audioManager.ringerMode = if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                    AudioManager.RINGER_MODE_VIBRATE
                } else {
                    AudioManager.RINGER_MODE_NORMAL
                }
            } catch (_: Throwable) {
                // Ignore if device restricts audio mode changes.
            }
        }
        updateRingerUi()
    }

    private fun updateRingerUi() {
        when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> {
                ivRinger.setColorFilter(Color.parseColor("#FF80CBC4"))
                tvRinger.setText(R.string.cc_ringer_vibrate)
            }
            AudioManager.RINGER_MODE_SILENT -> {
                ivRinger.setColorFilter(Color.parseColor("#FFFF8A80"))
                tvRinger.setText(R.string.cc_on)
            }
            else -> {
                ivRinger.setColorFilter(Color.WHITE)
                tvRinger.setText(R.string.cc_off)
            }
        }
    }

    private fun invalidateTiles() {
        for (tile in glassTiles) {
            tile.invalidate()
        }
    }

    private fun safeStartActivity(intent: Intent, fallback: (() -> Unit)? = null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (_: Throwable) {
            fallback?.invoke()
        }
    }

    private fun animationDurationMs(): Long {
        return if (prefsManager.instantMode) 0L else MAX_ANIM_DURATION_MS
    }

    companion object {
        private const val MAX_ANIM_DURATION_MS = 160L
    }
}
