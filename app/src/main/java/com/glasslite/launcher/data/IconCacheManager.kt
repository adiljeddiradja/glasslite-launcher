package com.glasslite.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.glasslite.launcher.data.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Two-tier icon cache optimized for low-RAM devices with eMMC 5.1 storage:
 * 1) RAM LruCache capped at 10% of max VM heap (checked first to avoid disk reads).
 * 2) Compressed PNG disk cache (max 96x96px) to avoid repeated PackageManager decoding.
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
            // Re-check RAM after switching dispatcher in case another coroutine populated it.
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
            val bitmap = drawableToBoundedBitmap(drawable, MAX_ICON_PX)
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

    private fun drawableToBoundedBitmap(drawable: Drawable, maxPx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            if (src.width <= maxPx && src.height <= maxPx) {
                return src
            }
            val scale = minOf(maxPx.toFloat() / src.width, maxPx.toFloat() / src.height)
            val targetW = (src.width * scale).toInt().coerceAtLeast(1)
            val targetH = (src.height * scale).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(src, targetW, targetH, true)
        }

        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxPx
        val scale = minOf(1f, maxPx.toFloat() / maxOf(intrinsicW, intrinsicH))
        val width = (intrinsicW * scale).toInt().coerceAtLeast(1)
        val height = (intrinsicH * scale).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        private const val DISK_CACHE_DIR_NAME = "app_icons"
        private const val MAX_ICON_PX = 96
        private const val PNG_QUALITY = 90
    }
}
