package com.glasslite.launcher.ui.home

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.glasslite.launcher.R
import com.glasslite.launcher.ui.custom.LiquidGlassView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Liquid Glass widget displaying Clock, Date, Battery %, and on-demand Free RAM.
 * Uses BroadcastReceivers only (zero background polling or timers).
 */
class LiteWidgetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LiquidGlassView(context, attrs, defStyleAttr) {

    private val tvClock: TextView
    private val tvDate: TextView
    private val tvBattery: TextView
    private val tvRam: TextView
    private val btnControlCenter: View
    private val btnSettings: View

    private val activityManager =
        context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val memoryInfo = ActivityManager.MemoryInfo()

    private var receiversRegistered = false

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClockAndDate()
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null) {
                updateBattery(intent)
            }
        }
    }

    init {
        setCornerRadiusDp(WIDGET_CORNER_RADIUS_DP)
        LayoutInflater.from(context).inflate(R.layout.view_lite_widget, this, true)

        tvClock = findViewById(R.id.tv_widget_clock)
        tvDate = findViewById(R.id.tv_widget_date)
        tvBattery = findViewById(R.id.tv_widget_battery)
        tvRam = findViewById(R.id.tv_widget_ram)
        btnControlCenter = findViewById(R.id.btn_open_control_center)
        btnSettings = findViewById(R.id.btn_open_settings)

        updateClockAndDate()
        refreshRamInfo()
    }

    fun setOnControlCenterClickListener(listener: () -> Unit) {
        btnControlCenter.setOnClickListener { listener() }
    }

    fun setOnSettingsClickListener(listener: () -> Unit) {
        btnSettings.setOnClickListener { listener() }
    }

    fun register() {
        if (receiversRegistered) return
        val timeFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            timeReceiver,
            timeFilter,
            ContextCompat.RECEIVER_EXPORTED
        )

        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val stickyBattery = ContextCompat.registerReceiver(
            context,
            batteryReceiver,
            batteryFilter,
            ContextCompat.RECEIVER_EXPORTED
        )
        if (stickyBattery != null) {
            updateBattery(stickyBattery)
        }

        receiversRegistered = true
        updateClockAndDate()
    }

    fun unregister() {
        if (!receiversRegistered) return
        try {
            context.unregisterReceiver(timeReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
        receiversRegistered = false
    }

    /**
     * Called on-demand from HomeActivity.onResume() to avoid background polling.
     */
    fun refreshRamInfo() {
        activityManager.getMemoryInfo(memoryInfo)
        val freeMb = memoryInfo.availMem / (1024L * 1024L)
        val formatted = if (freeMb >= 1024L) {
            String.format(Locale.getDefault(), "%.1f GB", freeMb / 1024.0)
        } else {
            "$freeMb MB"
        }
        tvRam.text = context.getString(R.string.widget_ram_free, formatted)
    }

    private fun updateClockAndDate() {
        val now = Date()
        val locale = Locale.getDefault()
        tvClock.text = SimpleDateFormat("HH:mm", locale).format(now)
        tvDate.text = SimpleDateFormat("EEE, d MMM", locale).format(now)
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        tvBattery.text = if (isCharging) {
            context.getString(R.string.widget_battery_charging, pct)
        } else {
            context.getString(R.string.widget_battery_level, pct)
        }
    }

    companion object {
        private const val WIDGET_CORNER_RADIUS_DP = 28f
    }
}
