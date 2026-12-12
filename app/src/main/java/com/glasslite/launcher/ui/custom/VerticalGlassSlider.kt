package com.glasslite.launcher.ui.custom

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent

/**
 * iOS-style vertical liquid glass pill slider for Brightness and Volume.
 * Draws an inset rounded frosted-white liquid fill rising from the bottom with zero allocations in onDraw().
 */
class VerticalGlassSlider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LiquidGlassView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val insetPx = 4.5f * density
    private val innerRadiusPx = 17f * density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = FILL_COLOR
    }
    private val fillRect = RectF()

    var progress: Float = 0.5f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var onProgressChanged: ((Float, Boolean) -> Unit)? = null

    init {
        setCornerRadiusDp(SLIDER_CORNER_RADIUS_DP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val usableH = (height - insetPx * 2f).coerceAtLeast(1f)
        val fillH = (usableH * progress).coerceAtLeast(innerRadiusPx * 1.2f)
        val top = (height - insetPx - fillH).coerceAtLeast(insetPx)
        fillRect.set(insetPx, top, width - insetPx, height - insetPx)
        canvas.drawRoundRect(fillRect, innerRadiusPx, innerRadiusPx, fillPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val h = height.coerceAtLeast(1).toFloat()
                val newProgress = (1f - (event.y / h)).coerceIn(0f, 1f)
                progress = newProgress
                onProgressChanged?.invoke(newProgress, true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onProgressChanged?.invoke(progress, false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val SLIDER_CORNER_RADIUS_DP = 22f
        private const val FILL_COLOR = 0xE6EDF6FA.toInt()
    }
}
