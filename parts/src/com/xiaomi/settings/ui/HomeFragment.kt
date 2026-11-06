/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.ui

import android.app.Fragment
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView

import androidx.core.content.ContextCompat

import androidx.preference.PreferenceManager

import com.xiaomi.settings.PartsActivity
import com.xiaomi.settings.R
import com.xiaomi.settings.thermal.PerAppProfileStore
import com.xiaomi.settings.thermal.PerAppThermalActivity
import com.xiaomi.settings.thermal.ThermalProfileFragment
import com.xiaomi.settings.touchsampling.TouchSamplingFragment
import com.xiaomi.settings.turbocharging.ChargeController
import com.xiaomi.settings.turbocharging.TurboChargingFragment
import com.xiaomi.settings.utils.FileUtils
import java.io.BufferedReader
import java.io.FileReader

class HomeFragment : Fragment() {

    interface Navigator {
        fun onNavigate(tab: Int)
    }

    private var navigator: Navigator? = null
    private lateinit var prefs: SharedPreferences

    private lateinit var tvThermalStatus: TextView
    private lateinit var tvThermalLabel: TextView
    private lateinit var cardThermal: View
    private lateinit var thermalChip: View
    private lateinit var ivThermalIcon: ImageView
    private lateinit var ivThermalArrow: ImageView
    private lateinit var tvChargingStatus: TextView
    private lateinit var tvCoresStatus: TextView
    private lateinit var tvPerAppStatus: TextView
    private lateinit var tvTouchStatus: TextView

    private lateinit var tvBatteryHint: TextView
    private lateinit var tvBatteryState: TextView
    private lateinit var ivBatteryState: ImageView
    private lateinit var tvBatteryLevel: TextView
    private lateinit var tvBatteryPower: TextView
    private lateinit var pbBatteryLevel: ProgressBar
    private lateinit var statTemperature: View
    private lateinit var statCurrent: View
    private lateinit var statVoltage: View
    private lateinit var tvHealthValue: TextView
    private lateinit var tvHealthCapacityOf: TextView
    private lateinit var pbHealth: ProgressBar
    private lateinit var tvHealthCapacity: TextView
    private lateinit var tvHealthCycles: TextView
    private lateinit var tvHealthGauge: TextView

    private val batteryHandler = Handler(Looper.getMainLooper())
    private val batteryTick = object : Runnable {
        override fun run() {
            refreshBattery()
            batteryHandler.postDelayed(this, BATTERY_REFRESH_MS)
        }
    }

    override fun onAttach(activity: android.app.Activity) {
        super.onAttach(activity)
        navigator = activity as? Navigator
    }

