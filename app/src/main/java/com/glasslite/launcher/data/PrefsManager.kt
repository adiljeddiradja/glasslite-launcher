package com.glasslite.launcher.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var theme: String
        get() = prefs.getString(KEY_THEME, THEME_DARK_AMBIENT) ?: THEME_DARK_AMBIENT
        set(value) = prefs.edit().putString(KEY_THEME, value).apply()

    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLUMNS, DEFAULT_GRID_COLUMNS).coerceIn(3, 5)
        set(value) = prefs.edit().putInt(KEY_GRID_COLUMNS, value.coerceIn(3, 5)).apply()

    var homeGridRows: Int
        get() = prefs.getInt(KEY_HOME_GRID_ROWS, DEFAULT_HOME_GRID_ROWS).coerceIn(5, 6)
        set(value) = prefs.edit().putInt(KEY_HOME_GRID_ROWS, value.coerceIn(5, 6)).apply()

    var drawerMode: String
        get() = prefs.getString(KEY_DRAWER_MODE, DRAWER_MODE_GRID) ?: DRAWER_MODE_GRID
        set(value) = prefs.edit().putString(KEY_DRAWER_MODE, value).apply()

    var instantMode: Boolean
        get() = prefs.getBoolean(KEY_INSTANT_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_INSTANT_MODE, value).apply()

    var hiddenApps: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN_APPS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_HIDDEN_APPS, value.toSet()).apply()

    var dockApps: List<String>
        get() {
            val raw = prefs.getString(KEY_DOCK_APPS, "").orEmpty()
            if (raw.isBlank()) return emptyList()
            return raw.split(DOCK_DELIMITER).filter { it.isNotBlank() }.take(MAX_DOCK_SLOTS)
        }
        set(value) {
            val encoded = value.filter { it.isNotBlank() }
                .take(MAX_DOCK_SLOTS)
                .joinToString(DOCK_DELIMITER)
            prefs.edit().putString(KEY_DOCK_APPS, encoded).apply()
        }

    var homePinnedApps: List<String>
        get() {
            val raw = prefs.getString(KEY_HOME_PINNED_APPS, "").orEmpty()
            if (raw.isBlank()) return emptyList()
            return raw.split(LIST_DELIMITER).filter { it.isNotBlank() }
        }
        set(value) {
            val maxItems = gridColumns * homeGridRows
            val encoded = value.filter { it.isNotBlank() }
                .distinct()
                .take(maxItems)
                .joinToString(LIST_DELIMITER)
            prefs.edit().putString(KEY_HOME_PINNED_APPS, encoded).apply()
        }

    var cacheEpoch: Long
        get() = prefs.getLong(KEY_CACHE_EPOCH, 0L)
        set(value) = prefs.edit().putLong(KEY_CACHE_EPOCH, value).apply()

    fun setAppHidden(packageName: String, hidden: Boolean) {
        val updated = hiddenApps.toMutableSet()
        if (hidden) updated.add(packageName) else updated.remove(packageName)
        hiddenApps = updated
        if (hidden) {
            setAppPinnedToHome(packageName, false)
            removeAppFromDock(packageName)
        }
    }

    fun setAppPinnedToHome(packageName: String, pinned: Boolean) {
        val updated = homePinnedApps.toMutableList()
        if (pinned) {
            if (!updated.contains(packageName)) {
                updated.add(packageName)
            }
        } else {
            updated.remove(packageName)
        }
        homePinnedApps = updated
    }

    fun pinAppToDock(packageName: String) {
        val updated = dockApps.toMutableList()
        updated.remove(packageName)
        if (updated.size >= MAX_DOCK_SLOTS) {
            updated.removeAt(updated.lastIndex)
        }
        updated.add(packageName)
        dockApps = updated
    }

    fun removeAppFromDock(packageName: String) {
        val updated = dockApps.toMutableList()
        if (updated.remove(packageName)) {
            dockApps = updated
        }
    }

    fun bumpCacheEpoch() {
        cacheEpoch = System.currentTimeMillis()
    }

    companion object {
        private const val PREFS_NAME = "glasslite_prefs"
        private const val KEY_THEME = "theme"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_HOME_GRID_ROWS = "home_grid_rows"
        private const val KEY_DRAWER_MODE = "drawer_mode"
        private const val KEY_HIDDEN_APPS = "hidden_apps"
        private const val KEY_DOCK_APPS = "dock_apps"
        private const val KEY_HOME_PINNED_APPS = "home_pinned_apps"
        private const val KEY_INSTANT_MODE = "instant_mode"
        private const val KEY_CACHE_EPOCH = "cache_epoch"

        private const val DOCK_DELIMITER = ","
        private const val LIST_DELIMITER = ","
        const val DEFAULT_GRID_COLUMNS = 4
        const val DEFAULT_HOME_GRID_ROWS = 5
        const val MAX_DOCK_SLOTS = 4

        const val THEME_LIGHT_FROST = "light_frost"
        const val THEME_DARK_AMBIENT = "dark_ambient"
        const val THEME_ULTRA_LITE = "ultra_lite"

        const val DRAWER_MODE_GRID = "grid"
        const val DRAWER_MODE_LIST = "list"
    }
}
