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

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Single owner of constant_charge_current and the bypass charging node.
 *
 * desired current = bypass ? 0 : (turbo enabled ? turbo_current : DEFAULT_CURRENT)
 *
 * Because the desired value is always recomputed from prefs, leaving bypass
 * restores whatever turbo/default dictates, with no snapshot to go stale.
 */
public final class ChargeController {
    private static final String TAG = "ChargeController";

    public static final String CHARGE_CURRENT_FILE =
            "/sys/class/power_supply/battery/constant_charge_current";
    public static final String BYPASS_CHARGING_FILE = "/proc/mtk_battery_cmd/current_cmd";

    public static final String PREF_TURBO_ENABLED = "turbo_enable";
    public static final String PREF_TURBO_CURRENT = "turbo_current";
    public static final String PREF_TURBO_WATTS = "turbo_watts";

    public static final String DEFAULT_CURRENT = "21000000";
    public static final String DEFAULT_TURBO_CURRENT = "22000000";
    public static final String BYPASS_CURRENT = "0";

    public static final int MIN_TURBO_WATTS = 1;
    public static final int MAX_TURBO_WATTS = 67;
    /** Nominal cell voltage used to turn a power limit into a charge current. */
    private static final long NOMINAL_VOLTAGE_MV = 3850;

    private ChargeController() {}

    public static boolean isBypassSupported() {
        return new File(BYPASS_CHARGING_FILE).exists();
    }

    /** Reads the bypass node, which is the source of truth for bypass state. */
    public static synchronized boolean isBypassEnabled() {
        try (BufferedReader reader = new BufferedReader(new FileReader(BYPASS_CHARGING_FILE))) {
            String line = reader.readLine();
            if (line != null) {
                String[] parts = line.trim().split("\\s+");
                return parts.length > 1 && parts[1].equals("1");
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read Bypass Charging node", e);
        }
        return false;
    }

    /** Toggles bypass and immediately re-applies the charge current. */
    public static synchronized void setBypass(Context context, boolean enabled) {
        String value = enabled ? "0 1" : "0 0";
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(BYPASS_CHARGING_FILE))) {
            writer.write(value);
            Log.i(TAG, "Updated Bypass Charge to " + value);
        } catch (IOException e) {
            Log.e(TAG, "Failed to update Bypass Charge", e);
        }
        apply(context);
        if (isBypassEnabled()) {
            BypassNotification.show(context, null);
        } else {
            BypassNotification.cancel(context);
        }
    }

    /** Computes the desired constant_charge_current and writes it. */
    public static synchronized void apply(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String value;
        if (isBypassEnabled()) {
            value = BYPASS_CURRENT;
        } else if (prefs.getBoolean(PREF_TURBO_ENABLED, false)) {
            value = prefs.getString(PREF_TURBO_CURRENT, DEFAULT_TURBO_CURRENT);
        } else {
            value = DEFAULT_CURRENT;
        }
        writeChargeCurrent(value);
    }

    /**
     * Converts a charging power limit to a constant_charge_current value in uA.
     * The maximum removes the limit, like the previous 67W preset did.
     */
    public static String wattsToCurrent(int watts) {
        if (watts >= MAX_TURBO_WATTS) {
            return DEFAULT_TURBO_CURRENT;
        }
        int clamped = Math.max(MIN_TURBO_WATTS, watts);
        return String.valueOf(Math.round(clamped * 1_000_000_000d / NOMINAL_VOLTAGE_MV));
    }

    /** Converts a stored constant_charge_current value back to the closest power limit. */
    public static int currentToWatts(String current) {
        long microamps;
        try {
            microamps = Long.parseLong(current);
        } catch (NumberFormatException e) {
            return MAX_TURBO_WATTS;
        }
        if (microamps >= Long.parseLong(DEFAULT_TURBO_CURRENT)) {
            return MAX_TURBO_WATTS;
        }
        // Keep the labels of the old 18W and 30W presets.
        if (microamps == 4_800_000L) return 18;
        if (microamps == 7_000_000L) return 30;
        int watts = (int) Math.round(microamps * NOMINAL_VOLTAGE_MV / 1_000_000_000d);
        return Math.max(MIN_TURBO_WATTS, Math.min(MAX_TURBO_WATTS - 1, watts));
    }

    private static void writeChargeCurrent(String value) {
        try {
            Integer.parseInt(value);
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(CHARGE_CURRENT_FILE))) {
                writer.write(value);
                Log.i(TAG, "Updated Charging current to " + value);
            }
        } catch (NumberFormatException e) {
            Log.e(TAG, "Invalid charge current value: " + value, e);
        } catch (IOException e) {
            Log.e(TAG, "Failed to update charge current", e);
        }
    }
}
