/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/**
 * One shared check of the foreground app for per-app thermal profiles, bypass charging and
 * touch sampling, so all of them react to an app switch in the same moment instead of each
 * noticing it on its own schedule.
 *
 * Listeners are called on the main thread, one after another, with the new package.
 */
object ForegroundWatcher {

    fun interface Listener {
        fun onForegroundChanged(packageName: String)
    }

    private const val POLL_INTERVAL_MS = 1500L

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<Listener>()
    private var appContext: Context? = null
    // Read from other threads too (touch sampling's file observer).
    @Volatile
    private var current: String? = null

    private val tick = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    /**
     * The foreground app as of the last check, or null before the first one. Per-app
     * features read this in their own periodic checks instead of looking the app up
     * themselves, so an app switch only takes effect when every listener is told at once.
     */
    @JvmStatic
    fun current(): String? = current

    /** Must be called on the main thread. */
    @JvmStatic
    fun register(context: Context, listener: Listener) {
        appContext = context.applicationContext
        val first = listeners.isEmpty()
        listeners.add(listener)
        if (first) {
            current = null
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
    }

    /** Must be called on the main thread. */
    @JvmStatic
    fun unregister(listener: Listener) {
        listeners.remove(listener)
        if (listeners.isEmpty()) {
            handler.removeCallbacks(tick)
            current = null
        }
    }

    private fun check() {
        val context = appContext ?: return
        if (!isInteractive(context)) return
        val foreground = ForegroundApp.detect(context) ?: return
        if (foreground == current) return
        current = foreground
        for (listener in listeners.toList()) {
            listener.onForegroundChanged(foreground)
        }
    }

    private fun isInteractive(context: Context): Boolean = try {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
    } catch (e: Exception) {
        true
    }
}
