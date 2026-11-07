/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.app.ActivityManager
import android.app.WindowConfiguration
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.view.Display

object ForegroundApp {

    private const val EVENT_WINDOW_MS = 15_000L
    private const val MAX_TASKS = 10

    /**
     * Returns the package of the app the user is actually in, or null if unknown.
     *
     * Only the main display counts. The sidebar's floating windows (LMOFreeform) run each app
     * fullscreen on a virtual display of their own, so opening one over a game keeps the game
     * as the foreground app, and closing it doesn't leave it behind. Freeform and
     * picture-in-picture windows on the main display are skipped too.
     */
    fun detect(context: Context): String? {
        fromTasks(context)?.let { return it }
        return fromUsageEvents(context)
    }

    /**
     * Topmost visible fullscreen task on the main display, else the focused visible one there
     * (e.g. split screen).
     */
    private fun fromTasks(context: Context): String? = try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val visible = am?.getRunningTasks(MAX_TASKS).orEmpty()
            .filter {
                it.displayId == Display.DEFAULT_DISPLAY && it.isVisible && it.topActivity != null
            }
        val task = visible.firstOrNull {
            it.configuration.windowConfiguration.windowingMode ==
                WindowConfiguration.WINDOWING_MODE_FULLSCREEN
        } ?: visible.firstOrNull {
            val mode = it.configuration.windowConfiguration.windowingMode
            it.isFocused && mode != WindowConfiguration.WINDOWING_MODE_FREEFORM &&
                mode != WindowConfiguration.WINDOWING_MODE_PINNED
        }
        // The task's own app, not whatever sits on top of it: a permission prompt or share
        // sheet inside a game shouldn't count as leaving the game.
        (task?.baseActivity ?: task?.topActivity)?.packageName
    } catch (e: Exception) {
        null
    }

    /** Fallback: the most recently resumed activity. */
    private fun fromUsageEvents(context: Context): String? = try {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        var candidate: String? = null
        if (usm != null) {
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - EVENT_WINDOW_MS, now)
            val event = UsageEvents.Event()
            var latest = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED &&
                    event.timeStamp > latest) {
                    latest = event.timeStamp
                    candidate = event.packageName
                }
            }
        }
        candidate
    } catch (e: Exception) {
        null
    }
}
