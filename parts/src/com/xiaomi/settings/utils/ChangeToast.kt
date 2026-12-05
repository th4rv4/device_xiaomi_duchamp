/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast

import com.xiaomi.settings.R
import com.xiaomi.settings.thermal.ThermalProfileFragment

/**
 * Short toasts for thermal profile, bypass charging and touch sampling changes.
 *
 * Changes reported close together (opening an app that switches several of them) are merged
 * into a single toast, and a new toast replaces the one on screen instead of queueing behind
 * it. Safe to call from any thread.
 */
object ChangeToast {

    private enum class Kind { THERMAL, BYPASS, TOUCH }

    private class Change(val full: String, val short: String)

    private const val TAG = "ChangeToast"
    private const val MERGE_WINDOW_MS = 400L
    private const val SEPARATOR = " · "

    private val handler = Handler(Looper.getMainLooper())
    private val pending = LinkedHashMap<Kind, Change>()
    private var pendingApp: String? = null
    private var appContext: Context? = null
    private var shown: Toast? = null

    private val flush = Runnable { show() }

    /** A thermal profile change, optionally made for [forPackage]. */
    @JvmStatic
    @JvmOverloads
    fun thermal(context: Context, profile: Int, forPackage: String? = null) {
        val name = context.getString(
            ThermalProfileFragment.profileNames[profile] ?: R.string.thermalprofile_unknown)
        post(context, Kind.THERMAL,
            context.getString(R.string.toast_thermal_profile, name),
            context.getString(R.string.toast_thermal_profile_short, name),
            forPackage)
    }

    /** Bypass charging turned on or off, optionally for [forPackage]. */
    @JvmStatic
    @JvmOverloads
    fun bypass(context: Context, on: Boolean, forPackage: String? = null) {
        post(context, Kind.BYPASS,
            context.getString(if (on) R.string.toast_bypass_on else R.string.toast_bypass_off),
            context.getString(
                if (on) R.string.toast_bypass_on_short else R.string.toast_bypass_off_short),
            forPackage)
    }

    /** Touch sampling turned on or off, optionally for [forPackage]. */
    @JvmStatic
    @JvmOverloads
    fun touch(context: Context, on: Boolean, forPackage: String? = null) {
        val text = context.getString(if (on) R.string.toast_touch_on else R.string.toast_touch_off)
        post(context, Kind.TOUCH, text, text, forPackage)
    }

    private fun post(
        context: Context, kind: Kind, full: String, short: String, forPackage: String?,
    ) {
        val app = context.applicationContext
        handler.post {
            appContext = app
            Log.i(TAG, "change $kind: $full" + (forPackage?.let { " (for $it)" } ?: ""))
            // The latest change of a kind wins, e.g. the same switch reported from two places.
            pending.remove(kind)
            pending[kind] = Change(full, short)
            if (forPackage != null) pendingApp = forPackage
            if (!handler.hasCallbacks(flush)) {
                handler.postDelayed(flush, MERGE_WINDOW_MS)
            }
        }
    }

    private fun show() {
        val context = appContext ?: return
        if (pending.isEmpty()) return
        val changes = pending.values.toList()
        val label = pendingApp?.let { appLabel(context, it) }
        pending.clear()
        pendingApp = null

        val text = if (changes.size == 1) {
            val change = changes[0].full
            if (label != null) context.getString(R.string.toast_for_app, change, label) else change
        } else {
            val joined = changes.joinToString(SEPARATOR) { it.short }
            if (label != null) context.getString(R.string.toast_app_prefix, label, joined)
            else joined
        }

        Log.i(TAG, "show: $text")
        shown?.cancel()
        shown = Toast.makeText(context, text, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun appLabel(context: Context, packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        packageName
    }
}
