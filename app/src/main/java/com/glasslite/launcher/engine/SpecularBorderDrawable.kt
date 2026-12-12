package com.glasslite.launcher.engine

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Diagonal specular glass rim stroke (1.2dp) from top-left to bottom-right.
 */
class SpecularBorderDrawable(
    strokeWidthPx: Float,
    private var cornerRadiusPx: Float
) : Drawable() {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
    }

    private var gradientColors: IntArray = GRADIENT_COLORS
    private val drawRect = RectF()

    fun setCornerRadius(radiusPx: Float) {
        if (cornerRadiusPx != radiusPx) {
            cornerRadiusPx = radiusPx
            invalidateSelf()
        }
    }

    fun setStrokeStyle(strokeWidthPx: Float, colors: IntArray) {
        strokePaint.strokeWidth = strokeWidthPx
        gradientColors = colors
        if (!bounds.isEmpty) {
            onBoundsChange(bounds)
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val halfStroke = strokePaint.strokeWidth * 0.5f
        drawRect.set(
            bounds.left + halfStroke,
            bounds.top + halfStroke,
            bounds.right - halfStroke,
            bounds.bottom - halfStroke
        )

        if (bounds.width() > 0 && bounds.height() > 0) {
            strokePaint.shader = LinearGradient(
                drawRect.left,
                drawRect.top,
                drawRect.right,
                drawRect.bottom,
                gradientColors,
                GRADIENT_STOPS,
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        if (drawRect.isEmpty) return
        val insetRadius = (cornerRadiusPx - strokePaint.strokeWidth * 0.5f).coerceAtLeast(0f)
        canvas.drawRoundRect(drawRect, insetRadius, insetRadius, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        strokePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android Drawable API", ReplaceWith("PixelFormat.TRANSLUCENT"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        val GRADIENT_COLORS = intArrayOf(
            0x8CFFFFFF.toInt(),
            0x1AFFFFFF,
            0x4DFFFFFF
        )
        val CONTROL_CENTER_GRADIENT_COLORS = intArrayOf(
            0x66FFFFFF,
            0x14FFFFFF,
            0x40FFFFFF
        )
        private val GRADIENT_STOPS = floatArrayOf(0f, 0.5f, 1f)
    }
}
