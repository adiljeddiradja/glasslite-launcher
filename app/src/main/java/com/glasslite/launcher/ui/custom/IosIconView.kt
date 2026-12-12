package com.glasslite.launcher.ui.custom

import android.content.Context
import android.graphics.Outline
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import androidx.appcompat.widget.AppCompatImageView

/**
 * Masks any app icon into an iOS squircle (14dp radius at 54dp size, ~26% proportional for smaller icons)
 * with a subtle floating drop shadow.
 */
class IosIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    init {
        val density = resources.displayMetrics.density
        val maxRadiusPx = TARGET_RADIUS_DP * density
        scaleType = ScaleType.CENTER_CROP
        elevation = 4f * density
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val proportional = minOf(view.width, view.height) * SQUIRCLE_RADIUS_RATIO
                val radius = minOf(maxRadiusPx, proportional)
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
    }

    companion object {
        private const val TARGET_RADIUS_DP = 14f
        private const val SQUIRCLE_RADIUS_RATIO = 0.26f
    }
}
