package com.glasslite.launcher.ui.settings

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefsManager: PrefsManager
    private lateinit var appRepository: AppRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_settings)

        prefsManager = PrefsManager(this)
        appRepository = AppRepository(this, prefsManager)

        setupWindowInsets(findViewById(R.id.settings_root))
        setupControls()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    private fun setupWindowInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupControls() {
        findViewById<View>(R.id.btn_settings_back).setOnClickListener { finish() }

        // Glass theme preset
        val rgTheme = findViewById<RadioGroup>(R.id.rg_theme_preset)
        val initialThemeId = when (prefsManager.theme) {
            PrefsManager.THEME_LIGHT_FROST -> R.id.rb_theme_light
            PrefsManager.THEME_ULTRA_LITE -> R.id.rb_theme_ultra
            else -> R.id.rb_theme_dark
        }
        rgTheme.check(initialThemeId)
        rgTheme.setOnCheckedChangeListener { _, checkedId ->
            prefsManager.theme = when (checkedId) {
                R.id.rb_theme_light -> PrefsManager.THEME_LIGHT_FROST
                R.id.rb_theme_ultra -> PrefsManager.THEME_ULTRA_LITE
                else -> PrefsManager.THEME_DARK_AMBIENT
            }
        }

        // Home grid size (4x5 / 4x6)
        val rgGrid = findViewById<RadioGroup>(R.id.rg_home_grid)
        rgGrid.check(if (prefsManager.homeGridRows == 6) R.id.rb_grid_4x6 else R.id.rb_grid_4x5)
        rgGrid.setOnCheckedChangeListener { _, checkedId ->
            prefsManager.gridColumns = PrefsManager.DEFAULT_GRID_COLUMNS
            prefsManager.homeGridRows = if (checkedId == R.id.rb_grid_4x6) 6 else 5
        }

        // App drawer mode (Grid / Ultra-Lite List)
        val rgDrawer = findViewById<RadioGroup>(R.id.rg_drawer_mode)
        rgDrawer.check(
            if (prefsManager.drawerMode == PrefsManager.DRAWER_MODE_LIST) {
                R.id.rb_drawer_list
            } else {
                R.id.rb_drawer_grid
            }
        )
        rgDrawer.setOnCheckedChangeListener { _, checkedId ->
            prefsManager.drawerMode = if (checkedId == R.id.rb_drawer_list) {
                PrefsManager.DRAWER_MODE_LIST
            } else {
                PrefsManager.DRAWER_MODE_GRID
            }
        }

        // Instant Mode (0ms animations)
        val switchInstant = findViewById<SwitchCompat>(R.id.switch_instant_mode)
        switchInstant.isChecked = prefsManager.instantMode
        switchInstant.setOnCheckedChangeListener { _, isChecked ->
            prefsManager.instantMode = isChecked
        }

        // Manage hidden apps
        findViewById<View>(R.id.btn_manage_hidden).setOnClickListener {
            showHiddenAppsDialog()
        }

        // Refresh icon & wallpaper cache
        findViewById<View>(R.id.btn_refresh_cache).setOnClickListener {
            uiScope.launch {
                appRepository.clearAllIconCache()
                prefsManager.bumpCacheEpoch()
                Toast.makeText(
                    this@SettingsActivity,
                    R.string.cache_refreshed_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // Set as Default Launcher
        findViewById<View>(R.id.btn_default_launcher).setOnClickListener {
            openDefaultHomeSettings()
        }
    }

    private fun showHiddenAppsDialog() {
        uiScope.launch {
            val hiddenApps = appRepository.loadInstalledApps(includeHidden = true)
                .filter { it.isHidden }

            if (hiddenApps.isEmpty()) {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle(R.string.hidden_apps_dialog_title)
                    .setMessage(R.string.hidden_apps_empty)
                    .setPositiveButton(R.string.close_label, null)
                    .show()
                return@launch
            }

            val labels = hiddenApps.map { it.label }.toTypedArray()
            val selected = BooleanArray(hiddenApps.size)

            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.hidden_apps_dialog_title)
                .setMultiChoiceItems(labels, selected) { _, which, isChecked ->
                    selected[which] = isChecked
                }
                .setPositiveButton(R.string.hidden_apps_unhide) { _, _ ->
                    var anyChanged = false
                    for (i in hiddenApps.indices) {
                        if (selected[i]) {
                            prefsManager.setAppHidden(hiddenApps[i].packageName, false)
                            anyChanged = true
                        }
                    }
                    if (anyChanged) {
                        Toast.makeText(
                            this@SettingsActivity,
                            R.string.hidden_apps_restored,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                .setNegativeButton(R.string.close_label, null)
                .show()
        }
    }

    private fun openDefaultHomeSettings() {
        val homeIntent = Intent(Settings.ACTION_HOME_SETTINGS)
        try {
            startActivity(homeIntent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Throwable) {
                // Ignore if device blocks settings intent.
            }
        }
    }
}
