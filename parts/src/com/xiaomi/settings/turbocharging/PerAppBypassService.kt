/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.UserHandle
import android.util.Log

import androidx.preference.PreferenceManager

import com.xiaomi.settings.utils.ForegroundApp

/**
 * Turns bypass charging on while a selected app is in the foreground and a charger is
 * connected, and turns it back off when the app leaves or the charger is removed.
 *
 * Only bypass that this service enabled is ever disabled by it: if the user turned bypass
 * on themselves it is left alone, and if they turn it off while a selected app is open,
 * the service backs off until a different app comes to the foreground.
 */
class PerAppBypassService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var pluggedIn = false
    private var suppressedPackage: String? = null
    private var lastForegroundPackage: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (screenOn && pluggedIn) evaluate()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    pluggedIn = true
                    handler.postDelayed({ evaluate() }, SETTLE_DELAY_MS)
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    pluggedIn = false
                    evaluate()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    handler.postDelayed({ evaluate() }, SETTLE_DELAY_MS)
                }
                Intent.ACTION_SCREEN_OFF -> screenOn = false
            }
        }
    }

    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                PerAppBypassStore.PREF_ENABLED -> {
                    if (!PerAppBypassStore.isEnabled(this)) {
                        releaseBypass()
                        stopSelf()
                    } else {
                        handler.post { evaluate() }
                    }
                }
                PerAppBypassStore.PREF_APPS -> handler.post { evaluate() }
            }
        }

    override fun onCreate() {
        super.onCreate()

        screenOn = try {
            (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        } catch (e: Exception) {
            true
        }
        pluggedIn = isPluggedIn()

        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        PreferenceManager.getDefaultSharedPreferences(this)
            .registerOnSharedPreferenceChangeListener(prefListener)

        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.post { evaluate() }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        PreferenceManager.getDefaultSharedPreferences(this)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
        releaseBypass()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun evaluate() {
        if (!PerAppBypassStore.isEnabled(this) || !ChargeController.isBypassSupported()) return

        if (!pluggedIn) {
            releaseBypass()
            lastForegroundPackage = null
            suppressedPackage = null
            return
        }

        val foreground = ForegroundApp.detect(this) ?: return
        if (foreground != lastForegroundPackage) {
            lastForegroundPackage = foreground
            if (foreground != suppressedPackage) suppressedPackage = null
        }

        val selected = foreground in PerAppBypassStore.getApps(this)
        val bypassOn = ChargeController.isBypassEnabled()
        val autoActive = PerAppBypassStore.isAutoActive(this)

        if (autoActive && !bypassOn) {
            // Turned off from the Charging page or the tile: respect it for this app.
            PerAppBypassStore.setAutoActive(this, false)
            if (selected) suppressedPackage = foreground
            return
        }

        val wanted = selected && foreground != suppressedPackage
        if (wanted && !bypassOn) {
            Log.i(TAG, "Enabling bypass charging for $foreground")
            ChargeController.setBypass(this, true)
            PerAppBypassStore.setAutoActive(this, true)
        } else if (!wanted && autoActive) {
            Log.i(TAG, "Disabling bypass charging, $foreground is not selected")
            ChargeController.setBypass(this, false)
            PerAppBypassStore.setAutoActive(this, false)
        }
    }

    private fun releaseBypass() {
        if (!PerAppBypassStore.isAutoActive(this)) return
        if (ChargeController.isBypassEnabled()) {
            ChargeController.setBypass(this, false)
        }
        PerAppBypassStore.setAutoActive(this, false)
    }

    private fun isPluggedIn(): Boolean {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    companion object {
        private const val TAG = "PerAppBypassService"
        private const val POLL_INTERVAL_MS = 1500L
        private const val SETTLE_DELAY_MS = 600L

        @JvmStatic
        fun start(context: Context) {
            try {
                context.startServiceAsUser(
                    Intent(context, PerAppBypassService::class.java), UserHandle.CURRENT)
            } catch (e: Exception) {
                Log.w(TAG, "start failed", e)
            }
        }

        @JvmStatic
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, PerAppBypassService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "stop failed", e)
            }
        }
    }
}
