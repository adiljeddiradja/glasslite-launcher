package com.glasslite.launcher.engine

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt

/**
 * Extracts and caches a 1/8-scale StackBlurred wallpaper bitmap off the UI thread.
 * Falls back cleanly to Frosted Glass Tint on Android 13+ when wallpaper read is restricted.
 */
class WallpaperBlurEngine(
    context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val wallpaperManager = WallpaperManager.getInstance(appContext)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    var cachedBlurredWallpaper: Bitmap? = null
        private set

    @Volatile
    var isFallbackMode: Boolean = false
        private set

    var screenWidthPx: Int = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        private set
    var screenHeightPx: Int = appContext.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        private set

    private var refreshJob: Job? = null
    private var receiverRegistered = false

    @Suppress("DEPRECATION")
    private val wallpaperReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_WALLPAPER_CHANGED) {
                refresh()
            }
        }
    }

    @Suppress("DEPRECATION")
    fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_WALLPAPER_CHANGED)
        ContextCompat.registerReceiver(
            appContext,
            wallpaperReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
    }

    fun unregister() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(wallpaperReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
        receiverRegistered = false
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun updateScreenSize(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            screenWidthPx = widthPx
            screenHeightPx = heightPx
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val result = withContext(Dispatchers.Default) {
                extractAndBlurWallpaper()
            }
            cachedBlurredWallpaper = result
            isFallbackMode = result == null
            notifyListeners()
        }
    }

    fun clearCache() {
        cachedBlurredWallpaper = null
    }

    @SuppressLint("MissingPermission")
    private fun extractAndBlurWallpaper(): Bitmap? {
        val drawable: Drawable = try {
            wallpaperManager.drawable ?: return null
        } catch (_: SecurityException) {
            // Android 13+ blocks wallpaper bitmap reads without storage permission: use Frosted Glass Tint fallback.
            return null
        } catch (_: Throwable) {
            return null
        }

        val targetW = (screenWidthPx / DOWNSCALE_FACTOR).coerceAtLeast(1)
        val targetH = (screenHeightPx / DOWNSCALE_FACTOR).coerceAtLeast(1)

        val downscaled = try {
            renderCenterCropped(drawable, targetW, targetH)
        } catch (_: Throwable) {
            return null
        }

        return try {
            val blurred = FastStackBlur.blur(downscaled, BLUR_RADIUS)
            if (blurred !== downscaled) {
                downscaled.recycle()
            }
            blurred
        } catch (_: Throwable) {
            downscaled.recycle()
            null
        }
    }

    private fun renderCenterCropped(drawable: Drawable, targetW: Int, targetH: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val intrinsicW = drawable.intrinsicWidth
        val intrinsicH = drawable.intrinsicHeight
        if (intrinsicW > 0 && intrinsicH > 0) {
            val scale = maxOf(targetW.toFloat() / intrinsicW, targetH.toFloat() / intrinsicH)
            val scaledW = (intrinsicW * scale).roundToInt()
            val scaledH = (intrinsicH * scale).roundToInt()
            val left = (targetW - scaledW) / 2
            val top = (targetH - scaledH) / 2
            drawable.setBounds(left, top, left + scaledW, top + scaledH)
        } else {
            drawable.setBounds(0, 0, targetW, targetH)
        }

        drawable.draw(canvas)
        return bitmap
    }

    private fun notifyListeners() {
        for (listener in listeners) {
            listener.invoke()
        }
    }

    companion object {
        private const val DOWNSCALE_FACTOR = 8
        private const val BLUR_RADIUS = 14
    }
}
