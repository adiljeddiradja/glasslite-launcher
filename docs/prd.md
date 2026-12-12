# PRD: GlassLite Launcher (v1.0 MVP)

## 1. Overview

**GlassLite Launcher** adalah aplikasi Android Home Screen Replacement bergaya **iOS Liquid Glass** yang dirancang khusus untuk perangkat Android entry-level (RAM 2–4 GB, Android 8.0+). Aplikasi menggabungkan ilusi kaca cair ringan (Static Wallpaper Cropping + Specular Border) dengan arsitektur native hemat memori.

- **Application ID:** `com.glasslite.launcher`
- **Target KPI:** RAM Idle < 45 MB | APK Release < 5 MB | Cold Start < 300 ms | 60 fps scrolling.

---

## 2. Arsitektur & Struktur File

```text
app/src/main/java/com/glasslite/launcher/
├── data/
│   ├── model/AppInfo.kt          # Data class (label, packageName, activityName, isHidden, isPinned)
│   ├── AppRepository.kt          # Query PackageManager (ACTION_MAIN + CATEGORY_LAUNCHER)
│   ├── IconCacheManager.kt       # LruCache + Disk Cache (resize max 96x96px)
│   └── PrefsManager.kt           # SharedPreferences (theme, grid, drawerMode, hiddenApps, dockApps, instantMode)
├── engine/
│   ├── FastStackBlur.kt          # Implementasi pure-Kotlin Fast StackBlur (tanpa RenderScript)
│   ├── WallpaperBlurEngine.kt    # Ekstraksi wallpaper, downscale 1/8, cache bitmap, fallback Android 13+
│   └── SpecularBorderDrawable.kt # Drawable border gradasi diagonal kaca cair
├── ui/
│   ├── custom/
│   │   └── LiquidGlassView.kt    # Custom FrameLayout (cropped blur + tint + specular border)
│   ├── home/
│   │   ├── HomeActivity.kt       # Launcher utama, gesture swipe up/down, onTrimMemory
│   │   ├── DockController.kt     # 4 slot floating dock di bagian bawah
│   │   └── LiteWidgetView.kt     # Widget Jam, Tanggal, Baterai & RAM on-demand
│   ├── drawer/
│   │   ├── AppDrawerController.kt# Overlay/BottomSheet daftar aplikasi + bottom search bar
│   │   └── AppListAdapter.kt     # RecyclerView adapter mendukung Grid (4 kolom) & Ultra-Lite List
│   └── settings/
│       └── SettingsActivity.kt   # Pengaturan 1 halaman minimalis
