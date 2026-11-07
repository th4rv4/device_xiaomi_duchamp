/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.os.BatteryManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.xiaomi.settings.PartsActivity
import com.xiaomi.settings.R

/**
 * Home screen charger widget (4x2). It never runs in the background on its own: it updates
 * when the charger is plugged in or out (TurboChargingService forwards those, since they can't
 * be received from the manifest), when tapped, and about once a minute while charging through
 * a non-wakeup alarm that is cancelled as soon as the charger is unplugged.
 */
open class ChargerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> updateAll(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDisabled(context: Context) {
        // Runs when the last widget of this size goes; the other size may still be placed.
        updateAll(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.xiaomi.settings.action.CHARGER_WIDGET_REFRESH"
        private const val REFRESH_MS = 60_000L

        @JvmStatic
        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val full = manager.getAppWidgetIds(ComponentName(app, ChargerWidgetProvider::class.java))
            val compact = manager.getAppWidgetIds(
                ComponentName(app, ChargerWidgetCompactProvider::class.java))

            if (full.isEmpty() && compact.isEmpty()) {
                cancelRefresh(app)
                return
            }

            val status = ChargerReader.read()
            val battery = readBattery(app)
            if (full.isNotEmpty()) manager.updateAppWidget(full, buildFull(app, status, battery))
            if (compact.isNotEmpty()) {
                manager.updateAppWidget(compact, buildCompact(app, status, battery))
            }

            if (status.online) scheduleRefresh(app) else cancelRefresh(app)
        }

        private class Battery(val level: Int, val tempDeci: Int)

        private fun readBattery(context: Context): Battery {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val bm = context.getSystemService(BatteryManager::class.java)
            val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            val temp = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?: Int.MIN_VALUE
            return Battery(level, temp)
        }

        private fun buildFull(context: Context, s: ChargerStatus, b: Battery): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_charger)
            bindCommon(context, v, s)
            v.setTextViewText(R.id.widget_hint, context.getString(s.hintRes))

            if (!s.online) {
                v.setTextViewText(R.id.widget_power, context.getString(R.string.charger_not_connected))
                v.setTextViewTextSize(R.id.widget_power, TypedValue.COMPLEX_UNIT_SP, 24f)
                v.setViewVisibility(R.id.widget_power_label, View.GONE)
                setStat(v, R.id.widget_stat1_label, R.id.widget_stat1_value,
                    context.getString(R.string.widget_stat_battery), level(context, b))
                setStat(v, R.id.widget_stat2_label, R.id.widget_stat2_value,
                    context.getString(R.string.widget_stat_battery_temp), batteryTemp(context, b))
                v.setViewVisibility(R.id.widget_stat3, View.GONE)
                v.setViewVisibility(R.id.widget_stat4, View.GONE)
                return v
            }

            v.setTextViewText(R.id.widget_power, watts(context, s))
            v.setTextViewTextSize(R.id.widget_power, TypedValue.COMPLEX_UNIT_SP, 38f)
            v.setViewVisibility(R.id.widget_power_label,
                if (s.watts >= 0f) View.VISIBLE else View.GONE)
            setStat(v, R.id.widget_stat1_label, R.id.widget_stat1_value,
                context.getString(R.string.charger_stat_voltage), volts(context, s))
            setStat(v, R.id.widget_stat2_label, R.id.widget_stat2_value,
                context.getString(R.string.charger_stat_current), amps(context, s))
            v.setViewVisibility(R.id.widget_stat3, View.VISIBLE)
            v.setViewVisibility(R.id.widget_stat4, View.VISIBLE)
            setStat(v, R.id.widget_stat3_label, R.id.widget_stat3_value,
                context.getString(R.string.widget_stat_port),
                temp(context, if (s.portTempDeci > 0) s.portTempDeci / 10f else -1f))
            setStat(v, R.id.widget_stat4_label, R.id.widget_stat4_value,
                context.getString(R.string.widget_stat_chip),
                if (s.pumpActive) temp(context, if (s.chipTemp > 0) s.chipTemp.toFloat() else -1f)
                else context.getString(R.string.charger_chip_idle))
            return v
        }

        private fun buildCompact(context: Context, s: ChargerStatus, b: Battery): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_charger_compact)
            bindCommon(context, v, s)

            if (!s.online) {
                v.setTextViewText(R.id.widget_power, context.getString(R.string.charger_not_connected))
                v.setTextViewTextSize(R.id.widget_power, TypedValue.COMPLEX_UNIT_SP, 18f)
                v.setTextViewText(R.id.widget_sub,
                    context.getString(R.string.widget_battery_temp_line, batteryTemp(context, b)))
            } else {
                v.setTextViewText(R.id.widget_power, watts(context, s))
                v.setTextViewTextSize(R.id.widget_power, TypedValue.COMPLEX_UNIT_SP, 30f)
                v.setTextViewText(R.id.widget_sub, context.getString(
                    R.string.widget_volts_amps_line, volts(context, s), amps(context, s)))
            }

            v.setTextViewText(R.id.widget_battery_value, level(context, b))
            v.setProgressBar(R.id.widget_battery_bar, 100, b.level.coerceIn(0, 100), false)
            v.setColorStateList(R.id.widget_battery_bar, "setProgressTintList",
                ColorStateList.valueOf(context.getColor(
                    if (s.online) R.color.thermal_mode_default_container else R.color.m3_on_surface)))
            return v
        }

        /** Header chip, speed pill and click targets, shared by both sizes. */
        private fun bindCommon(context: Context, v: RemoteViews, s: ChargerStatus) {
            val fast = s.online && s.pumpActive
            v.setInt(R.id.widget_chip, "setBackgroundResource",
                if (s.online) R.drawable.widget_chip_active else R.drawable.widget_chip_idle)
            v.setInt(R.id.widget_chip_icon, "setColorFilter", context.getColor(
                if (s.online) R.color.thermal_mode_default_on else R.color.m3_on_surface))

            if (s.online) {
                v.setViewVisibility(R.id.widget_speed, View.VISIBLE)
                v.setTextViewText(R.id.widget_speed, context.getString(
                    if (fast) R.string.charger_speed_fast else R.string.charger_speed_standard))
                v.setInt(R.id.widget_speed, "setBackgroundResource",
                    if (fast) R.drawable.widget_pill_fast else R.drawable.widget_pill_standard)
                v.setTextColor(R.id.widget_speed, context.getColor(
                    if (fast) R.color.thermal_mode_default_on else R.color.m3_on_surface))
            } else {
                v.setViewVisibility(R.id.widget_speed, View.GONE)
            }

            // Tapping the widget refreshes it; tapping the header opens the charging page.
            v.setOnClickPendingIntent(R.id.widget_root, refreshIntent(context))
            v.setOnClickPendingIntent(R.id.widget_header, openIntent(context))
        }

        private fun setStat(v: RemoteViews, labelId: Int, valueId: Int, label: String, value: String) {
            v.setTextViewText(labelId, label)
            v.setTextViewText(valueId, value)
        }

        private fun unknown(context: Context) = context.getString(R.string.battery_value_unknown)

        private fun watts(context: Context, s: ChargerStatus) = if (s.watts >= 0f)
            context.getString(R.string.charger_value_power, s.watts) else unknown(context)

        private fun volts(context: Context, s: ChargerStatus) = if (s.volts > 0f)
            context.getString(R.string.charger_value_voltage, s.volts) else unknown(context)

        private fun amps(context: Context, s: ChargerStatus) = if (s.amps >= 0f)
            context.getString(R.string.charger_value_current, s.amps) else unknown(context)

        private fun temp(context: Context, celsius: Float) = if (celsius > 0f)
            context.getString(R.string.charger_value_temperature, celsius) else unknown(context)

        private fun batteryTemp(context: Context, b: Battery) =
            temp(context, if (b.tempDeci != Int.MIN_VALUE) b.tempDeci / 10f else -1f)

        private fun level(context: Context, b: Battery) = if (b.level >= 0)
            context.getString(R.string.widget_value_percent, b.level) else unknown(context)

        private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ChargerWidgetProvider::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        private fun openIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 1,
            Intent(context, PartsActivity::class.java)
                .putExtra(PartsActivity.EXTRA_OPEN_TAB, PartsActivity.TAB_CHARGING)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        private fun scheduleRefresh(context: Context) {
            // Non-wakeup and inexact: it never wakes the phone, and if the screen is off it
            // waits until the phone is awake anyway.
            context.getSystemService(AlarmManager::class.java)?.set(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + REFRESH_MS,
                refreshIntent(context)
            )
        }

        private fun cancelRefresh(context: Context) {
            context.getSystemService(AlarmManager::class.java)?.cancel(refreshIntent(context))
        }
    }
}

/** Compact 2x2 size; all of the work happens in [ChargerWidgetProvider.updateAll]. */
class ChargerWidgetCompactProvider : ChargerWidgetProvider()
