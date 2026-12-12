package com.glasslite.launcher.ui.home

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Telephony
import android.view.View
import android.widget.ImageView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Controls the 4-slot floating Liquid Glass dock at the bottom of the home screen.
 * Auto-detects Phone, WhatsApp/Messages, Browser, and Camera on first launch.
 */
class DockController(
    private val dockGlassView: LiquidGlassView,
    private val prefsManager: PrefsManager,
    private val repository: AppRepository,
    private val scope: CoroutineScope,
    private val onAppClick: (AppInfo) -> Unit,
    private val onAppLongClick: (View, AppInfo) -> Unit
) {
    private val slotViews: List<ImageView> = listOf(
        dockGlassView.findViewById(R.id.iv_dock_slot_1),
        dockGlassView.findViewById(R.id.iv_dock_slot_2),
        dockGlassView.findViewById(R.id.iv_dock_slot_3),
        dockGlassView.findViewById(R.id.iv_dock_slot_4)
    )

    private val slotJobs = arrayOfNulls<Job>(PrefsManager.MAX_DOCK_SLOTS)

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        dockGlassView.setCornerRadiusDp(DOCK_CORNER_RADIUS_DP)
        dockGlassView.setThemePreset(themePreset)
        dockGlassView.bindBlurEngine(blurEngine)
    }

    fun updateApps(installedApps: List<AppInfo>) {
        if (installedApps.isEmpty()) {
            slotViews.forEach { it.visibility = View.INVISIBLE }
            return
        }

        val byPackage = installedApps.associateBy { it.packageName }
        val savedPackages = prefsManager.dockApps
        val resolved = mutableListOf<AppInfo>()

        if (savedPackages.isNotEmpty()) {
            for (pkg in savedPackages) {
                val app = byPackage[pkg]
                if (app != null && resolved.none { it.packageName == app.packageName }) {
                    resolved.add(app)
                }
            }
        }

        if (resolved.isEmpty()) {
            resolved.addAll(detectDefaultDockApps(installedApps, byPackage))
            if (resolved.isNotEmpty()) {
                prefsManager.dockApps = resolved.map { it.packageName }
            }
        }

        bindSlots(resolved)
    }

    private fun bindSlots(apps: List<AppInfo>) {
        for (index in slotViews.indices) {
            slotJobs[index]?.cancel()
            val view = slotViews[index]
            val app = apps.getOrNull(index)

            if (app == null) {
                view.visibility = View.INVISIBLE
                view.setImageDrawable(null)
                view.setOnClickListener(null)
                view.setOnLongClickListener(null)
                continue
            }

            view.visibility = View.VISIBLE
            view.contentDescription = app.label
            view.setOnClickListener { onAppClick(app) }
            view.setOnLongClickListener {
                onAppLongClick(it, app)
                true
            }

            val cached = repository.getCachedIcon(app.componentKey)
            if (cached != null) {
                view.setImageBitmap(cached)
            } else {
                view.setImageDrawable(null)
                slotJobs[index] = scope.launch {
                    val bitmap = repository.loadIcon(app)
                    view.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun detectDefaultDockApps(
        installedApps: List<AppInfo>,
        byPackage: Map<String, AppInfo>
    ): List<AppInfo> {
        val selected = mutableListOf<AppInfo>()
        fun addUnique(app: AppInfo?) {
            if (app != null && selected.none { it.packageName == app.packageName }) {
                selected.add(app)
            }
        }

        // 1. Phone / Dialer
        val dialerPkg = resolveDefaultPackage(Intent(Intent.ACTION_DIAL))
        addUnique(
            byPackage[dialerPkg]
                ?: findFirstMatching(installedApps, listOf("dialer", "telecom", "phone"))
        )

        // 2. WhatsApp / Messages
        val defaultSmsPkg = try {
            Telephony.Sms.getDefaultSmsPackage(dockGlassView.context)
        } catch (_: Throwable) {
            null
        }
        addUnique(
            byPackage["com.whatsapp"]
                ?: byPackage["com.whatsapp.w4b"]
                ?: byPackage[defaultSmsPkg]
                ?: findFirstMatching(installedApps, listOf("messaging", "mms", "sms", "messages"))
        )

        // 3. Browser
        val browserPkg = resolveDefaultPackage(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        )
        addUnique(
            byPackage[browserPkg]
                ?: byPackage["com.android.chrome"]
                ?: findFirstMatching(installedApps, listOf("chrome", "browser", "firefox", "opera", "brave"))
        )

        // 4. Camera
        val cameraPkg = resolveDefaultPackage(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        addUnique(
            byPackage[cameraPkg]
                ?: findFirstMatching(installedApps, listOf("camera"))
        )

        // Fill any remaining slot up to 4 with available installed apps
        for (app in installedApps) {
            if (selected.size >= PrefsManager.MAX_DOCK_SLOTS) break
            addUnique(app)
        }

        return selected.take(PrefsManager.MAX_DOCK_SLOTS)
    }

    private fun resolveDefaultPackage(intent: Intent): String? {
        val pm = dockGlassView.context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        val pkg = info?.activityInfo?.packageName
        return pkg?.takeUnless { it == "android" }
    }

    private fun findFirstMatching(apps: List<AppInfo>, keywords: List<String>): AppInfo? {
        return apps.firstOrNull { app ->
            val pkg = app.packageName.lowercase()
            val label = app.label.lowercase()
            keywords.any { kw -> pkg.contains(kw) || label.contains(kw) }
        }
    }

    companion object {
        private const val DOCK_CORNER_RADIUS_DP = 24f
    }
}
