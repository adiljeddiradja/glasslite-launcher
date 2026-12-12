package com.glasslite.launcher.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.drawer.AppListAdapter
import kotlinx.coroutines.CoroutineScope

/**
 * 2-page iOS horizontal home screen adapter for ViewPager2:
 * - Page 0: iOS Liquid Glass Widget + 4x4 primary icon grid
 * - Page 1: App Library / additional apps grid
 */
class HomePagerAdapter(
    scope: CoroutineScope,
    repository: AppRepository,
    private val columns: Int,
    onAppClick: (AppInfo) -> Unit,
    onAppLongClick: (View, AppInfo) -> Unit,
    private val onControlCenterClick: () -> Unit,
    private val onSettingsClick: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val primaryAdapter = AppListAdapter(
        scope = scope,
        repository = repository,
        initialMode = PrefsManager.DRAWER_MODE_GRID,
        onAppClick = onAppClick,
        onAppLongClick = onAppLongClick
    )

    private val libraryAdapter = AppListAdapter(
        scope = scope,
        repository = repository,
        initialMode = PrefsManager.DRAWER_MODE_GRID,
        onAppClick = onAppClick,
        onAppLongClick = onAppLongClick
    )

    private var widgetView: LiteWidgetView? = null
    private var boundBlurEngine: WallpaperBlurEngine? = null
    private var boundThemePreset: String = PrefsManager.THEME_DARK_AMBIENT
    private var widgetRegistered = false

    override fun getItemCount(): Int = PAGE_COUNT

    override fun getItemViewType(position: Int): Int = position

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == PAGE_PRIMARY) {
            val view = inflater.inflate(R.layout.page_home_primary, parent, false)
            PrimaryPageHolder(view)
        } else {
            val view = inflater.inflate(R.layout.page_home_library, parent, false)
            LibraryPageHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is PrimaryPageHolder) {
            holder.bind()
        } else if (holder is LibraryPageHolder) {
            holder.bind()
        }
    }

    fun bindVisuals(blurEngine: WallpaperBlurEngine, themePreset: String) {
        boundBlurEngine = blurEngine
        boundThemePreset = themePreset
        widgetView?.let { widget ->
            widget.setThemePreset(themePreset)
            widget.bindBlurEngine(blurEngine)
        }
    }

    fun submitHomePages(primaryApps: List<AppInfo>, libraryApps: List<AppInfo>) {
        primaryAdapter.submitList(primaryApps)
        libraryAdapter.submitList(libraryApps)
    }

    fun registerWidget() {
        widgetRegistered = true
        widgetView?.register()
    }

    fun unregisterWidget() {
        widgetRegistered = false
        widgetView?.unregister()
    }

    fun refreshRamInfo() {
        widgetView?.refreshRamInfo()
    }

    private inner class PrimaryPageHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val widget: LiteWidgetView = itemView.findViewById(R.id.lite_widget_view)
        private val grid: RecyclerView = itemView.findViewById(R.id.rv_page_primary_grid)

        init {
            grid.layoutManager = GridLayoutManager(itemView.context, columns)
            grid.setHasFixedSize(true)
            grid.itemAnimator = null
            grid.adapter = primaryAdapter

            widget.setOnControlCenterClickListener(onControlCenterClick)
            widget.setOnSettingsClickListener(onSettingsClick)
            widgetView = widget
            if (widgetRegistered) {
                widget.register()
            }
        }

        fun bind() {
            boundBlurEngine?.let { engine ->
                widget.setThemePreset(boundThemePreset)
                widget.bindBlurEngine(engine)
            }
        }
    }

    private inner class LibraryPageHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val grid: RecyclerView = itemView.findViewById(R.id.rv_page_library_grid)

        init {
            grid.layoutManager = GridLayoutManager(itemView.context, columns)
            grid.setHasFixedSize(true)
            grid.itemAnimator = null
            grid.adapter = libraryAdapter
        }

        fun bind() = Unit
    }

    companion object {
        const val PAGE_PRIMARY = 0
        const val PAGE_LIBRARY = 1
        private const val PAGE_COUNT = 2
    }
}
