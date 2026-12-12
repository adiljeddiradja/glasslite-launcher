package com.glasslite.launcher.ui.custom

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.glasslite.launcher.R
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.engine.SpecularBorderDrawable
import com.glasslite.launcher.engine.WallpaperBlurEngine
import kotlin.math.roundToInt

/**
 * 3-layer Liquid Glass container:
 * 1) Static cropped blurred wallpaper
 * 2) Theme-aware translucent tint (with safe Android 13+ fallback)
 * 3) Diagonal specular rim border (1.2dp)
 */
open class LiquidGlassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private var cornerRadiusPx: Float = DEFAULT_CORNER_RADIUS_DP * density
    private var themePreset: String = PrefsManager.THEME_DARK_AMBIENT
    private var customTintColor: Int? = null

    private var blurEngine: WallpaperBlurEngine? = null
    private val wallpaperUpdateListener: () -> Unit = { invalidate() }

    private val clipPath = Path()
    private val boundsRectF = RectF()
    private val srcRect = Rect()
    private val dstRect = Rect()
    private val screenLoc = IntArray(2)

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val specularBorder: SpecularBorderDrawable

    init {
        setWillNotDraw(false)

        if (attrs != null) {
            val typed = context.obtainStyledAttributes(attrs, R.styleable.LiquidGlassView)
            try {
                cornerRadiusPx = typed.getDimension(
                    R.styleable.LiquidGlassView_glassCornerRadius,
                    cornerRadiusPx
                )
            } finally {
                typed.recycle()
            }
        }

        specularBorder = SpecularBorderDrawable(
            strokeWidthPx = BORDER_STROKE_DP * density,
            cornerRadiusPx = cornerRadiusPx
        )

        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }
        clipToOutline = true
    }

    fun bindBlurEngine(engine: WallpaperBlurEngine) {
        if (blurEngine === engine) return
        blurEngine?.removeListener(wallpaperUpdateListener)
        blurEngine = engine
        if (isAttachedToWindow) {
            engine.addListener(wallpaperUpdateListener)
        }
        invalidate()
    }

    fun setThemePreset(preset: String) {
        if (themePreset != preset) {
            themePreset = preset
            invalidate()
        }
    }

    /**
     * Applies high-contrast Control Center glass tint (#99181C24) and subtle 1dp specular border.
     */
    fun applyControlCenterStyle() {
        customTintColor = TINT_CONTROL_CENTER_TILE
        specularBorder.setStrokeStyle(
            strokeWidthPx = CONTROL_CENTER_BORDER_STROKE_DP * density,
            colors = SpecularBorderDrawable.CONTROL_CENTER_GRADIENT_COLORS
        )
        invalidate()
    }

    fun setCornerRadiusDp(radiusDp: Float) {
        val px = radiusDp * density
        if (cornerRadiusPx != px) {
            cornerRadiusPx = px
            specularBorder.setCornerRadius(px)
            rebuildGeometry(width, height)
            invalidateOutline()
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blurEngine?.addListener(wallpaperUpdateListener)
    }

    override fun onDetachedFromWindow() {
        blurEngine?.removeListener(wallpaperUpdateListener)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry(w, h)
    }

    private fun rebuildGeometry(w: Int, h: Int) {
        boundsRectF.set(0f, 0f, w.toFloat(), h.toFloat())
        dstRect.set(0, 0, w, h)
        clipPath.reset()
        clipPath.addRoundRect(boundsRectF, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        specularBorder.setBounds(0, 0, w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        val engine = blurEngine
        val blurredBitmap = if (themePreset != PrefsManager.THEME_ULTRA_LITE) {
            engine?.cachedBlurredWallpaper?.takeUnless { it.isRecycled }
        } else {
            null
        }

        // Layer 1: Static cropped blurred wallpaper
        if (blurredBitmap != null && engine != null) {
            getLocationOnScreen(screenLoc)
            val screenW = engine.screenWidthPx.coerceAtLeast(1).toFloat()
            val screenH = engine.screenHeightPx.coerceAtLeast(1).toFloat()
            val bmpW = blurredBitmap.width
            val bmpH = blurredBitmap.height

            val left = ((screenLoc[0] / screenW) * bmpW).roundToInt().coerceIn(0, bmpW - 1)
            val top = ((screenLoc[1] / screenH) * bmpH).roundToInt().coerceIn(0, bmpH - 1)
            val right = (((screenLoc[0] + width) / screenW) * bmpW).roundToInt().coerceIn(left + 1, bmpW)
            val bottom = (((screenLoc[1] + height) / screenH) * bmpH).roundToInt().coerceIn(top + 1, bmpH)
            srcRect.set(left, top, right, bottom)

            val saveCount = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(blurredBitmap, srcRect, dstRect, bitmapPaint)
            canvas.restoreToCount(saveCount)
        }

        // Layer 2: Translucent tint (auto-boosted slightly when wallpaper fallback is active)
        tintPaint.color = resolveTintColor(hasBlurBitmap = blurredBitmap != null)
        canvas.drawRoundRect(boundsRectF, cornerRadiusPx, cornerRadiusPx, tintPaint)

        // Layer 3: Specular rim border
        specularBorder.draw(canvas)
    }

    private fun resolveTintColor(hasBlurBitmap: Boolean): Int {
        customTintColor?.let { return it }
        return when (themePreset) {
            PrefsManager.THEME_LIGHT_FROST -> {
                if (hasBlurBitmap) TINT_LIGHT_FROST else TINT_LIGHT_FROST_FALLBACK
            }
            PrefsManager.THEME_ULTRA_LITE -> TINT_ULTRA_LITE_SOLID
            else -> {
                if (hasBlurBitmap) TINT_DARK_AMBIENT else TINT_DARK_AMBIENT_FALLBACK
            }
        }
    }

    companion object {
        private const val DEFAULT_CORNER_RADIUS_DP = 24f
        private const val BORDER_STROKE_DP = 1.2f
        private const val CONTROL_CENTER_BORDER_STROKE_DP = 1.0f

        private const val TINT_LIGHT_FROST = 0x4DFFFFFF
        private const val TINT_LIGHT_FROST_FALLBACK = 0x66FFFFFF
        private const val TINT_DARK_AMBIENT = 0x8012151C.toInt()
        private const val TINT_DARK_AMBIENT_FALLBACK = 0xA612151C.toInt()
        private const val TINT_CONTROL_CENTER_TILE = 0x99181C24.toInt()
        private const val TINT_ULTRA_LITE_SOLID = 0xCC1A1A1E.toInt()
    }
}
