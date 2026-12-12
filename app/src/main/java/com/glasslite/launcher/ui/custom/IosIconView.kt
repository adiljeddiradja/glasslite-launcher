package com.glasslite.launcher.ui.custom

import android.content.Context
import android.graphics.Outline
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import androidx.appcompat.widget.AppCompatImageView

/**
 * Masks any app icon into an iOS-style rounded-square / squircle (~22.5% corner radius)
 * with a subtle floating drop shadow.
 */
class IosIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    init {
        scaleType = ScaleType.CENTER_CROP
        elevation = 4f * resources.displayMetrics.density
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val radius = minOf(view.width, view.height) * SQUIRCLE_RADIUS_RATIO
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
    }

    companion object {
        private const val SQUIRCLE_RADIUS_RATIO = 0.225f
    }
}
