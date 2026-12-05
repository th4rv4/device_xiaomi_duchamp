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

import com.xiaomi.settings.utils.ChangeToast
import com.xiaomi.settings.utils.ForegroundApp
import com.xiaomi.settings.utils.ForegroundWatcher

/**
 * Turns bypass charging on while a selected app is in the foreground and a charger is
 * connected, and turns it back off when the app leaves or the charger is removed.
 *
 * Only bypass that this service enabled is ever disabled by it: if the user turned bypass
 * on themselves it is left alone, and if they turn it off while a selected app is open,
 * it stays off for that app until the charger is disconnected.
 */
class PerAppBypassService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var pluggedIn = false
    /** Selected apps the user turned bypass off for during the current charging session. */
    private val suppressedPackages = mutableSetOf<String>()
    /** The selected app bypass was last turned on for. */
    private var activatedFor: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (screenOn && pluggedIn) evaluate()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val foregroundListener = ForegroundWatcher.Listener {
        if (screenOn && pluggedIn) evaluate()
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
        ForegroundWatcher.register(this, foregroundListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.post { evaluate() }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        ForegroundWatcher.unregister(foregroundListener)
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
            suppressedPackages.clear()
            activatedFor = null
            return
        }

        // The shared watcher's view, so this periodic check never acts on an app switch
        // before thermal and touch sampling hear about it.
        val foreground = ForegroundWatcher.current() ?: ForegroundApp.detect(this) ?: return

        val selected = foreground in PerAppBypassStore.getApps(this)
        val bypassOn = ChargeController.isBypassEnabled()
        val autoActive = PerAppBypassStore.isAutoActive(this)

        if (autoActive && !bypassOn) {
            // Turned off from the Charging page or the tile: keep it off for this app until
            // the charger is disconnected.
            PerAppBypassStore.setAutoActive(this, false)
            activatedFor?.let { suppressedPackages.add(it) }
            if (selected) suppressedPackages.add(foreground)
            activatedFor = null
            Log.i(TAG, "Bypass charging turned off manually, holding off for $suppressedPackages")
            return
        }

        val wanted = selected && foreground !in suppressedPackages
        if (wanted && !bypassOn) {
            Log.i(TAG, "Enabling bypass charging for $foreground")
            ChargeController.setBypass(this, true)
            BypassNotification.show(this, foreground)
            ChangeToast.bypass(this, true, foreground)
            PerAppBypassStore.setAutoActive(this, true)
            activatedFor = foreground
        } else if (wanted && autoActive) {
            activatedFor = foreground
        } else if (!wanted && autoActive) {
            Log.i(TAG, "Disabling bypass charging, $foreground is not selected")
            ChargeController.setBypass(this, false)
            ChangeToast.bypass(this, false)
            PerAppBypassStore.setAutoActive(this, false)
            activatedFor = null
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
