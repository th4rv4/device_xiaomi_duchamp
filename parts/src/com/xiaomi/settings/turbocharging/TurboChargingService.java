/*
 * Copyright (C) 2025 LineageOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.xiaomi.settings.turbocharging;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.preference.PreferenceManager;

public class TurboChargingService extends Service {
    private static final String TAG = "TurboCharging";

    private SharedPreferences.OnSharedPreferenceChangeListener preferenceChangeListener;

    // The charge pump takes a few seconds to start after plugging in, so the widgets get a
    // second update once it has.
    private static final long WIDGET_SETTLE_MS = 8000L;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mWidgetUpdate = () -> ChargerWidgetProvider.updateAll(this);

    private final BroadcastReceiver mPowerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_POWER_DISCONNECTED.equals(intent.getAction())) {
                disableBypassIfActive();
            }
            if (Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())) {
                ChargerWidgetProvider.updateAll(context);
                return;
            }
            mHandler.removeCallbacks(mWidgetUpdate);
            ChargerWidgetProvider.updateAll(context);
            if (Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())) {
                mHandler.postDelayed(mWidgetUpdate, WIDGET_SETTLE_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Starting");

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        preferenceChangeListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                if (ChargeController.PREF_TURBO_ENABLED.equals(key)
                        || ChargeController.PREF_TURBO_CURRENT.equals(key)) {
                    ChargeController.apply(TurboChargingService.this);
                }
            }
        };
        prefs.registerOnSharedPreferenceChangeListener(preferenceChangeListener);

        IntentFilter powerFilter = new IntentFilter(Intent.ACTION_POWER_DISCONNECTED);
        powerFilter.addAction(Intent.ACTION_POWER_CONNECTED);
        // Widgets can't be updated before unlock (the service starts at locked boot).
        powerFilter.addAction(Intent.ACTION_USER_UNLOCKED);
        registerReceiver(mPowerReceiver, powerFilter);
        ChargerWidgetProvider.updateAll(this);

        if (!isPluggedIn()) {
            disableBypassIfActive();
        }
        ChargeController.apply(this);
    }

    private void disableBypassIfActive() {
        if (ChargeController.isBypassEnabled()) {
            Log.i(TAG, "Power disconnected, disabling bypass charging");
            ChargeController.setBypass(this, false);
        }
    }

    private boolean isPluggedIn() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener);
        unregisterReceiver(mPowerReceiver);
        mHandler.removeCallbacks(mWidgetUpdate);
    }
}
