/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.xiaomi.settings.R
import com.xiaomi.settings.utils.FileUtils

/**
 * Live charger readings for the charging page. It only reads the nodes when [refresh] is
 * called, which the fragment does while the page is visible.
 */
class ChargerCardPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(context, attrs) {

    private var hint: TextView? = null
    private var speed: TextView? = null
    private var power: TextView? = null
    private var powerLabel: TextView? = null
    private var stats: View? = null
    private var statVoltage: View? = null
    private var statCurrent: View? = null
    private var statPort: View? = null
    private var statChip: View? = null

    init {
        layoutResource = R.layout.xp_preference_charger_card
        isSelectable = false
        isPersistent = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.itemView.isClickable = false
        hint = holder.findViewById(R.id.tv_charger_hint) as TextView
        speed = holder.findViewById(R.id.tv_charger_speed) as TextView
        power = holder.findViewById(R.id.tv_charger_power) as TextView
        powerLabel = holder.findViewById(R.id.tv_charger_power_label) as TextView
        stats = holder.findViewById(R.id.charger_stats)
        statVoltage = holder.findViewById(R.id.stat_charger_voltage)
        statCurrent = holder.findViewById(R.id.stat_charger_current)
        statPort = holder.findViewById(R.id.stat_charger_port)
        statChip = holder.findViewById(R.id.stat_charger_chip)
        setLabel(statVoltage, R.string.charger_stat_voltage)
        setLabel(statCurrent, R.string.charger_stat_current)
        setLabel(statPort, R.string.charger_stat_port)
        setLabel(statChip, R.string.charger_stat_chip)
        refresh()
    }

    fun refresh() {
        val power = power ?: return

        if (readInt(USB_ONLINE) != 1) {
            hint?.setText(R.string.charger_hint_unplugged)
            speed?.visibility = View.GONE
            power.setText(R.string.charger_not_connected)
            power.textSize = 22f
            powerLabel?.visibility = View.GONE
            stats?.visibility = View.GONE
            return
        }

        // cp_master/present stays 0 on this kernel even while the pump is charging, so treat
        // the pump as active whenever it reports a real input voltage and current.
        val cpMillivolts = readInt(CP_VBUS)
        val cpMilliamps = readInt(CP_IBUS)
        val pumpActive = readInt(CP_PRESENT) == 1 ||
            (cpMillivolts >= CP_MIN_MV && cpMilliamps >= CP_MIN_MA)
        val type = FileUtils.readOneLine(USB_REAL_TYPE)?.trim().orEmpty().uppercase()
        hint?.setText(
            when {
                pumpActive || FAST_TYPES.any { type.contains(it) } -> R.string.charger_hint_fast
                type == "SDP" || type == "CDP" -> R.string.charger_hint_computer
                type == "DCP" -> R.string.charger_hint_wall
                else -> R.string.charger_hint_generic
            }
        )
        speed?.visibility = View.VISIBLE
        speed?.setText(
            if (pumpActive) R.string.charger_speed_fast else R.string.charger_speed_standard
        )

        // While the charging chip is running it carries the charger input, so its readings
        // are the real ones. The usb nodes read 0 during PD charging.
        val millivolts = if (pumpActive) cpMillivolts else readInt(USB_VOLTAGE)
        val milliamps = if (pumpActive) cpMilliamps else readInt(USB_INPUT_CURRENT)
        val volts = if (millivolts > 0) millivolts / 1000f else -1f
        val amps = if (milliamps >= 0) milliamps / 1000f else -1f

        power.textSize = 40f
        if (volts > 0 && amps >= 0) {
            power.text = context.getString(R.string.charger_value_power, volts * amps)
            powerLabel?.visibility = View.VISIBLE
        } else {
            power.setText(R.string.battery_value_unknown)
            powerLabel?.visibility = View.GONE
        }
        stats?.visibility = View.VISIBLE

        setValue(statVoltage,
            if (volts > 0) context.getString(R.string.charger_value_voltage, volts) else null)
        setValue(statCurrent,
            if (amps >= 0) context.getString(R.string.charger_value_current, amps) else null)

        val portDeci = readInt(USB_CONNECTOR_TEMP)
        setValue(statPort,
            if (portDeci > 0) context.getString(R.string.charger_value_temperature, portDeci / 10f)
            else null)

        if (pumpActive) {
            val chip = readInt(CP_TDIE)
            setValue(statChip,
                if (chip > 0) context.getString(R.string.charger_value_temperature, chip.toFloat())
                else null)
            setSub(statChip, null)
        } else {
            setValue(statChip, context.getString(R.string.charger_chip_idle))
            setSub(statChip, context.getString(R.string.charger_chip_idle_hint))
        }
    }

    private fun setLabel(stat: View?, res: Int) {
        stat?.findViewById<TextView>(R.id.tv_stat_label)?.setText(res)
    }

    private fun setValue(stat: View?, value: String?) {
        stat?.findViewById<TextView>(R.id.tv_stat_value)?.text =
            value ?: context.getString(R.string.battery_value_unknown)
    }

    private fun setSub(stat: View?, value: String?) {
        val sub = stat?.findViewById<TextView>(R.id.tv_stat_sub) ?: return
        sub.text = value
        sub.visibility = if (value == null) View.GONE else View.VISIBLE
    }

    private fun readInt(path: String): Int {
        if (!FileUtils.isFileReadable(path)) return Int.MIN_VALUE
        return FileUtils.readOneLine(path)?.trim()?.toIntOrNull() ?: Int.MIN_VALUE
    }

    companion object {
        const val REFRESH_MS = 2000L

        private const val USB = "/sys/class/power_supply/usb"
        private const val CP = "/sys/class/power_supply/cp_master"

        private const val USB_ONLINE = "$USB/online"
        private const val USB_REAL_TYPE = "$USB/real_type"
        private const val USB_VOLTAGE = "$USB/voltage_now"
        private const val USB_INPUT_CURRENT = "$USB/input_current_now"
        private const val USB_CONNECTOR_TEMP = "$USB/connector_temp"
        private const val CP_PRESENT = "$CP/present"
        private const val CP_VBUS = "$CP/cp_vbus"
        private const val CP_IBUS = "$CP/cp_ibus"
        private const val CP_TDIE = "$CP/cp_tdie"

        private const val CP_MIN_MV = 3000
        private const val CP_MIN_MA = 100

        private val FAST_TYPES = listOf("PD", "HVDCP", "QC")
    }
}
