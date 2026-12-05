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

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import androidx.preference.PreferenceManager;
import androidx.preference.SeekBarPreference;
import androidx.preference.SwitchPreferenceCompat;


import com.xiaomi.settings.R;
import com.xiaomi.settings.ui.PageHeader;
import com.xiaomi.settings.utils.ChangeToast;

public class TurboChargingFragment extends PreferenceFragment implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "TurboChargingFragment";
    public static final String BYPASS_CHARGING_FILE = ChargeController.BYPASS_CHARGING_FILE;
    public static final String PREF_TURBO_ENABLED = "turbo_enable";
    public static final String PREF_TURBO_CURRENT = "turbo_current";
    public static final String PREF_BYPASS_CHARGING = "bypass_charging_enable";
    public static final String PREF_PER_APP_BYPASS = "per_app_bypass";
    public static final String PREF_CHARGER_CARD = "charger_card";

    private SwitchPreferenceCompat mTurboEnabled;
    private SeekBarPreference mTurboWatts;
    private SwitchPreferenceCompat mBypassChargingEnabled;
    private Preference mPerAppBypass;
    private ChargerCardPreference mChargerCard;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mChargerTick = new Runnable() {
        @Override
        public void run() {
            mChargerCard.refresh();
            mHandler.postDelayed(this, ChargerCardPreference.REFRESH_MS);
        }
    };

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View content = super.onCreateView(inflater, container, savedInstanceState);
        // The charger card relayouts every refresh, which kept waking the scrollbar. The other
        // pages hide it too.
        getListView().setVerticalScrollBarEnabled(false);
        return PageHeader.wrap(inflater, content, R.string.charging_header);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        migrateTurboCurrent();
        setPreferencesFromResource(R.xml.charge_panel, rootKey);

        mTurboEnabled = (SwitchPreferenceCompat) findPreference(PREF_TURBO_ENABLED);
        mTurboEnabled.setOnPreferenceChangeListener(this);

        mTurboWatts = (SeekBarPreference) findPreference(ChargeController.PREF_TURBO_WATTS);
        mTurboWatts.setOnPreferenceChangeListener(this);
        mTurboWatts.setEnabled(mTurboEnabled.isChecked());

        mBypassChargingEnabled = (SwitchPreferenceCompat) findPreference(PREF_BYPASS_CHARGING);
        mBypassChargingEnabled.setOnPreferenceChangeListener(this);

        mChargerCard = (ChargerCardPreference) findPreference(PREF_CHARGER_CARD);

        mPerAppBypass = findPreference(PREF_PER_APP_BYPASS);
        mPerAppBypass.setEnabled(ChargeController.isBypassSupported());
        mPerAppBypass.setOnPreferenceClickListener(preference -> {
            startActivity(new Intent(getActivity(), PerAppBypassActivity.class));
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        syncBypassChargingToggle();
        updatePerAppBypassSummary();
        mHandler.removeCallbacks(mChargerTick);
        mHandler.post(mChargerTick);
    }

    @Override
    public void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mChargerTick);
        // Leaving the live page hands fresh readings to the home screen widgets.
        ChargerWidgetProvider.updateAll(getActivity());
    }

    /** Carries the old preset choice over to the wattage slider. */
    private void migrateTurboCurrent() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
        if (prefs.contains(ChargeController.PREF_TURBO_WATTS)) {
            return;
        }
        String current = prefs.getString(PREF_TURBO_CURRENT, ChargeController.DEFAULT_TURBO_CURRENT);
        prefs.edit()
                .putInt(ChargeController.PREF_TURBO_WATTS, ChargeController.currentToWatts(current))
                .apply();
    }

    private void updatePerAppBypassSummary() {
        if (PerAppBypassStore.isEnabled(getActivity())) {
            mPerAppBypass.setSummary(getString(R.string.perapp_bypass_status_on,
                    PerAppBypassStore.count(getActivity())));
        } else {
            mPerAppBypass.setSummary(R.string.perapp_bypass_status_off);
        }
    }

    private void syncBypassChargingToggle() {
        boolean nodeValue = ChargeController.isBypassEnabled();
        Log.i(TAG, "syncBypassChargingToggle: node=" + nodeValue);

        mBypassChargingEnabled.setOnPreferenceChangeListener(null);
        mBypassChargingEnabled.setChecked(nodeValue);
        mBypassChargingEnabled.setOnPreferenceChangeListener(this);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (preference == mTurboEnabled) {
            boolean enabled = (boolean) newValue;
            mTurboWatts.setEnabled(enabled);
            return true;
        } else if (preference == mTurboWatts) {
            int watts = (Integer) newValue;
            PreferenceManager.getDefaultSharedPreferences(getActivity())
                    .edit()
                    .putString(PREF_TURBO_CURRENT, ChargeController.wattsToCurrent(watts))
                    .apply();
            return true;
        } else if (preference == mBypassChargingEnabled) {
            boolean enabled = (boolean) newValue;
            updateBypassCharging(enabled);
            return true;
        }
        return false;
    }

    private void updateBypassCharging(boolean enabled) {
        ChargeController.setBypass(getActivity(), enabled);
        ChangeToast.bypass(getActivity(), enabled);
    }
}