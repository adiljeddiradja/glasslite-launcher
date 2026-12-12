package com.glasslite.launcher.ui.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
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
import androidx.viewpager2.widget.ViewPager2
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import com.glasslite.launcher.engine.WallpaperBlurEngine
import com.glasslite.launcher.ui.controlcenter.ControlCenterOverlay
import com.glasslite.launcher.ui.custom.LiquidGlassView
import com.glasslite.launcher.ui.drawer.AppDrawerController
import com.glasslite.launcher.ui.spotlight.SpotlightSearchOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class HomeActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefsManager: PrefsManager
    private lateinit var appRepository: AppRepository
    private lateinit var wallpaperBlurEngine: WallpaperBlurEngine

    private lateinit var homeWorkspace: View
    private lateinit var homeViewPager: ViewPager2
    private lateinit var homePagerAdapter: HomePagerAdapter
    private lateinit var pageDotsGlass: LiquidGlassView
    private lateinit var dotPage0: View
    private lateinit var dotPage1: View

    private lateinit var dockController: DockController
    private lateinit var drawerController: AppDrawerController
    private lateinit var spotlightOverlay: SpotlightSearchOverlay
    private lateinit var controlCenterOverlay: ControlCenterOverlay

    private var activePopup: PopupWindow? = null
    private var lastCacheEpoch: Long = 0L

    // Touch tracking for iOS vertical gestures without interfering with ViewPager2 horizontal swipes.
    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var gestureHandled = false
    private var minSwipeDistancePx = 0f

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

        minSwipeDistancePx = 68f * resources.displayMetrics.density

        prefsManager = PrefsManager(this)
        lastCacheEpoch = prefsManager.cacheEpoch
        appRepository = AppRepository(this, prefsManager)
        wallpaperBlurEngine = WallpaperBlurEngine(this, uiScope)

        val homeRoot: View = findViewById(R.id.home_root)
        homeWorkspace = findViewById(R.id.home_workspace)
        homeViewPager = findViewById(R.id.home_view_pager)
        pageDotsGlass = findViewById(R.id.page_dots_glass)
        dotPage0 = findViewById(R.id.dot_page_0)
        dotPage1 = findViewById(R.id.dot_page_1)

        val dockGlass: LiquidGlassView = findViewById(R.id.dock_glass_container)
        val drawerContainer: View = findViewById(R.id.drawer_container)
        val spotlightRoot: View = findViewById(R.id.spotlight_root)
        val controlCenterRoot: View = findViewById(R.id.control_center_root)

        controlCenterOverlay = ControlCenterOverlay(
            activity = this,
            rootView = controlCenterRoot,
            homeWorkspace = homeWorkspace,
            prefsManager = prefsManager
        )

        spotlightOverlay = SpotlightSearchOverlay(
            rootView = spotlightRoot,
            prefsManager = prefsManager,
            repository = appRepository,
            scope = uiScope,
            onAppClick = ::handleAppClick,
            onAppLongClick = ::handleAppLongClick
        )

        homePagerAdapter = HomePagerAdapter(
            scope = uiScope,
            repository = appRepository,
            columns = prefsManager.gridColumns,
            onAppClick = ::handleAppClick,
            onAppLongClick = ::handleAppLongClick,
            onControlCenterClick = { controlCenterOverlay.open() }
        )

        homeViewPager.adapter = homePagerAdapter
        homeViewPager.offscreenPageLimit = 1
        homeViewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updatePageDots(position)
            }
        })
        updatePageDots(HomePagerAdapter.PAGE_PRIMARY)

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
        setupBackHandler()
        homePagerAdapter.registerWidget()
        wallpaperBlurEngine.register()
        registerPackageReceiver()
        refreshAppList()
    }

    override fun onResume() {
        super.onResume()
        applyGlassTheme(prefsManager.theme)
        drawerController.applyDrawerConfig(prefsManager.drawerMode, prefsManager.gridColumns)
        homePagerAdapter.refreshRamInfo()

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
        closeAllOverlays()
        if (homeViewPager.currentItem != HomePagerAdapter.PAGE_PRIMARY) {
            homeViewPager.setCurrentItem(HomePagerAdapter.PAGE_PRIMARY, !prefsManager.instantMode)
        }
    }

    @Deprecated("Fallback for older OEM back dispatch; never finish HomeActivity.")
    override fun onBackPressed() {
        handleBackAction()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!hasOpenOverlay()) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestureDownX = ev.rawX
                    gestureDownY = ev.rawY
                    gestureHandled = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!gestureHandled) {
                        val dx = ev.rawX - gestureDownX
                        val dy = ev.rawY - gestureDownY
                        if (abs(dy) > minSwipeDistancePx && abs(dy) > abs(dx) * 1.45f) {
                            val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
                            val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
                            val isTopRightCorner =
                                gestureDownX > screenW * 0.60f && gestureDownY < screenH * 0.28f

                            if (dy > 0f) {
                                // Swipe Down
                                if (isTopRightCorner) {
                                    gestureHandled = true
                                    controlCenterOverlay.open()
                                    return true
                                } else if (homeViewPager.currentItem == HomePagerAdapter.PAGE_PRIMARY) {
                                    gestureHandled = true
                                    spotlightOverlay.open()
                                    return true
                                }
                            } else if (dy < 0f) {
                                // Swipe Up (open App Drawer)
                                if (homeViewPager.currentItem == HomePagerAdapter.PAGE_PRIMARY ||
                                    gestureDownY > screenH * 0.78f
                                ) {
                                    gestureHandled = true
                                    drawerController.open()
                                    return true
                                }
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (gestureHandled) {
                        gestureHandled = false
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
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
        homePagerAdapter.unregisterWidget()
        wallpaperBlurEngine.unregister()
        try {
            unregisterReceiver(packageChangeReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
        uiScope.cancel()
    }

    private fun hasOpenOverlay(): Boolean {
        return activePopup?.isShowing == true ||
            controlCenterOverlay.isOpen ||
            spotlightOverlay.isOpen ||
            drawerController.isOpen
    }

    private fun closeAllOverlays() {
        activePopup?.dismiss()
        if (controlCenterOverlay.isOpen) controlCenterOverlay.close()
        if (spotlightOverlay.isOpen) spotlightOverlay.close()
        if (drawerController.isOpen) drawerController.close()
    }

    private fun handleBackAction() {
        when {
            activePopup?.isShowing == true -> activePopup?.dismiss()
            controlCenterOverlay.isOpen -> controlCenterOverlay.close()
            spotlightOverlay.isOpen -> spotlightOverlay.close()
            drawerController.isOpen -> drawerController.close()
            homeViewPager.currentItem != HomePagerAdapter.PAGE_PRIMARY -> {
                homeViewPager.setCurrentItem(HomePagerAdapter.PAGE_PRIMARY, !prefsManager.instantMode)
            }
            // Already on Home Page 1: intentionally consume Back and never exit HomeActivity.
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackAction()
                }
            }
        )
    }

    private fun applyGlassTheme(themePreset: String) {
        homePagerAdapter.bindVisuals(wallpaperBlurEngine, themePreset)
        pageDotsGlass.setThemePreset(themePreset)
        pageDotsGlass.bindBlurEngine(wallpaperBlurEngine)
        dockController.bindVisuals(wallpaperBlurEngine, themePreset)
        drawerController.bindVisuals(wallpaperBlurEngine, themePreset)
        spotlightOverlay.bindVisuals(wallpaperBlurEngine, themePreset)
        controlCenterOverlay.bindVisuals(wallpaperBlurEngine, themePreset)
    }

    private fun updatePageDots(selectedPage: Int) {
        dotPage0.setBackgroundResource(
            if (selectedPage == HomePagerAdapter.PAGE_PRIMARY) {
                R.drawable.bg_page_dot_active
            } else {
                R.drawable.bg_page_dot_inactive
            }
        )
        dotPage1.setBackgroundResource(
            if (selectedPage == HomePagerAdapter.PAGE_LIBRARY) {
                R.drawable.bg_page_dot_active
            } else {
                R.drawable.bg_page_dot_inactive
            }
        )
    }

    private fun setupWindowInsets(rootView: View) {
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val systemSafe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomWithIme = maxOf(systemSafe.bottom, imeInsets.bottom)

            homeWorkspace.setPadding(
                systemSafe.left,
                systemSafe.top,
                systemSafe.right,
                systemSafe.bottom
            )
            drawerController.applyInsets(
                top = systemSafe.top,
                bottom = bottomWithIme,
                left = systemSafe.left,
                right = systemSafe.right
            )
            spotlightOverlay.applyInsets(
                top = systemSafe.top,
                bottom = bottomWithIme,
                left = systemSafe.left,
                right = systemSafe.right
            )
            controlCenterOverlay.applyInsets(
                top = systemSafe.top,
                bottom = systemSafe.bottom,
                left = systemSafe.left,
                right = systemSafe.right
            )
            insets
        }
        ViewCompat.requestApplyInsets(rootView)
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
        dockController.updateApps(apps)

        val byPackage = apps.associateBy { it.packageName }
        val dockSet = prefsManager.dockApps.toSet()

        val pinned = prefsManager.homePinnedApps
            .mapNotNull { byPackage[it] }
            .take(PRIMARY_HOME_MAX_APPS)

        // Populate Page 1 with 4x4 grid (pinned apps, or prioritized iOS 16-app layout on fresh install).
        val primaryApps = if (pinned.isNotEmpty()) {
            pinned
        } else {
            buildDefaultPrimaryGrid(apps, dockSet)
        }

        homePagerAdapter.submitHomePages(
            primaryApps = primaryApps,
            libraryApps = apps
        )
        drawerController.submitApps(apps)
        spotlightOverlay.submitApps(apps)
    }

    private fun handleAppClick(app: AppInfo) {
        activePopup?.dismiss()
        val launched = appRepository.launchApp(app)
        if (launched) {
            closeAllOverlays()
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

    private fun buildDefaultPrimaryGrid(allApps: List<AppInfo>, dockSet: Set<String>): List<AppInfo> {
        val selected = mutableListOf<AppInfo>()
        fun addUnique(app: AppInfo?) {
            if (app != null && selected.none { it.packageName == app.packageName }) {
                selected.add(app)
            }
        }

        for (keywords in PREFERRED_HOME_SLOTS) {
            val match = allApps.firstOrNull { app ->
                val pkg = app.packageName.lowercase()
                val lbl = app.label.lowercase()
                keywords.any { kw -> pkg.contains(kw) || lbl.contains(kw) }
            }
            addUnique(match)
        }

        for (app in allApps) {
            if (selected.size >= PRIMARY_HOME_MAX_APPS) break
            if (!dockSet.contains(app.packageName)) {
                addUnique(app)
            }
        }
        return selected.take(PRIMARY_HOME_MAX_APPS)
    }

    companion object {
        private const val PRIMARY_HOME_MAX_APPS = 16
        private val PREFERRED_HOME_SLOTS: List<List<String>> = listOf(
            listOf("com.whatsapp", "whatsapp"),
            listOf("com.instagram", "instagram"),
            listOf("musically", "tiktok"),
            listOf("com.android.chrome", "chrome"),
            listOf("gallery", "photos", "galeri"),
            listOf("camera", "kamera"),
            listOf("music", "musik", "spotify"),
            listOf("files", "filemanager", "documentsui"),
            listOf("notes", "keep", "catatan"),
            listOf("calendar", "kalender"),
            listOf("com.android.vending", "play store"),
            listOf("com.android.settings", "setelan", "settings"),
            listOf("weather", "cuaca"),
            listOf("apps.maps", "maps"),
            listOf("youtube"),
            listOf("contacts", "kontak")
        )
    }
}