    override fun onDetach() {
        navigator = null
        super.onDetach()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        prefs = PreferenceManager.getDefaultSharedPreferences(activity)

        tvThermalStatus = view.findViewById(R.id.tv_thermal_status)
        tvThermalLabel = view.findViewById(R.id.tv_thermal_label)
        cardThermal = view.findViewById(R.id.card_thermal)
        thermalChip = view.findViewById(R.id.home_thermal_chip)
        ivThermalIcon = view.findViewById(R.id.iv_thermal_icon)
        ivThermalArrow = view.findViewById(R.id.iv_thermal_arrow)
        tvChargingStatus = view.findViewById(R.id.tv_charging_status)
        tvCoresStatus = view.findViewById(R.id.tv_cores_status)
        tvPerAppStatus = view.findViewById(R.id.tv_perapp_status)
        tvTouchStatus = view.findViewById(R.id.tv_touch_status)

        view.findViewById<View>(R.id.card_thermal).setOnClickListener {
            navigator?.onNavigate(PartsActivity.TAB_THERMAL)
        }
        tvBatteryHint = view.findViewById(R.id.tv_battery_hint)
        tvBatteryState = view.findViewById(R.id.tv_battery_state)
        ivBatteryState = view.findViewById(R.id.iv_battery_state)
        tvBatteryLevel = view.findViewById(R.id.tv_battery_level)
        tvBatteryPower = view.findViewById(R.id.tv_battery_power)
        pbBatteryLevel = view.findViewById(R.id.pb_battery_level)
        statTemperature = view.findViewById(R.id.stat_temperature)
        statCurrent = view.findViewById(R.id.stat_current)
        statVoltage = view.findViewById(R.id.stat_voltage)
        tvHealthValue = view.findViewById(R.id.tv_health_value)
        tvHealthCapacityOf = view.findViewById(R.id.tv_health_capacity_of)
        pbHealth = view.findViewById(R.id.pb_health)
        tvHealthCapacity = view.findViewById(R.id.tv_health_capacity)
        tvHealthCycles = view.findViewById(R.id.tv_health_cycles)
        tvHealthGauge = view.findViewById(R.id.tv_health_gauge)
        setStatLabel(statTemperature, R.string.battery_stat_temperature)
        setStatLabel(statCurrent, R.string.battery_stat_current)
        setStatLabel(statVoltage, R.string.battery_stat_voltage)

        view.findViewById<View>(R.id.card_battery).setOnClickListener {
            navigator?.onNavigate(PartsActivity.TAB_CHARGING)
        }
        view.findViewById<View>(R.id.card_charging).setOnClickListener {
            navigator?.onNavigate(PartsActivity.TAB_CHARGING)
        }
        view.findViewById<View>(R.id.card_cores).setOnClickListener {
            navigator?.onNavigate(PartsActivity.TAB_CPU)
        }
        view.findViewById<View>(R.id.card_perapp).setOnClickListener {
            startActivity(Intent(activity, PerAppThermalActivity::class.java))
        }
        view.findViewById<View>(R.id.card_touch).setOnClickListener {
            navigator?.onNavigate(PartsActivity.TAB_HTSR)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
        refreshBatteryHealth()
        batteryHandler.removeCallbacks(batteryTick)
        batteryHandler.post(batteryTick)
    }

    override fun onPause() {
        super.onPause()
        batteryHandler.removeCallbacks(batteryTick)
    }

    private fun refreshBattery() {
        val ctx = activity ?: return
        val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return
        val manager = ctx.getSystemService(BatteryManager::class.java)

        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN)
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val bypass = plugged && ChargeController.isBypassSupported() &&
                ChargeController.isBypassEnabled()

        val state = when {
            bypass -> BatteryState.BYPASS
            status == BatteryManager.BATTERY_STATUS_FULL -> BatteryState.FULL
            status == BatteryManager.BATTERY_STATUS_CHARGING -> BatteryState.CHARGING
            plugged -> BatteryState.NOT_CHARGING
            else -> BatteryState.DISCHARGING
        }

        tvBatteryLevel.text = if (percent >= 0) {
            getString(R.string.battery_value_level, percent)
        } else {
            getString(R.string.battery_value_unknown)
        }
        pbBatteryLevel.progress = percent.coerceIn(0, 100)

        tvBatteryState.setText(when (state) {
            BatteryState.CHARGING -> R.string.battery_state_charging
            BatteryState.BYPASS -> R.string.battery_state_bypass
            BatteryState.FULL -> R.string.battery_state_full
            BatteryState.NOT_CHARGING -> R.string.battery_state_not_charging
            BatteryState.DISCHARGING -> R.string.battery_state_discharging
        })
        ivBatteryState.setImageResource(
            if (state == BatteryState.CHARGING || state == BatteryState.BYPASS) {
                R.drawable.ic_m3_bolt
            } else {
                R.drawable.ic_m3_battery
            })

        tvBatteryHint.text = when (state) {
            BatteryState.CHARGING -> {
                val remaining = manager?.computeChargeTimeRemaining() ?: -1L
                if (remaining > 0) {
                    getString(R.string.battery_hint_full_in, formatDuration(remaining))
                } else {
                    getString(R.string.battery_hint_charging)
                }
            }
            BatteryState.BYPASS -> getString(R.string.battery_hint_bypass)
            BatteryState.FULL -> getString(R.string.battery_hint_full)
            BatteryState.NOT_CHARGING -> getString(R.string.battery_hint_not_charging)
            BatteryState.DISCHARGING -> getString(R.string.battery_hint_discharging)
        }

        val temperature = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        setStatValue(statTemperature, if (temperature != Int.MIN_VALUE) {
            getString(R.string.battery_value_temperature, temperature / 10f)
        } else null)

        val voltageMv = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val volts = if (voltageMv > 0) voltageMv / 1000f else -1f
        setStatValue(statVoltage, if (volts > 0) {
            getString(R.string.battery_value_voltage, volts)
        } else null)

        val currentUa = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?: Int.MIN_VALUE
        val amps = if (currentUa != Int.MIN_VALUE) Math.abs(currentUa) / 1_000_000f else -1f
        val sign = when (state) {
            BatteryState.CHARGING -> "+"
            BatteryState.DISCHARGING -> "\u2212"
            else -> ""
        }
        setStatValue(statCurrent, if (amps >= 0) {
            getString(R.string.battery_value_current, sign, amps)
        } else null)

        val showPower = amps > 0 && volts > 0 &&
                (state == BatteryState.CHARGING || state == BatteryState.DISCHARGING)
        tvBatteryPower.text = if (showPower) {
            getString(R.string.battery_value_power, amps * volts)
        } else ""
    }

