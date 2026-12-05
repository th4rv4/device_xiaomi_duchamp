/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.UserHandle

import com.xiaomi.settings.thermal.ThermalProfileFragment.Companion.PREF_THERMAL_PROFILE
import com.xiaomi.settings.thermal.ThermalProfileFragment.Companion.THERMAL_PROFILE_DEFAULT
import com.xiaomi.settings.thermal.ThermalProfileFragment.Companion.THERMAL_PROFILE_PATH
import com.xiaomi.settings.utils.ChangeToast
import com.xiaomi.settings.utils.FileUtils
import com.xiaomi.settings.utils.ForegroundApp
import com.xiaomi.settings.utils.ForegroundWatcher

class PerAppProfileService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastForegroundPackage: String? = null
    private var overrideActive = false
    private var screenOn = true

    private val foregroundListener = ForegroundWatcher.Listener { packageName ->
        if (screenOn && PerAppProfileStore.isEnabled(this) &&
                packageName != lastForegroundPackage) {
            lastForegroundPackage = packageName
            applyForPackage(packageName)
        }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    handler.postDelayed({ checkForeground(force = true) }, 600)
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                }
            }
        }
    }

    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when {
                key == PerAppProfileStore.PREF_ENABLED &&
                        !PerAppProfileStore.isEnabled(this@PerAppProfileService) -> {
                    restoreBaseProfile()
                    stopSelf()
                }
                key == PerAppProfileStore.PREF_ENABLED ||
                        key?.startsWith(PerAppProfileStore.PREF_PREFIX) == true -> {
                    handler.post { checkForeground(force = true) }
                }
            }
        }

    override fun onCreate() {
        super.onCreate()

        screenOn = try {
            (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        } catch (e: Exception) {
            true
        }

        overrideActive = PerAppProfileStore.isOverrideActive(this)

        if (!overrideActive && PerAppProfileStore.baseProfile(this, -1) == -1) {
            val current = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
            if (current != 0) {
                PerAppProfileStore.setBaseProfile(this, current)
            }
        }

        registerReceiver(screenStateReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            .registerOnSharedPreferenceChangeListener(prefListener)

        ForegroundWatcher.register(this, foregroundListener)
        checkForeground(force = true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        checkForeground(force = true)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        ForegroundWatcher.unregister(foregroundListener)
        unregisterReceiver(screenStateReceiver)
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun checkForeground(force: Boolean) {
        if (!PerAppProfileStore.isEnabled(this)) return

        val foreground = ForegroundApp.detect(this) ?: return
        if (!force && foreground == lastForegroundPackage) return
        lastForegroundPackage = foreground
        applyForPackage(foreground)
    }

    private fun applyForPackage(packageName: String) {
        if (!PerAppProfileStore.isEnabled(this)) return

        val mapped = PerAppProfileStore.getProfile(this, packageName)
        if (mapped != null) {
            if (!overrideActive) {
                val current = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
                if (current != 0) {
                    PerAppProfileStore.setBaseProfile(this, current)
                }
            }
            val previous = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
            FileUtils.writeLine(THERMAL_PROFILE_PATH, mapped)
            if (previous != mapped) ChangeToast.thermal(this, mapped, packageName)
            overrideActive = true
            PerAppProfileStore.setOverrideActive(this, true)
        } else if (overrideActive) {
            restoreBaseProfile()
        } else {
            val current = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
            if (current != 0 && current != PerAppProfileStore.baseProfile(this, current)) {
                PerAppProfileStore.setBaseProfile(this, current)
            }
        }
    }

    private fun restoreBaseProfile() {
        val base = PerAppProfileStore.baseProfile(this, THERMAL_PROFILE_DEFAULT)
        val previous = FileUtils.readLineInt(THERMAL_PROFILE_PATH)
        FileUtils.writeLine(THERMAL_PROFILE_PATH, base)
        if (previous != base) ChangeToast.thermal(this, base)
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            .edit()
            .putString(PREF_THERMAL_PROFILE, base.toString())
            .apply()
        overrideActive = false
        PerAppProfileStore.setOverrideActive(this, false)
    }

    companion object {
        fun start(context: Context) {
            try {
                context.startServiceAsUser(
                    Intent(context, PerAppProfileService::class.java),
                    UserHandle.CURRENT)
            } catch (e: Exception) {
                android.util.Log.w("PerAppProfileService", "start failed", e)
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, PerAppProfileService::class.java))
            } catch (e: Exception) {
                android.util.Log.w("PerAppProfileService", "stop failed", e)
            }
        }
    }
}