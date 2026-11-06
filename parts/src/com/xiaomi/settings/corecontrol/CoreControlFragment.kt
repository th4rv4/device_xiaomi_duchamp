/*
 * Copyright (C) 2025 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.corecontrol

import android.app.Fragment
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.xiaomi.settings.R
import java.io.File

/**
 * Core control as a grid of tiles, one per core, coloured by cluster. Each tile shows the
 * current frequency, refreshed only while the page is visible.
 */
class CoreControlFragment : Fragment() {

    private class CoreTile(
        val root: View,
        val name: TextView,
        val toggle: Switch,
        val freq: TextView,
        val unit: TextView,
    )

    private val tiles = arrayOfNulls<CoreTile>(NUM_CORES)
    private lateinit var tvOnline: TextView
    private var binding = false

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_core_control, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvOnline = view.findViewById(R.id.tv_cores_online)
        val grid = view.findViewById<LinearLayout>(R.id.core_grid)
        val inflater = LayoutInflater.from(view.context)
        val gap = resources.getDimensionPixelSize(R.dimen.m3_tile_gap)

        var row: LinearLayout? = null
        for (core in 0 until NUM_CORES) {
            if (core % 2 == 0) {
                val newRow = LinearLayout(view.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                }
                grid.addView(newRow, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (core > 0) topMargin = gap
                })
                row = newRow
            } else {
                row?.addView(Space(view.context), LinearLayout.LayoutParams(gap, 1))
            }
            val root = inflater.inflate(R.layout.item_core_tile, row, false)
            row?.addView(root)
            val tile = CoreTile(
                root,
                root.findViewById(R.id.tv_core_name),
                root.findViewById(R.id.switch_core),
                root.findViewById(R.id.tv_core_freq),
                root.findViewById(R.id.tv_core_unit),
            )
            tile.name.text = getString(R.string.core_tile_name, core)
            tile.toggle.setOnCheckedChangeListener { _, checked ->
                if (!binding) onToggle(core, checked)
            }
            root.setOnClickListener {
                if (tile.toggle.isEnabled) tile.toggle.toggle()
            }
            tiles[core] = tile
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun onToggle(core: Int, online: Boolean) {
        if (!online && !canOffline(core)) {
            Toast.makeText(activity, R.string.core_control_min_little_warning,
                Toast.LENGTH_SHORT).show()
        } else {
            writeFile(onlinePath(core), if (online) "1" else "0")
        }
        refresh()
    }

    private fun refresh() {
        val activity = activity ?: return
        val radius = resources.getDimensionPixelSize(R.dimen.m3_corner_card).toFloat()
        val offlineFill = ContextCompat.getColor(activity, R.color.m3_surface_container)
        val offlineOn = ContextCompat.getColor(activity, R.color.m3_on_surface_variant)
        var onlineCount = 0

        binding = true
        for (core in 0 until NUM_CORES) {
            val tile = tiles[core] ?: continue
            val togglable = File(onlinePath(core)).exists()
            val online = isCoreOnline(core)
            if (online) onlineCount++

            val fill = if (online) ContextCompat.getColor(activity, clusterContainer(core))
                else offlineFill
            val onFill = if (online) ContextCompat.getColor(activity, clusterOnColor(core))
                else offlineOn
            tile.root.background = tileBackground(fill, onFill, radius)
            tile.name.setTextColor(onFill)
            tile.freq.setTextColor(onFill)
            tile.unit.setTextColor(onFill)

            tile.toggle.isChecked = online
            tile.toggle.isEnabled = togglable
            tile.toggle.thumbTintList = ColorStateList.valueOf(if (online) fill else onFill)
            tile.toggle.trackTintList = ColorStateList.valueOf(onFill)

            if (online) {
                val khz = readFile(freqPath(core)).toLongOrNull()
                if (khz != null && khz > 0) {
                    tile.freq.text = getString(R.string.core_freq_value, khz / 1_000_000f)
                    tile.unit.visibility = View.VISIBLE
                } else {
                    tile.freq.setText(R.string.battery_value_unknown)
                    tile.unit.visibility = View.GONE
                }
            } else {
                tile.freq.setText(R.string.core_offline)
                tile.unit.visibility = View.GONE
            }
        }
        binding = false
        tvOnline.text = getString(R.string.core_online_count, onlineCount, NUM_CORES)
    }

    private fun tileBackground(fill: Int, onFill: Int, radius: Float): RippleDrawable {
        val content = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radius
        }
        return RippleDrawable(
            ColorStateList.valueOf((onFill and 0x00FFFFFF) or RIPPLE_ALPHA), content, mask)
    }

    private fun clusterContainer(core: Int) = when {
        core <= LAST_LITTLE -> R.color.thermal_mode_default_container
        core <= LAST_BIG -> R.color.thermal_mode_battery_container
        else -> R.color.thermal_mode_performance_container
    }

    private fun clusterOnColor(core: Int) = when {
        core <= LAST_LITTLE -> R.color.thermal_mode_default_on
        core <= LAST_BIG -> R.color.thermal_mode_battery_on
        else -> R.color.thermal_mode_performance_on
    }

    /** A core without an online node (usually cpu0) cannot be turned off and is always on. */
    private fun isCoreOnline(core: Int): Boolean {
        val node = File(onlinePath(core))
        return !node.exists() || readFile(node.path) == "1"
    }

    private fun canOffline(core: Int): Boolean {
        if (core > LAST_LITTLE) return true
        val othersOnline = (0..LAST_LITTLE).count { it != core && isCoreOnline(it) }
        return othersOnline >= 2
    }

    private fun readFile(path: String): String = try {
        File(path).readText().trim()
    } catch (e: Exception) {
        ""
    }

    private fun writeFile(path: String, value: String) {
        try {
            File(path).writeText(value)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write $path", e)
        }
    }

    private fun onlinePath(core: Int) = "/sys/devices/system/cpu/cpu$core/online"
    private fun freqPath(core: Int) = "/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq"

    companion object {
        private const val TAG = "CoreControlFragment"
        private const val NUM_CORES = 8
        private const val LAST_LITTLE = 3
        private const val LAST_BIG = 6
        private const val REFRESH_MS = 2000L
        private const val RIPPLE_ALPHA = 0x33000000
    }
}