    /**
     * Health is the remaining full charge capacity against the design capacity, both read
     * from the fuel gauge. The gauge's own state of health is shown next to it, falling back
     * to the health HAL when the gauge does not report one.
     */
    private fun refreshBatteryHealth() {
        val ctx = activity ?: return
        val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = ctx.getSystemService(BatteryManager::class.java)
        val unknown = getString(R.string.battery_value_unknown)

        val fullMah = readBmsInt(BMS_CHARGE_FULL).let { if (it > 0) it / 1000 else -1 }
        val designMah = readBmsInt(BMS_CHARGE_FULL_DESIGN).let { if (it > 0) it / 1000 else -1 }
        val capacityHealth = if (fullMah > 0 && designMah > 0) {
            Math.round(fullMah * 100f / designMah).coerceIn(1, 100)
        } else -1

        var gaugeHealth = readBmsInt(BMS_SOH)
        if (gaugeHealth !in 1..100) {
            gaugeHealth = try {
                manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATE_OF_HEALTH)
                    ?: Int.MIN_VALUE
            } catch (e: Exception) {
                Int.MIN_VALUE
            }
        }
        val gaugeValid = gaugeHealth in 1..100

        var cycles = readBmsInt(BMS_CYCLE_COUNT)
        if (cycles < 0) {
            cycles = battery?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1
        }

        val mainHealth = when {
            capacityHealth > 0 -> capacityHealth
            gaugeValid -> gaugeHealth
            else -> -1
        }
        tvHealthValue.text = if (mainHealth > 0) {
            getString(R.string.battery_value_health_percent, mainHealth)
        } else {
            healthLabel(battery?.getIntExtra(BatteryManager.EXTRA_HEALTH,
                BatteryManager.BATTERY_HEALTH_UNKNOWN) ?: BatteryManager.BATTERY_HEALTH_UNKNOWN)
                ?: unknown
        }
        pbHealth.visibility = if (mainHealth > 0) View.VISIBLE else View.GONE
        pbHealth.progress = mainHealth.coerceIn(0, 100)

        if (fullMah > 0 && designMah > 0) {
            tvHealthCapacityOf.text = getString(R.string.battery_health_capacity_of,
                fullMah, designMah)
            tvHealthCapacityOf.visibility = View.VISIBLE
        } else {
            tvHealthCapacityOf.visibility = View.GONE
        }

