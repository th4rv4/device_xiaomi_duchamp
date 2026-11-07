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
        val status = ChargerReader.read()

        if (!status.online) {
            hint?.setText(R.string.charger_hint_unplugged)
            speed?.visibility = View.GONE
            power.setText(R.string.charger_not_connected)
            power.textSize = 22f
            powerLabel?.visibility = View.GONE
            stats?.visibility = View.GONE
            return
        }

        hint?.setText(status.hintRes)
        speed?.visibility = View.VISIBLE
        speed?.setText(
            if (status.pumpActive) R.string.charger_speed_fast else R.string.charger_speed_standard
        )

        power.textSize = 40f
        val watts = status.watts
        if (watts >= 0f) {
            power.text = context.getString(R.string.charger_value_power, watts)
            powerLabel?.visibility = View.VISIBLE
        } else {
            power.setText(R.string.battery_value_unknown)
            powerLabel?.visibility = View.GONE
        }
        stats?.visibility = View.VISIBLE

        setValue(statVoltage, if (status.volts > 0f)
            context.getString(R.string.charger_value_voltage, status.volts) else null)
        setValue(statCurrent, if (status.amps >= 0f)
            context.getString(R.string.charger_value_current, status.amps) else null)
        setValue(statPort, if (status.portTempDeci > 0)
            context.getString(R.string.charger_value_temperature, status.portTempDeci / 10f)
            else null)

        if (status.pumpActive) {
            setValue(statChip, if (status.chipTemp > 0)
                context.getString(R.string.charger_value_temperature, status.chipTemp.toFloat())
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

    companion object {
        const val REFRESH_MS = 2000L
    }
}
