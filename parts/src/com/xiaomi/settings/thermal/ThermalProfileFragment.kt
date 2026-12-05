/*
 * Copyright (C) 2024 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.app.Fragment
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.xiaomi.settings.R
import com.xiaomi.settings.utils.ChangeToast
import com.xiaomi.settings.utils.FileUtils
import com.xiaomi.settings.thermal.PerAppProfileStore

class ThermalProfileFragment : Fragment(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var mSharedPrefs: SharedPreferences

    private lateinit var mHeroCard: View
    private lateinit var mTvProfileName: TextView
    private lateinit var mTvModeLabel: TextView
    private lateinit var mIconChip: View
    private lateinit var mIvCardIcon: ImageView
    private lateinit var mTempStrip: View
    private lateinit var mTvDeviceTempLabel: TextView
    private lateinit var mTvDeviceTemp: TextView

    private val mTempHandler = Handler(Looper.getMainLooper())
    private val mTempTick = object : Runnable {
        override fun run() {
            refreshDeviceTemp()
            mTempHandler.postDelayed(this, TEMP_REFRESH_MS)
        }
    }

    private class ModeCard(
        val card: View,
        val icon: ImageView,
        val label: TextView,
        val check: ImageView
    )

    private lateinit var mCards: Map<Int, ModeCard>

    private lateinit var mSwitchAutoMode: Switch

    private lateinit var mCardPerApp: View
    private lateinit var mTvPerAppCount: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_thermal_profile, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(activity)

        mHeroCard      = view.findViewById(R.id.card_current_mode)
        mTvProfileName = view.findViewById(R.id.tv_current_profile_name)
        mTvModeLabel   = view.findViewById(R.id.tv_current_mode_label)
        mIconChip      = view.findViewById(R.id.icon_chip)
        mIvCardIcon    = view.findViewById(R.id.iv_current_mode_icon)
        mTempStrip     = view.findViewById(R.id.temp_strip)
        mTvDeviceTempLabel = view.findViewById(R.id.tv_device_temp_label)
        mTvDeviceTemp  = view.findViewById(R.id.tv_device_temp)

        mCards = mapOf(
            THERMAL_PROFILE_DEFAULT to ModeCard(
                view.findViewById(R.id.card_default),
                view.findViewById(R.id.icon_default),
                view.findViewById(R.id.label_default),
                view.findViewById(R.id.check_default)
            ),
            THERMAL_PROFILE_MPERFORMANCE to ModeCard(
                view.findViewById(R.id.card_performance),
                view.findViewById(R.id.icon_performance),
                view.findViewById(R.id.label_performance),
                view.findViewById(R.id.check_performance)
            ),
            THERMAL_PROFILE_MBATTERY to ModeCard(
                view.findViewById(R.id.card_battery),
                view.findViewById(R.id.icon_battery),
                view.findViewById(R.id.label_battery),
                view.findViewById(R.id.check_battery)
            ),
            THERMAL_PROFILE_MGAME to ModeCard(
                view.findViewById(R.id.card_game),
                view.findViewById(R.id.icon_game),
                view.findViewById(R.id.label_game),
                view.findViewById(R.id.check_game)
            )
        )

        mSwitchAutoMode = view.findViewById(R.id.switch_auto_mode)
        mSwitchAutoMode.isChecked = mSharedPrefs.getBoolean(PREF_AUTO_MODE, false)
        mSwitchAutoMode.setOnCheckedChangeListener { _, checked ->
            mSharedPrefs.edit().putBoolean(PREF_AUTO_MODE, checked).apply()
            val serviceIntent = Intent(activity, ThermalAutoModeService::class.java)
            if (checked) activity.startService(serviceIntent)
            else         activity.stopService(serviceIntent)
        }

        mCardPerApp = view.findViewById(R.id.card_per_app)
        mTvPerAppCount = view.findViewById(R.id.tv_per_app_count)
        mCardPerApp.setOnClickListener {
            activity.startActivity(Intent(activity, PerAppThermalActivity::class.java))
        }

        mCards.forEach { (profile, modeCard) ->
            modeCard.card.setOnClickListener { selectProfile(profile) }
        }

        syncFromSysfs()
    }

    override fun onResume() {
        super.onResume()
        syncFromSysfs()
        updatePerAppUi()
        mSharedPrefs.registerOnSharedPreferenceChangeListener(this)
        mTempHandler.removeCallbacks(mTempTick)
        mTempHandler.post(mTempTick)
    }

    override fun onPause() {
        super.onPause()
        mSharedPrefs.unregisterOnSharedPreferenceChangeListener(this)
        mTempHandler.removeCallbacks(mTempTick)
    }

    /** Xiaomi's combined skin temperature estimate, in millidegrees Celsius. */
    private fun refreshDeviceTemp() {
        val milli = FileUtils.readOneLine(DEVICE_TEMP_PATH)?.trim()?.toIntOrNull()
        mTvDeviceTemp.text = if (milli != null && milli > 0) {
            getString(R.string.battery_value_temperature, milli / 1000f)
        } else {
            getString(R.string.battery_value_unknown)
        }
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == PREF_THERMAL_PROFILE) {
        val profile = prefs.getString(PREF_THERMAL_PROFILE, THERMAL_PROFILE_DEFAULT.toString())
                ?.toIntOrNull() ?: THERMAL_PROFILE_DEFAULT
            updateUi(profile)
        }
    }

    private fun updatePerAppUi() {
        val enabled = PerAppProfileStore.isEnabled(activity)
        val count = PerAppProfileStore.count(activity)
        mTvPerAppCount.text = if (enabled && count > 0) {
            activity.getString(R.string.perapp_status_on_summary, count)
        } else {
            activity.getString(R.string.perapp_status_off)
        }
    }

    private fun selectProfile(profile: Int) {
        val previous = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
        FileUtils.writeLine(THERMAL_PROFILE_PATH, profile)
        mSharedPrefs.edit().putString(PREF_THERMAL_PROFILE, profile.toString()).apply()
        updateUi(profile)
        if (previous != profile) ChangeToast.thermal(activity, profile)
    }

    private fun syncFromSysfs() {
        val current = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
        if (mSharedPrefs.getString(PREF_THERMAL_PROFILE, null) != current.toString()) {
            mSharedPrefs.edit().putString(PREF_THERMAL_PROFILE, current.toString()).apply()
        }
        updateUi(current)
    }

    private fun updateUi(activeProfile: Int) {
        val density = resources.displayMetrics.density

        val containerRes = profileContainers[activeProfile]
            ?: R.color.thermal_mode_default_container
        val onColorRes = profileOnColors[activeProfile]
            ?: R.color.thermal_mode_default_on
        val container = ContextCompat.getColor(activity, containerRes)
        val onColor = ContextCompat.getColor(activity, onColorRes)

        val heroRadius = resources.getDimensionPixelSize(R.dimen.m3_corner_hero)
        mHeroCard.background = tonalBackground(container, heroRadius, 0, 0)
        mTvProfileName.text = getString(profileNames[activeProfile] ?: R.string.thermalprofile_unknown)
        mTvProfileName.setTextColor(onColor)
        mTvModeLabel.setTextColor(onColor)
        mTvModeLabel.alpha = 0.75f
        mIvCardIcon.setImageResource(profileIcons[activeProfile] ?: R.drawable.ic_thermal_default)
        mIvCardIcon.imageTintList = ColorStateList.valueOf(onColor)

        mIconChip.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((onColor and 0x00FFFFFF) or ICON_CHIP_SCRIM_ALPHA)
        }

        mTempStrip.background = GradientDrawable().apply {
            cornerRadius = resources.getDimensionPixelSize(R.dimen.m3_corner_tile).toFloat()
            setColor((onColor and 0x00FFFFFF) or TEMP_STRIP_SCRIM_ALPHA)
        }
        mTvDeviceTempLabel.setTextColor(onColor)
        mTvDeviceTempLabel.alpha = 0.8f
        mTvDeviceTemp.setTextColor(onColor)

        val surfaceContainer = ContextCompat.getColor(activity, R.color.m3_surface_container_high)
        val outlineVariant = ContextCompat.getColor(activity, R.color.m3_outline_variant)
        val onSurface = ContextCompat.getColor(activity, R.color.m3_on_surface)
        val onSurfaceVariant = ContextCompat.getColor(activity, R.color.m3_on_surface_variant)

        val surface = ContextCompat.getColor(activity, R.color.m3_surface_container)
        val onSecondaryContainer = ContextCompat.getColor(activity, R.color.m3_on_secondary_container)
        val cardRadius = resources.getDimensionPixelSize(R.dimen.m3_corner_card)
        val selectedStroke = (density * 2).toInt()
        val idleStroke = 0

        mCards.forEach { (profile, modeCard) ->
            val selected = profile == activeProfile
            modeCard.icon.imageTintList = ColorStateList.valueOf(onSecondaryContainer)
            modeCard.label.setTextColor(onSurface)
            if (selected) {
                modeCard.card.background = tonalBackground(
                    surfaceContainer, cardRadius, onSurface, selectedStroke)
                modeCard.check.setImageResource(R.drawable.ic_m3_radio_checked)
                modeCard.check.imageTintList = ColorStateList.valueOf(onSurface)
            } else {
                modeCard.card.background = tonalBackground(
                    surface, cardRadius, outlineVariant, idleStroke)
                modeCard.check.setImageResource(R.drawable.ic_m3_radio_unchecked)
                modeCard.check.imageTintList = ColorStateList.valueOf(onSurfaceVariant)
            }
        }
    }

    private fun tonalBackground(fill: Int, radiusPx: Int, stroke: Int, strokeWidthPx: Int): Drawable {
        val content = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusPx.toFloat()
            if (strokeWidthPx > 0) setStroke(strokeWidthPx, stroke)
        }
        val rippleColor = if (strokeWidthPx > 0) stroke else fill
        val ripple = ColorStateList.valueOf((rippleColor and 0x00FFFFFF) or CARD_RIPPLE_ALPHA)
        val mask = GradientDrawable().apply {
            cornerRadius = radiusPx.toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ripple, content, mask)
    }

    companion object {
        const val ICON_CHIP_SCRIM_ALPHA = 0x2E000000
        private const val TEMP_STRIP_SCRIM_ALPHA = 0x1F000000
        private const val TEMP_REFRESH_MS = 2000L
        private const val DEVICE_TEMP_PATH =
            "/sys/class/thermal/thermal_message/board_sensor_temp"
        private const val CARD_RIPPLE_ALPHA = 0x33000000

        const val THERMAL_PROFILE_PATH         = "/sys/class/thermal/thermal_message/sconfig"
        const val PREF_THERMAL_PROFILE         = "thermal_profile"
        const val PREF_AUTO_MODE               = "thermal_auto_mode"
        const val THERMAL_PROFILE_DEFAULT      = 50
        const val THERMAL_PROFILE_MPERFORMANCE = 18
        const val THERMAL_PROFILE_MBATTERY     = 700
        const val THERMAL_PROFILE_MGAME        = 19

        val profileContainers = mapOf(
            THERMAL_PROFILE_DEFAULT      to R.color.thermal_mode_default_container,
            THERMAL_PROFILE_MPERFORMANCE to R.color.thermal_mode_performance_container,
            THERMAL_PROFILE_MBATTERY     to R.color.thermal_mode_battery_container,
            THERMAL_PROFILE_MGAME        to R.color.thermal_mode_game_container
        )

        val profileOnColors = mapOf(
            THERMAL_PROFILE_DEFAULT      to R.color.thermal_mode_default_on,
            THERMAL_PROFILE_MPERFORMANCE to R.color.thermal_mode_performance_on,
            THERMAL_PROFILE_MBATTERY     to R.color.thermal_mode_battery_on,
            THERMAL_PROFILE_MGAME        to R.color.thermal_mode_game_on
        )

        val profileNames = mapOf(
            THERMAL_PROFILE_DEFAULT      to R.string.thermalprofile_default,
            THERMAL_PROFILE_MPERFORMANCE to R.string.thermalprofile_performance,
            THERMAL_PROFILE_MBATTERY     to R.string.thermalprofile_battery,
            THERMAL_PROFILE_MGAME        to R.string.thermalprofile_game
        )

        val profileIcons = mapOf(
            THERMAL_PROFILE_DEFAULT      to R.drawable.ic_thermal_default,
            THERMAL_PROFILE_MPERFORMANCE to R.drawable.ic_thermal_performance,
            THERMAL_PROFILE_MBATTERY     to R.drawable.ic_thermal_battery,
            THERMAL_PROFILE_MGAME        to R.drawable.ic_thermal_gaming
        )
    }
}