        tvHealthCapacity.text =
            if (fullMah > 0) getString(R.string.battery_value_mah, fullMah) else unknown
        tvHealthCycles.text =
            if (cycles >= 0) getString(R.string.battery_value_cycles, cycles) else unknown
        tvHealthGauge.text =
            if (gaugeValid) getString(R.string.battery_value_health_percent, gaugeHealth)
            else unknown
    }

    private fun readBmsInt(path: String): Int {
        if (!FileUtils.isFileReadable(path)) return -1
        return FileUtils.readOneLine(path)?.trim()?.toIntOrNull() ?: -1
    }

    private fun healthLabel(health: Int): String? = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> getString(R.string.battery_health_good)
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> getString(R.string.battery_health_overheat)
        BatteryManager.BATTERY_HEALTH_DEAD -> getString(R.string.battery_health_dead)
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE ->
            getString(R.string.battery_health_over_voltage)
        BatteryManager.BATTERY_HEALTH_COLD -> getString(R.string.battery_health_cold)
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE ->
            getString(R.string.battery_health_failure)
        else -> null
    }

    private fun formatDuration(millis: Long): String {
        val totalMinutes = Math.max(1L, (millis + 59_999L) / 60_000L)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) {
            getString(R.string.battery_duration_hours, hours.toInt(), minutes.toInt())
        } else {
            getString(R.string.battery_duration_minutes, minutes.toInt())
        }
    }

    private fun setStatLabel(stat: View, labelRes: Int) {
        stat.findViewById<TextView>(R.id.tv_stat_label).setText(labelRes)
    }

    private fun setStatValue(stat: View, value: String?) {
        stat.findViewById<TextView>(R.id.tv_stat_value).text =
            value ?: getString(R.string.battery_value_unknown)
    }

    private enum class BatteryState { CHARGING, BYPASS, FULL, NOT_CHARGING, DISCHARGING }

    private fun refreshStatuses() {
        val activity = activity ?: return

        val profile = FileUtils.readLineInt(ThermalProfileFragment.THERMAL_PROFILE_PATH)
        tvThermalStatus.text = when (profile) {
            ThermalProfileFragment.THERMAL_PROFILE_DEFAULT ->
                getString(R.string.thermalprofile_default)
            ThermalProfileFragment.THERMAL_PROFILE_MPERFORMANCE ->
                getString(R.string.thermalprofile_performance)
            ThermalProfileFragment.THERMAL_PROFILE_MBATTERY ->
                getString(R.string.thermalprofile_battery)
            ThermalProfileFragment.THERMAL_PROFILE_MGAME ->
                getString(R.string.thermalprofile_game)
            else -> getString(R.string.thermalprofile_unknown)
        }
        applyThermalTint(profile)

        val turbo = prefs.getBoolean(TurboChargingFragment.PREF_TURBO_ENABLED, false)
        val bypassState = readBypassState()
        val bypassText = when {
            bypassState == null -> getString(R.string.home_bypass_unavailable)
            bypassState -> getString(R.string.home_bypass_on)
            else -> getString(R.string.home_bypass_off)
        }
        tvChargingStatus.text = getString(
            if (turbo) R.string.home_charging_on else R.string.home_charging_off
        ) + " · " + bypassText

        var online = 0
        for (i in 0..7) {
            if (isCoreOnline(i)) online++
        }
        tvCoresStatus.text = getString(R.string.home_cores_status, online, 8)

        if (PerAppProfileStore.isEnabled(activity)) {
            val count = PerAppProfileStore.count(activity)
            tvPerAppStatus.text = getString(R.string.perapp_status_on_summary, count)
        } else {
            tvPerAppStatus.text = getString(R.string.perapp_status_off)
        }

        val touchPrefs = activity.getSharedPreferences(
            TouchSamplingFragment.SHARED_HTSR, android.content.Context.MODE_PRIVATE)
        val touchMain = touchPrefs.getBoolean(TouchSamplingFragment.PREF_HTSR_STATE, false)
        val touchAuto = touchPrefs.getBoolean(TouchSamplingFragment.PREF_HTSR_AUTO, true)
        when {
            touchMain -> tvTouchStatus.text = getString(R.string.home_touch_on)
            touchAuto -> {
                val count = PreferenceManager.getDefaultSharedPreferences(activity)
                    .getStringSet(TouchSamplingFragment.PREF_HTSR_AUTO_APPS, emptySet())?.size ?: 0
                tvTouchStatus.text = getString(R.string.home_touch_auto, count)
            }
            else -> tvTouchStatus.text = getString(R.string.home_touch_off)
        }
    }

    /** Paints the hero card with the same per-profile palette as the Thermal page's current-mode card. */
    private fun applyThermalTint(profile: Int) {
        val ctx = activity ?: return
        val container = ContextCompat.getColor(ctx,
            ThermalProfileFragment.profileContainers[profile]
                ?: R.color.thermal_mode_default_container)
        val onColor = ContextCompat.getColor(ctx,
            ThermalProfileFragment.profileOnColors[profile]
                ?: R.color.thermal_mode_default_on)
        val radius = resources.getDimensionPixelSize(R.dimen.m3_corner_hero).toFloat()

        cardThermal.background = RippleDrawable(
            ColorStateList.valueOf((onColor and 0x00FFFFFF) or HERO_RIPPLE_ALPHA),
            GradientDrawable().apply { setColor(container); cornerRadius = radius },
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius })

        thermalChip.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((onColor and 0x00FFFFFF) or ThermalProfileFragment.ICON_CHIP_SCRIM_ALPHA)
        }
        ivThermalIcon.setImageResource(
            ThermalProfileFragment.profileIcons[profile] ?: R.drawable.ic_thermal_default)
        val tint = ColorStateList.valueOf(onColor)
        ivThermalIcon.imageTintList = tint
        ivThermalArrow.imageTintList = tint
        tvThermalLabel.setTextColor(onColor)
        tvThermalStatus.setTextColor(onColor)
    }

    private fun isCoreOnline(core: Int): Boolean {
        return try {
            val path = "/sys/devices/system/cpu/cpu$core/online"
            FileUtils.readLineInt(path) == 1
        } catch (e: Exception) {
            false
        }
    }

    private fun readBypassState(): Boolean? {
        return try {
            BufferedReader(FileReader(TurboChargingFragment.BYPASS_CHARGING_FILE)).use { reader ->
                val line = reader.readLine() ?: return null
                val parts = line.trim().split("\\s+".toRegex())
                if (parts.size > 1) parts[1] == "1" else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val HERO_RIPPLE_ALPHA = 0x33000000
        const val BATTERY_REFRESH_MS = 2000L
        const val BMS_SOH = "/sys/class/power_supply/bms/soh"
        const val BMS_CYCLE_COUNT = "/sys/class/power_supply/bms/cycle_count"
        const val BMS_CHARGE_FULL = "/sys/class/power_supply/bms/charge_full"
        const val BMS_CHARGE_FULL_DESIGN = "/sys/class/power_supply/bms/charge_full_design"
    }
}
