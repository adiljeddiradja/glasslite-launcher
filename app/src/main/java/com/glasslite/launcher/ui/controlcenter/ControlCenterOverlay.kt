package com.glasslite.launcher.ui.controlcenter

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.view.GestureDetector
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
import kotlin.math.roundToInt

/**
 * iOS Liquid Glass Control Center overlay:
 * - 2x2 Connectivity panel (Wi-Fi, Bluetooth, Mobile Data, Airplane Mode)
 * - Vertical glass sliders for Brightness and Media Volume
 * - Quick Toggles (Flashlight torch, Ringer mode, Camera, GlassLite Settings)
 */
class ControlCenterOverlay(
    private val activity: Activity,
    private val rootView: View,
    private val prefsManager: PrefsManager
) {
    private val contentContainer: View = rootView.findViewById(R.id.control_center_content)
    private val connectivityTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_connectivity)
    private val brightnessSlider: VerticalGlassSlider = rootView.findViewById(R.id.slider_cc_brightness)
    private val volumeSlider: VerticalGlassSlider = rootView.findViewById(R.id.slider_cc_volume)
    private val flashlightTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_flashlight)
    private val ringerTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_ringer)
    private val cameraTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_camera)
    private val settingsTile: LiquidGlassView = rootView.findViewById(R.id.cc_tile_settings)

    private val ivFlashlight: ImageView = rootView.findViewById(R.id.iv_cc_flashlight)
    private val tvFlashlight: TextView = rootView.findViewById(R.id.tv_cc_flashlight)
    private val ivRinger: ImageView = rootView.findViewById(R.id.iv_cc_ringer)
    private val tvRinger: TextView = rootView.findViewById(R.id.tv_cc_ringer)
    private val dismissArea: View = rootView.findViewById(R.id.cc_dismiss_area)

    private val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val interpolator = DecelerateInterpolator()

    private val glassTiles: List<LiquidGlassView> = listOf(
        connectivityTile,
        brightnessSlider,
        volumeSlider,
        flashlightTile,
        ringerTile,
        cameraTile,
        settingsTile
    )

    private var isTorchOn = false
    private var promptedBrightnessPermission = false

    var isOpen: Boolean = false
        private set

    init {
        setupConnectivityActions()
        setupSliders()
        setupQuickToggles()
        setupDismissGestures()
    }

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        for (tile in glassTiles) {
            tile.setThemePreset(themePreset)
            tile.bindBlurEngine(blurEngine)
        }
    }

    fun applyInsets(top: Int, bottom: Int, left: Int, right: Int) {
        val density = rootView.resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padTop = (16 * density).toInt() + top
        val padBottom = (20 * density).toInt() + bottom
        contentContainer.setPadding(padH + left, padTop, padH + right, padBottom)
    }

    fun open() {
        if (isOpen) return
        isOpen = true
        promptedBrightnessPermission = false
        syncSystemStates()

        rootView.animate().cancel()
        rootView.visibility = View.VISIBLE

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 1f
            contentContainer.translationY = 0f
            invalidateTiles()
            return
        }

        val startOffset = -(rootView.height.takeIf { it > 0 } ?: 800) * 0.14f
        rootView.alpha = 0f
        contentContainer.translationY = startOffset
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

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 0f
            contentContainer.translationY = 0f
            rootView.visibility = View.GONE
            return
        }

        val endOffset = -(rootView.height.takeIf { it > 0 } ?: 800) * 0.12f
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

        cameraTile.setOnClickListener {
            close()
            safeStartActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) {
                safeStartActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            }
        }

        settingsTile.setOnClickListener {
            close()
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        }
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
        // Brightness
        val currentBrightness = try {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Throwable) {
            128
        }
        brightnessSlider.progress = (currentBrightness / 255f).coerceIn(0f, 1f)

        // Volume
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeSlider.progress = (curVol.toFloat() / maxVol).coerceIn(0f, 1f)

        // Ringer & Flashlight UI
        updateRingerUi()
        updateFlashlightUi()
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
        val inactiveColor = Color.WHITE
        ivFlashlight.setColorFilter(if (isTorchOn) activeColor else inactiveColor)
        tvFlashlight.setText(if (isTorchOn) R.string.cc_on else R.string.cc_flashlight)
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
            // Android requires DND access for RINGER_MODE_SILENT; fall back to Normal/Vibrate toggle.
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
                tvRinger.setText(R.string.cc_ringer_silent)
            }
            else -> {
                ivRinger.setColorFilter(Color.WHITE)
                tvRinger.setText(R.string.cc_ringer_normal)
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
