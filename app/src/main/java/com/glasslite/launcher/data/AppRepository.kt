package com.glasslite.launcher.data

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.os.Build
import com.glasslite.launcher.data.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class AppRepository(
    context: Context,
    private val prefsManager: PrefsManager,
    private val iconCacheManager: IconCacheManager = IconCacheManager(context)
) {
    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    suspend fun loadInstalledApps(includeHidden: Boolean = false): List<AppInfo> =
        withContext(Dispatchers.IO) {
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }

            val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    mainIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(mainIntent, 0)
            }

            val hiddenSet = prefsManager.hiddenApps
            val pinnedSet = prefsManager.dockApps.toSet()
            val selfPackage = appContext.packageName

            resolved.asSequence()
                .mapNotNull { info ->
                    val activityInfo = info.activityInfo ?: return@mapNotNull null
                    val pkg = activityInfo.packageName ?: return@mapNotNull null
                    if (pkg == selfPackage) return@mapNotNull null

                    val isHidden = hiddenSet.contains(pkg)
                    if (!includeHidden && isHidden) return@mapNotNull null

                    val label = info.loadLabel(packageManager)?.toString()?.trim()
                        .takeUnless { it.isNullOrEmpty() }
                        ?: pkg

                    AppInfo(
                        label = label,
                        packageName = pkg,
                        activityName = activityInfo.name,
                        isHidden = isHidden,
                        isPinned = pinnedSet.contains(pkg)
                    )
                }
                .distinctBy { it.componentKey }
                .sortedBy { it.label.lowercase(Locale.getDefault()) }
                .toList()
        }

    fun getCachedIcon(componentKey: String): Bitmap? =
        iconCacheManager.getMemoryCachedIcon(componentKey)

    suspend fun loadIcon(app: AppInfo): Bitmap? = iconCacheManager.loadIcon(app)

    suspend fun invalidatePackageIcon(packageName: String) {
        iconCacheManager.invalidatePackage(packageName)
    }

    fun clearMemoryCache() {
        iconCacheManager.clearMemoryCache()
    }

    suspend fun clearAllIconCache() {
        iconCacheManager.clearAllCache()
    }

    fun launchApp(app: AppInfo): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        return try {
            appContext.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
