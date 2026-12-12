package com.glasslite.launcher.ui.drawer

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView
import kotlinx.coroutines.CoroutineScope
import java.util.Locale

class AppDrawerController(
    private val drawerContainer: View,
    private val prefsManager: PrefsManager,
    repository: AppRepository,
    scope: CoroutineScope,
    onAppClick: (AppInfo) -> Unit,
    onAppLongClick: (View, AppInfo) -> Unit
) {
    private val drawerGlassSurface: LiquidGlassView = drawerContainer.findViewById(R.id.drawer_glass_surface)
    private val searchGlassBar: LiquidGlassView = drawerContainer.findViewById(R.id.drawer_search_glass)
    private val handleArea: View = drawerContainer.findViewById(R.id.drawer_handle_area)
    private val recyclerView: RecyclerView = drawerContainer.findViewById(R.id.rv_app_drawer)
    private val searchInput: EditText = drawerContainer.findViewById(R.id.et_drawer_search)
    private val clearSearchButton: View = drawerContainer.findViewById(R.id.btn_clear_search)

    private val adapter = AppListAdapter(
        scope = scope,
        repository = repository,
        initialMode = prefsManager.drawerMode,
        onAppClick = onAppClick,
        onAppLongClick = onAppLongClick
    )
    private val interpolator = DecelerateInterpolator()

    private var appliedMode: String = prefsManager.drawerMode
    private var appliedColumns: Int = prefsManager.gridColumns
    private var searchableApps: List<Pair<AppInfo, String>> = emptyList()

    var isOpen: Boolean = false
        private set

    init {
        recyclerView.setHasFixedSize(true)
        recyclerView.setItemViewCacheSize(24)
        recyclerView.itemAnimator = null
        applyLayoutManager(appliedMode, appliedColumns)
        recyclerView.adapter = adapter

        setupSearchBar()
        setupDismissGestures()
    }

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        drawerGlassSurface.setThemePreset(themePreset)
        drawerGlassSurface.bindBlurEngine(blurEngine)
        searchGlassBar.setThemePreset(themePreset)
        searchGlassBar.bindBlurEngine(blurEngine)
    }

    fun applyDrawerConfig(mode: String, columns: Int) {
        val modeChanged = appliedMode != mode
        val columnsChanged = appliedColumns != columns
        if (!modeChanged && !columnsChanged) return

        appliedMode = mode
        appliedColumns = columns

        val adapterModeChanged = adapter.setDisplayMode(mode)
        applyLayoutManager(mode, columns)
        if (adapterModeChanged) {
            // Re-attach adapter to flush recycled views from the previous layout type.
            recyclerView.adapter = adapter
        }
    }

    private fun applyLayoutManager(mode: String, columns: Int) {
        recyclerView.layoutManager = if (mode == PrefsManager.DRAWER_MODE_LIST) {
            LinearLayoutManager(drawerContainer.context)
        } else {
            GridLayoutManager(drawerContainer.context, columns)
        }
    }

    private fun setupSearchBar() {
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                applyFilter(query, scrollToTop = true)
            }
        })

        clearSearchButton.setOnClickListener {
            searchInput.text.clear()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDismissGestures() {
        val density = drawerContainer.resources.displayMetrics.density
        val minSwipeDownPx = 64f * density
        val minFlingVelocityPx = 600f * density

        val dismissGesture = GestureDetector(
            drawerContainer.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    close()
                    return true
                }

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    val startY = e1?.y ?: return false
                    val deltaY = e2.y - startY
                    if (deltaY > minSwipeDownPx && velocityY > minFlingVelocityPx) {
                        close()
                        return true
                    }
                    return false
                }
            }
        )

        handleArea.setOnTouchListener { _, event ->
            dismissGesture.onTouchEvent(event)
            true
        }

        // Allow swiping down from the top of the app list to close the drawer.
        var listTouchDownY = 0f
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> listTouchDownY = e.y
                    MotionEvent.ACTION_MOVE -> {
                        val deltaY = e.y - listTouchDownY
                        if (deltaY > minSwipeDownPx * 1.5f && !rv.canScrollVertically(-1)) {
                            close()
                            return true
                        }
                    }
                }
                return false
            }
        })
    }

    fun submitApps(apps: List<AppInfo>) {
        val locale = Locale.getDefault()
        searchableApps = apps.map { it to it.label.lowercase(locale) }
        applyFilter(searchInput.text?.toString().orEmpty(), scrollToTop = false)
    }

    private fun applyFilter(rawQuery: String, scrollToTop: Boolean) {
        val query = rawQuery.trim().lowercase(Locale.getDefault())
        val filtered = if (query.isEmpty()) {
            searchableApps.map { it.first }
        } else {
            searchableApps.mapNotNull { (app, lowerLabel) ->
                if (lowerLabel.contains(query)) app else null
            }
        }
        adapter.submitList(filtered) {
            if (scrollToTop && filtered.isNotEmpty()) {
                recyclerView.scrollToPosition(0)
            }
        }
    }

    fun applyInsets(top: Int, bottom: Int, left: Int, right: Int) {
        drawerContainer.setPadding(left, top, right, bottom)
    }

    fun open() {
        if (isOpen) return
        isOpen = true

        drawerContainer.animate().cancel()
        drawerContainer.visibility = View.VISIBLE

        val duration = animationDurationMs()
        if (duration == 0L) {
            drawerContainer.alpha = 1f
            drawerContainer.translationY = 0f
            drawerGlassSurface.invalidate()
            searchGlassBar.invalidate()
            return
        }

        val startOffset = (drawerContainer.height.takeIf { it > 0 } ?: 600) * 0.12f
        drawerContainer.alpha = 0f
        drawerContainer.translationY = startOffset
        drawerContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                drawerGlassSurface.invalidate()
                searchGlassBar.invalidate()
            }
            .start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false

        hideKeyboard()
        if (!searchInput.text.isNullOrEmpty()) {
            searchInput.text.clear()
        }

        drawerContainer.animate().cancel()
        val duration = animationDurationMs()
        if (duration == 0L) {
            drawerContainer.alpha = 0f
            drawerContainer.translationY = 0f
            drawerContainer.visibility = View.GONE
            recyclerView.scrollToPosition(0)
            return
        }

        val endOffset = (drawerContainer.height.takeIf { it > 0 } ?: 600) * 0.12f
        drawerContainer.animate()
            .alpha(0f)
            .translationY(endOffset)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                if (!isOpen) {
                    drawerContainer.visibility = View.GONE
                    drawerContainer.translationY = 0f
                    recyclerView.scrollToPosition(0)
                }
            }
            .start()
    }

    private fun hideKeyboard() {
        searchInput.clearFocus()
        val imm = drawerContainer.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    private fun animationDurationMs(): Long {
        return if (prefsManager.instantMode) 0L else MAX_ANIM_DURATION_MS
    }

    companion object {
        private const val MAX_ANIM_DURATION_MS = 160L
    }
}
