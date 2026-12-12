package com.glasslite.launcher.ui.spotlight

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView
import com.glasslite.launcher.ui.drawer.AppListAdapter
import kotlinx.coroutines.CoroutineScope
import java.util.Locale

/**
 * iOS-style Spotlight Search overlay triggered by swiping down on the center/left of Home.
 * Shows top 4 app suggestions by default and filters installed apps instantaneously in memory.
 */
class SpotlightSearchOverlay(
    private val rootView: View,
    private val prefsManager: PrefsManager,
    repository: AppRepository,
    scope: CoroutineScope,
    onAppClick: (AppInfo) -> Unit,
    onAppLongClick: (View, AppInfo) -> Unit
) {
    private val contentContainer: View = rootView.findViewById(R.id.spotlight_content)
    private val searchGlass: LiquidGlassView = rootView.findViewById(R.id.spotlight_search_glass)
    private val resultsGlass: LiquidGlassView = rootView.findViewById(R.id.spotlight_results_glass)
    private val searchInput: EditText = rootView.findViewById(R.id.et_spotlight_search)
    private val clearButton: View = rootView.findViewById(R.id.btn_spotlight_clear)
    private val headerLabel: TextView = rootView.findViewById(R.id.tv_spotlight_header)
    private val recyclerView: RecyclerView = rootView.findViewById(R.id.rv_spotlight_apps)
    private val dismissArea: View = rootView.findViewById(R.id.spotlight_dismiss_area)

    private val adapter = AppListAdapter(
        scope = scope,
        repository = repository,
        initialMode = PrefsManager.DRAWER_MODE_GRID,
        onAppClick = { app ->
            close()
            onAppClick(app)
        },
        onAppLongClick = onAppLongClick
    )
    private val interpolator = DecelerateInterpolator()

    private var searchableApps: List<Pair<AppInfo, String>> = emptyList()
    private var topSuggestions: List<AppInfo> = emptyList()

    var isOpen: Boolean = false
        private set

    init {
        recyclerView.layoutManager = GridLayoutManager(rootView.context, 4)
        recyclerView.setHasFixedSize(false)
        recyclerView.itemAnimator = null
        recyclerView.adapter = adapter

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                clearButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                applyQuery(query)
            }
        })

        clearButton.setOnClickListener { searchInput.text.clear() }
        dismissArea.setOnClickListener { close() }
    }

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        searchGlass.setThemePreset(themePreset)
        searchGlass.bindBlurEngine(blurEngine)
        resultsGlass.setThemePreset(themePreset)
        resultsGlass.bindBlurEngine(blurEngine)
    }

    fun applyInsets(top: Int, bottom: Int, left: Int, right: Int) {
        val density = rootView.resources.displayMetrics.density
        val padH = (18 * density).toInt()
        val padTop = (14 * density).toInt() + top
        contentContainer.setPadding(padH + left, padTop, padH + right, bottom)
    }

    fun submitApps(allApps: List<AppInfo>) {
        val locale = Locale.getDefault()
        searchableApps = allApps.map { it to it.label.lowercase(locale) }

        val byPkg = allApps.associateBy { it.packageName }
        val suggested = mutableListOf<AppInfo>()
        for (pkg in prefsManager.dockApps) {
            byPkg[pkg]?.let { if (suggested.none { s -> s.packageName == it.packageName }) suggested.add(it) }
        }
        for (pkg in prefsManager.homePinnedApps) {
            if (suggested.size >= 4) break
            byPkg[pkg]?.let { if (suggested.none { s -> s.packageName == it.packageName }) suggested.add(it) }
        }
        for (app in allApps) {
            if (suggested.size >= 4) break
            if (suggested.none { s -> s.packageName == app.packageName }) suggested.add(app)
        }
        topSuggestions = suggested.take(4)

        applyQuery(searchInput.text?.toString().orEmpty())
    }

    fun open() {
        if (isOpen) return
        isOpen = true

        rootView.animate().cancel()
        contentContainer.animate().cancel()
        rootView.visibility = View.VISIBLE

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 1f
            contentContainer.translationY = 0f
            searchGlass.invalidate()
            resultsGlass.invalidate()
            focusSearchInput()
            return
        }

        val startOffset = -(rootView.resources.displayMetrics.density * 28f)
        rootView.alpha = 0f
        contentContainer.translationY = startOffset
        rootView.animate()
            .alpha(1f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        contentContainer.animate()
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                searchGlass.invalidate()
                resultsGlass.invalidate()
                focusSearchInput()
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

        rootView.animate().cancel()
        contentContainer.animate().cancel()

        val duration = animationDurationMs()
        if (duration == 0L) {
            rootView.alpha = 0f
            contentContainer.translationY = 0f
            rootView.visibility = View.GONE
            return
        }

        rootView.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                if (!isOpen) {
                    rootView.visibility = View.GONE
                    contentContainer.translationY = 0f
                }
            }
            .start()
    }

    private fun applyQuery(rawQuery: String) {
        val query = rawQuery.trim().lowercase(Locale.getDefault())
        if (query.isEmpty()) {
            headerLabel.setText(R.string.spotlight_suggestions)
            adapter.submitList(topSuggestions)
        } else {
            headerLabel.setText(R.string.spotlight_results)
            val matches = searchableApps.mapNotNull { (app, lower) ->
                if (lower.contains(query)) app else null
            }.take(16)
            adapter.submitList(matches)
        }
    }

    private fun focusSearchInput() {
        searchInput.requestFocus()
        val imm = rootView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        searchInput.clearFocus()
        val imm = rootView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    private fun animationDurationMs(): Long {
        return if (prefsManager.instantMode) 0L else MAX_ANIM_DURATION_MS
    }

    companion object {
        private const val MAX_ANIM_DURATION_MS = 160L
    }
}
