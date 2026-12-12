---
name: glasslite-android
description: Panduan arsitektur, aturan performa ketat, dan spesifikasi visual iOS Liquid Glass untuk pengembangan GlassLite Launcher (Android Native Kotlin + XML Views) pada perangkat RAM rendah.
---

# GlassLite Android Development Skill

Gunakan skill ini setiap kali membuat, mengubah, atau me-refactor kode pada proyek **GlassLite Launcher**.

## 1. Tech Stack & Build Constraints (WAJIB DIPATUHI)

- **Bahasa:** 100% Kotlin Native.
- **UI Toolkit:** Android XML Views + Custom `View` (`Canvas`). **DILARANG** menggunakan Jetpack Compose, Flutter, atau React Native.
- **Dependensi Minimalis:** Hanya gunakan `androidx.core:core-ktx`, `androidx.appcompat:appcompat`, `androidx.recyclerview:recyclerview`, dan `kotlinx-coroutines-android`. **DILARANG** menambahkan Glide, Picasso, Coil, Lottie, atau library animasi/UI berat lainnya.
- **Konfigurasi SDK:**
  - `compileSdk = 35`
  - `minSdk = 26`
  - `targetSdk = 35`
  - `JavaVersion.VERSION_17` / `jvmTarget = "17"`
  - Gradle Kotlin DSL (`build.gradle.kts`)
- **Build Target:** Release build wajib mengaktifkan `isMinifyEnabled = true` dan `isShrinkResources = true` (R8/ProGuard) dengan target ukuran APK < 5 MB.

## 2. Aturan Performa & Memori (Android Kentang)

- **Zero Real-Time Blur:** Jangan pernah menggunakan `RenderEffect` blur real-time, `RenderScript`, atau library blur dinamis saat scrolling.
- **Static Wallpaper Cropping:** Blur hanya dilakukan sekali di background thread (`Dispatchers.Default`) pada bitmap wallpaper yang sudah di-downscale ke `1/8` ukuran layar menggunakan algoritma **Fast StackBlur** (radius 15–20), lalu disimpan di cache.
- **Android 13+ Safe Fallback:** Jika akses bitmap wallpaper dari `WallpaperManager` ditolak atau melempar `SecurityException` (tanpa izin storage), otomatis gunakan fallback **Frosted Glass Tint** tanpa memaksa pengguna membuka izin penyimpanan.
- **Aggressive Icon Caching:** Semua ikon dari `PackageManager` wajib di-downscale ke maksimal `96x96px` sebelum disimpan ke `LruCache` (maksimal 10% dari max memory VM) dan disk cache (PNG terkompresi).
- **Zero Background Polling:** Dilarang menggunakan `Handler.postDelayed` berulang, `Timer`, atau Foreground Service untuk jam/baterai. Gunakan `BroadcastReceiver` (`ACTION_TIME_TICK`, `ACTION_BATTERY_CHANGED`, `ACTION_PACKAGE_*`).
- **Memory Trimming:** `HomeActivity` wajib mengimplementasikan `onTrimMemory(level: Int)` untuk membersihkan cache memori non-esensial saat `level >= TRIM_MEMORY_UI_HIDDEN`.

## 3. Spesifikasi Visual `LiquidGlassView`

Setiap kontainer kaca (Dock, Widget, Search Bar, Popup Menu) wajib menggunakan komponen `LiquidGlassView` dengan 3 lapisan gambar berurutan di `onDraw()`:

1. **Base Layer:** Potongan (*crop*) bitmap blur wallpaper sesuai koordinat absolut `(x, y)` View di layar, di-clip dengan `Path.addRoundRect` (`cornerRadius`: `24dp` untuk Dock/Widget, `18dp` untuk Card/Menu).
2. **Tint Layer:**
   - Preset Light Frost: `#33FFFFFF`
   - Preset Dark Ambient: `#59121212`
   - Preset Ultra-Lite Solid (tanpa blur): `#CC1A1A1E`
3. **Specular Rim Border:** Stroke `1.2dp` menggunakan `LinearGradient` diagonal dari kiri atas ke kanan bawah:
   - Start (kiri atas): `#8CFFFFFF`
   - Center: `#1AFFFFFF`
   - End (kanan bawah): `#4DFFFFFF`

## 4. Aturan Animasi & UX

- Hanya animasikan properti hardware-accelerated (`alpha`, `translationY`, `scaleX`, `scaleY`) dengan durasi maksimal `160ms`.
- Hormati toggle `instant_mode` di `SharedPreferences`: jika aktif, set seluruh durasi animasi ke `0ms`.
- Gunakan `DiffUtil` dan `setHasFixedSize(true)` pada semua `RecyclerView`.

## 5. Protokol Eksekusi Agent

- Kerjakan proyek secara bertahap sesuai fase di `docs/PRD.md`. Jangan loncat fase sebelum fase saat ini selesai dan lolos kompilasi.
- Jangan meninggalkan komentar `// TODO` atau kode placeholder yang tidak fungsional.
- Pastikan konfigurasi `.github/workflows/build.yml` selalu kompatibel untuk build APK debug/release secara otomatis di GitHub Actions.
