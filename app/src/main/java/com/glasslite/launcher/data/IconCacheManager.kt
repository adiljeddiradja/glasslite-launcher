package com.glasslite.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.glasslite.launcher.data.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Two-tier icon cache optimized for low-RAM devices with eMMC 5.1 storage:
 * 1) RAM LruCache capped at 10% of max VM heap (checked first to avoid disk reads).
 * 2) Compressed PNG disk cache (max 96x96px), normalized to full-bleed iOS squares so
 *    IosIconView (13dp squircle clip) renders uniform iOS icons with zero circular edges.
 */
class IconCacheManager(context: Context) {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val diskCacheDir: File = File(appContext.cacheDir, DISK_CACHE_DIR_NAME)

    private val memoryCache: LruCache<String, Bitmap> = run {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxKb / 10).coerceAtLeast(1024)
        object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, bitmap: Bitmap): Int {
                return (bitmap.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    fun getMemoryCachedIcon(componentKey: String): Bitmap? {
        return memoryCache.get(componentKey)?.takeUnless { it.isRecycled }
    }

    suspend fun loadIcon(app: AppInfo): Bitmap? {
        getMemoryCachedIcon(app.componentKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            getMemoryCachedIcon(app.componentKey)?.let { return@withContext it }

            val diskFile = cacheFileFor(app.componentKey)
            if (diskFile.exists()) {
                val decoded = decodeDiskBitmap(diskFile)
                if (decoded != null) {
                    memoryCache.put(app.componentKey, decoded)
                    return@withContext decoded
                }
                diskFile.delete()
            }

            val drawable = loadDrawableFromPackageManager(app) ?: return@withContext null
            val bitmap = renderFullBleedSquareIcon(drawable, MAX_ICON_PX)
            memoryCache.put(app.componentKey, bitmap)
            writeDiskBitmap(diskFile, bitmap)
            bitmap
        }
    }

    suspend fun invalidatePackage(packageName: String) {
        val prefix = "$packageName/"
        val keysToRemove = memoryCache.snapshot().keys.filter { it.startsWith(prefix) }
        for (key in keysToRemove) {
            memoryCache.remove(key)
        }

        withContext(Dispatchers.IO) {
            val safePrefix = sanitizeKey(prefix)
            diskCacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith(safePrefix)) {
                    file.delete()
                }
            }
        }
    }

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    suspend fun clearAllCache() {
        memoryCache.evictAll()
        withContext(Dispatchers.IO) {
            diskCacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun loadDrawableFromPackageManager(app: AppInfo): Drawable? {
        return try {
            packageManager.getActivityIcon(ComponentName(app.packageName, app.activityName))
        } catch (_: PackageManager.NameNotFoundException) {
            try {
                packageManager.getApplicationIcon(app.packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }

    private fun decodeDiskBitmap(file: File): Bitmap? {
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeDiskBitmap(targetFile: File, bitmap: Bitmap) {
        try {
            if (!diskCacheDir.exists()) {
                diskCacheDir.mkdirs()
            }
            val tmpFile = File(diskCacheDir, "${targetFile.name}.tmp")
            FileOutputStream(tmpFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.delete()
            }
        } catch (_: Throwable) {
            // Disk cache is best-effort; RAM cache already holds the icon.
        }
    }

    private fun cacheFileFor(componentKey: String): File {
        return File(diskCacheDir, "${sanitizeKey(componentKey)}.png")
    }

    private fun sanitizeKey(key: String): String {
        val sb = StringBuilder(key.length)
        for (ch in key) {
            if (ch.isLetterOrDigit() || ch == '.' || ch == '_') {
                sb.append(ch)
            } else {
                sb.append('_')
            }
        }
        return sb.toString()
    }

    /**
     * Renders both AdaptiveIconDrawables and legacy round icons as full-bleed 96x96 squares
     * so every icon clips cleanly into a uniform 13dp iOS squircle.
     */
    private fun renderFullBleedSquareIcon(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is AdaptiveIconDrawable) {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(LEGACY_ICON_BG_COLOR)

            // Expand bounds by 14% to bypass the OEM circular mask while preserving the safe zone.
            val bleed = (sizePx * 0.14f).roundToInt()
            val left = -bleed
            val top = -bleed
            val right = sizePx + bleed
            val bottom = sizePx + bleed

            drawable.background?.let { bg ->
                bg.setBounds(left, top, right, bottom)
                bg.draw(canvas)
            }
            drawable.foreground?.let { fg ->
                fg.setBounds(left, top, right, bottom)
                fg.draw(canvas)
            }
            return bitmap
        }

        val raw = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val rawCanvas = Canvas(raw)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(rawCanvas)

        if (!hasTransparentCorners(raw)) {
            return raw
        }

        // Legacy circular/shaped icon: place on a soft light tile and scale up 1.12x to fill the squircle.
        val normalized = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(normalized)
        canvas.drawColor(LEGACY_ICON_BG_COLOR)

        val extra = ((sizePx * (LEGACY_SCALE_UP - 1f)) * 0.5f).roundToInt()
        val dst = Rect(-extra, -extra, sizePx + extra, sizePx + extra)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(raw, null, dst, paint)
        raw.recycle()
        return normalized
    }

    private fun hasTransparentCorners(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 10 || h < 10) return false
        val inset = 4
        val corners = intArrayOf(
            bitmap.getPixel(inset, inset),
            bitmap.getPixel(w - 1 - inset, inset),
            bitmap.getPixel(inset, h - 1 - inset),
            bitmap.getPixel(w - 1 - inset, h - 1 - inset)
        )
        return corners.any { Color.alpha(it) < 200 }
    }

    companion object {
        private const val DISK_CACHE_DIR_NAME = "app_icons_v2"
        private const val MAX_ICON_PX = 96
        private const val PNG_QUALITY = 90
        private const val LEGACY_SCALE_UP = 1.12f
        private const val LEGACY_ICON_BG_COLOR = 0xFFF3F5F9.toInt()
    }
}
