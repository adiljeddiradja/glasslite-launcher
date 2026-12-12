package com.glasslite.launcher.ui.home

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView

/**
 * Liquid Glass long-press quick actions popup shared across Home Grid, Dock, and App Drawer.
 */
object QuickActionPopup {

    fun show(
        context: Context,
        anchor: View,
        app: AppInfo,
        prefsManager: PrefsManager,
        blurEngine: WallpaperBlurEngine,
        onAppsChanged: () -> Unit
    ): PopupWindow {
        val content = LayoutInflater.from(context)
            .inflate(R.layout.popup_quick_actions, null) as LiquidGlassView

        content.setThemePreset(prefsManager.theme)
        content.bindBlurEngine(blurEngine)

        val isPinnedHome = prefsManager.homePinnedApps.contains(app.packageName)
        val isPinnedDock = prefsManager.dockApps.contains(app.packageName)

        content.findViewById<TextView>(R.id.tv_popup_title).text = app.label

        val tvAppInfo = content.findViewById<TextView>(R.id.action_app_info)
        val tvPinHome = content.findViewById<TextView>(R.id.action_pin_home)
        val tvPinDock = content.findViewById<TextView>(R.id.action_pin_dock)
        val tvHide = content.findViewById<TextView>(R.id.action_hide_app)
        val tvUninstall = content.findViewById<TextView>(R.id.action_uninstall)

        tvPinHome.setText(if (isPinnedHome) R.string.action_unpin_home else R.string.action_pin_home)
        tvPinDock.setText(if (isPinnedDock) R.string.action_unpin_dock else R.string.action_pin_dock)

        val popup = PopupWindow(
            content,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = 12f * context.resources.displayMetrics.density
        }

        tvAppInfo.setOnClickListener {
            popup.dismiss()
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", app.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Throwable) {
                // Ignore if OEM blocks settings intent.
            }
        }

        tvPinHome.setOnClickListener {
            popup.dismiss()
            prefsManager.setAppPinnedToHome(app.packageName, !isPinnedHome)
            onAppsChanged()
        }

        tvPinDock.setOnClickListener {
            popup.dismiss()
            if (isPinnedDock) {
                prefsManager.removeAppFromDock(app.packageName)
            } else {
                prefsManager.pinAppToDock(app.packageName)
            }
            onAppsChanged()
        }

        tvHide.setOnClickListener {
            popup.dismiss()
            prefsManager.setAppHidden(app.packageName, true)
            onAppsChanged()
        }

        tvUninstall.setOnClickListener {
            popup.dismiss()
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.fromParts("package", app.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Throwable) {
                // Ignore if uninstall intent cannot be resolved.
            }
        }

        content.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        val metrics = context.resources.displayMetrics
        val marginPx = (12 * metrics.density).toInt()
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)

        val popupW = content.measuredWidth
        val popupH = content.measuredHeight
        val x = (loc[0] + (anchor.width - popupW) / 2)
            .coerceIn(marginPx, (metrics.widthPixels - popupW - marginPx).coerceAtLeast(marginPx))

        val preferredY = loc[1] - popupH - marginPx
        val y = if (preferredY >= marginPx) {
            preferredY
        } else {
            (loc[1] + anchor.height + marginPx)
                .coerceAtMost((metrics.heightPixels - popupH - marginPx).coerceAtLeast(marginPx))
        }

        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        return popup
    }
}
