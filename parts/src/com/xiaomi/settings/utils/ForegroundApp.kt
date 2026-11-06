/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

object ForegroundApp {

    private const val EVENT_WINDOW_MS = 15_000L

    /** Returns the package of the most recently resumed activity, or null if unknown. */
    fun detect(context: Context): String? {
        try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usm != null) {
                val now = System.currentTimeMillis()
                val events = usm.queryEvents(now - EVENT_WINDOW_MS, now)
                val event = UsageEvents.Event()
                var candidate: String? = null
                var latest = 0L
                while (events.hasNextEvent()) {
                    events.getNextEvent(event)
                    if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED &&
                        event.timeStamp > latest) {
                        latest = event.timeStamp
                        candidate = event.packageName
                    }
                }
                if (candidate != null) return candidate
            }
        } catch (e: Exception) {
        }

        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getRunningTasks(1)?.firstOrNull()?.baseActivity?.packageName
        } catch (e: Exception) {
            null
        }
    }
}
