package com.glasslite.launcher.ui.home

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.custom.LiquidGlassView
import com.glasslite.launcher.ui.drawer.AppDrawerController
import com.glasslite.launcher.ui.drawer.AppListAdapter
import com.glasslite.launcher.ui.settings.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class HomeActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefsManager: PrefsManager
    private lateinit var appRepository: AppRepository
    private lateinit var wallpaperBlurEngine: WallpaperBlurEngine
    private lateinit var liteWidgetView: LiteWidgetView
    private lateinit var homeGridRecycler: RecyclerView
    private lateinit var homeGridAdapter: AppListAdapter
    private lateinit var dockController: DockController
    private lateinit var drawerController: AppDrawerController
    private lateinit var homeWorkspace: View

    private var activePopup: PopupWindow? = null
    private var lastCacheEpoch: Long = 0L

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val changedPackage = intent?.data?.schemeSpecificPart
            uiScope.launch {
                if (!changedPackage.isNullOrEmpty()) {
                    appRepository.invalidatePackageIcon(changedPackage)
                }
                loadAndBindApps()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_home)

        prefsManager = PrefsManager(this)
        lastCacheEpoch = prefsManager.cacheEpoch
        appRepository = AppRepository(this, prefsManager)
        wallpaperBlurEngine = WallpaperBlurEngine(this, uiScope)

        val homeRoot: View = findViewById(R.id.home_root)
        homeWorkspace = findViewById(R.id.home_workspace)
        liteWidgetView = findViewById(R.id.lite_widget_view)
        homeGridRecycler = findViewById(R.id.rv_home_grid)
        val dockGlass: LiquidGlassView = findViewById(R.id.dock_glass_container)
        val drawerContainer: View = findViewById(R.id.drawer_container)

        liteWidgetView.setOnSettingsClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        homeGridAdapter = AppListAdapter(
            scope = uiScope,
            repository = appRepository,
            initialMode = PrefsManager.DRAWER_MODE_GRID,
            onAppClick = ::handleAppClick,
            onAppLongClick = ::handleAppLongClick
        )
        homeGridRecycler.layoutManager = GridLayoutManager(this, prefsManager.gridColumns)
        homeGridRecycler.setHasFixedSize(true)
        homeGridRecycler.itemAnimator = null
        homeGridRecycler.adapter = homeGridAdapter

        dockController = DockController(
            dockGlassView = dockGlass,
            prefsManager = prefsManager,
            repository = appRepository,
            scope = uiScope,
            onAppClick = ::handleAppClick,
            onAppLongClick = ::handleAppLongClick
        )

        drawerController = AppDrawerController(
            drawerContainer = drawerContainer,
            prefsManager = prefsManager,
            repository = appRepository,
            scope = uiScope,
            onAppClick = ::handleAppClick,
            onAppLongClick = ::handleAppLongClick
        )

        applyGlassTheme(prefsManager.theme)

        homeRoot.post {
            wallpaperBlurEngine.updateScreenSize(homeRoot.width, homeRoot.height)
            wallpaperBlurEngine.refresh()
        }

        setupWindowInsets(homeRoot)
        setupHomeGestures()
        setupBackHandler()
        liteWidgetView.register()
        wallpaperBlurEngine.register()
        registerPackageReceiver()
        refreshAppList()
    }

    override fun onResume() {
        super.onResume()
        applyGlassTheme(prefsManager.theme)
        drawerController.applyDrawerConfig(prefsManager.drawerMode, prefsManager.gridColumns)
        liteWidgetView.refreshRamInfo()

        val currentEpoch = prefsManager.cacheEpoch
        if (currentEpoch != lastCacheEpoch) {
            lastCacheEpoch = currentEpoch
            appRepository.clearMemoryCache()
            wallpaperBlurEngine.refresh()
        } else if (wallpaperBlurEngine.cachedBlurredWallpaper == null && !wallpaperBlurEngine.isFallbackMode) {
            wallpaperBlurEngine.refresh()
        }

        refreshAppList()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        activePopup?.dismiss()
        if (drawerController.isOpen) {
            drawerController.close()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            appRepository.clearMemoryCache()
        }
        if (level >= TRIM_MEMORY_BACKGROUND) {
            wallpaperBlurEngine.clearCache()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activePopup?.dismiss()
        liteWidgetView.unregister()
        wallpaperBlurEngine.unregister()
        try {
            unregisterReceiver(packageChangeReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
        uiScope.cancel()
    }

    private fun applyGlassTheme(themePreset: String) {
        liteWidgetView.setThemePreset(themePreset)
        liteWidgetView.bindBlurEngine(wallpaperBlurEngine)
        dockController.bindVisuals(wallpaperBlurEngine, themePreset)
        drawerController.bindVisuals(wallpaperBlurEngine, themePreset)
    }

    private fun setupWindowInsets(rootView: View) {
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val systemSafe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())

            homeWorkspace.setPadding(
                systemSafe.left,
                systemSafe.top,
                systemSafe.right,
                systemSafe.bottom
            )
            drawerController.applyInsets(
                top = systemSafe.top,
                bottom = maxOf(systemSafe.bottom, imeInsets.bottom),
                left = systemSafe.left,
                right = systemSafe.right
            )
            insets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupHomeGestures() {
        val density = resources.displayMetrics.density
        val minSwipeUpPx = 56f * density
        val minFlingVelocityPx = 400f * density

        val swipeDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    val startY = e1?.y ?: return false
                    val deltaY = startY - e2.y
                    val deltaX = kotlin.math.abs(e2.x - e1.x)
                    if (deltaY > minSwipeUpPx && deltaY > deltaX && velocityY < -minFlingVelocityPx) {
                        drawerController.open()
                        return true
                    }
                    return false
                }
            }
        )

        var downY = 0f
        homeWorkspace.setOnTouchListener { _, event ->
            val handledFling = swipeDetector.onTouchEvent(event)
            if (handledFling) return@setOnTouchListener true

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = event.y
                MotionEvent.ACTION_UP -> {
                    if (!drawerController.isOpen && (downY - event.y) > minSwipeUpPx * 1.6f) {
                        drawerController.open()
                    }
                }
            }
            true
        }

        // Also catch swipe-up gestures that start over the Home Grid RecyclerView.
        var gridDownY = 0f
        homeGridRecycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (swipeDetector.onTouchEvent(e)) {
                    return true
                }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> gridDownY = e.y
                    MotionEvent.ACTION_UP -> {
                        if (!drawerController.isOpen &&
                            !rv.canScrollVertically(1) &&
                            (gridDownY - e.y) > minSwipeUpPx * 1.6f
                        ) {
                            drawerController.open()
                            return true
                        }
                    }
                }
                return false
            }
        })

        findViewById<View>(R.id.tv_swipe_hint).setOnClickListener {
            drawerController.open()
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (activePopup?.isShowing == true) {
                        activePopup?.dismiss()
                    } else if (drawerController.isOpen) {
                        drawerController.close()
                    }
                }
            }
        )
    }

    private fun registerPackageReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageChangeReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    private fun refreshAppList() {
        uiScope.launch {
            loadAndBindApps()
        }
    }

    private suspend fun loadAndBindApps() {
        val apps = appRepository.loadInstalledApps()
        val byPackage = apps.associateBy { it.packageName }
        val maxHomeSlots = prefsManager.gridColumns * prefsManager.homeGridRows
        val pinnedHomeApps = prefsManager.homePinnedApps
            .mapNotNull { byPackage[it] }
            .take(maxHomeSlots)

        homeGridAdapter.submitList(pinnedHomeApps)
        dockController.updateApps(apps)
        drawerController.submitApps(apps)
    }

    private fun handleAppClick(app: AppInfo) {
        activePopup?.dismiss()
        val launched = appRepository.launchApp(app)
        if (launched) {
            drawerController.close()
        } else {
            Toast.makeText(
                this,
                getString(R.string.app_launch_error, app.label),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun handleAppLongClick(anchor: View, app: AppInfo) {
        activePopup?.dismiss()
        activePopup = QuickActionPopup.show(
            context = this,
            anchor = anchor,
            app = app,
            prefsManager = prefsManager,
            blurEngine = wallpaperBlurEngine,
            onAppsChanged = { refreshAppList() }
        )
    }
}
