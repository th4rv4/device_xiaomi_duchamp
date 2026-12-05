/*
 * Copyright (C) 2025 The LineageOS Project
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

package com.xiaomi.settings.touchsampling;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.FileObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.xiaomi.settings.R;
import com.xiaomi.settings.utils.ChangeToast;
import com.xiaomi.settings.utils.FileUtils;
import com.xiaomi.settings.utils.ForegroundApp;
import com.xiaomi.settings.utils.ForegroundWatcher;

import java.util.HashSet;
import java.util.Set;

public class TouchSamplingService extends Service {
    private static final String TAG = "TouchSamplingService";

    private static final int NOTIFICATION_ID = 3;
    // A channel's importance can't change once created, so the silent one needs a new id.
    private static final String NOTIFICATION_CHANNEL_ID = "touch_sampling_silent_channel";
    private static final String OLD_NOTIFICATION_CHANNEL_ID = "touch_sampling_tile_service_channel";

    private BroadcastReceiver mScreenReceiver;
    private SharedPreferences.OnSharedPreferenceChangeListener mPreferenceChangeListener;
    private FileObserver mSconfigObserver;
    private Handler mHandler;
    private Runnable mPollRunnable;
    private NotificationManager mNotificationManager;
    private boolean mLastEffectiveState = false;
    // No toast for the state the service finds when it starts (e.g. at boot).
    private boolean mStateKnown = false;
    private final ForegroundWatcher.Listener mForegroundListener =
            packageName -> updateEffectiveStateAndApply();

    @Override
    public void onCreate() {
        super.onCreate();

        mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        setupNotificationChannel();

        registerScreenReceiver();
        registerPreferenceChangeListener();

        updateEffectiveStateAndApply();

        mSconfigObserver = new FileObserver(TouchSamplingUtils.SCONFIG_FILE, FileObserver.MODIFY) {
            @Override
            public void onEvent(int event, String path) {
                if ((event & FileObserver.MODIFY) != 0) {
                    updateEffectiveStateAndApply();
                }
            }
        };
        mSconfigObserver.startWatching();

        mHandler = new Handler();
        mPollRunnable = new Runnable() {
            @Override
            public void run() {
                updateEffectiveStateAndApply();
                long interval = isScreenOn() ? 5000 : 15000;
                mHandler.postDelayed(this, interval);
            }
        };
        mHandler.post(mPollRunnable);
        ForegroundWatcher.register(this, mForegroundListener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        updateEffectiveStateAndApply();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        if (mScreenReceiver != null) {
            unregisterReceiver(mScreenReceiver);
        }

        if (mPreferenceChangeListener != null) {
            SharedPreferences sharedPref = getSharedPreferences(
                    TouchSamplingFragment.SHARED_HTSR, Context.MODE_PRIVATE);
            sharedPref.unregisterOnSharedPreferenceChangeListener(mPreferenceChangeListener);
        }

        if (mSconfigObserver != null) {
            mSconfigObserver.stopWatching();
        }
        if (mHandler != null && mPollRunnable != null) {
            mHandler.removeCallbacks(mPollRunnable);
        }
        ForegroundWatcher.unregister(mForegroundListener);
        applyTouchSamplingRate(0);
        cancelNotification();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void registerScreenReceiver() {
        mScreenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction()) ||
                        Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                    updateEffectiveStateAndApply();
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(mScreenReceiver, filter);
    }

    private void registerPreferenceChangeListener() {
        SharedPreferences sharedPref = getSharedPreferences(
                TouchSamplingFragment.SHARED_HTSR, Context.MODE_PRIVATE);
        mPreferenceChangeListener = (sharedPreferences, key) -> {
            if (TouchSamplingFragment.PREF_HTSR_STATE.equals(key)
                    || TouchSamplingFragment.PREF_HTSR_AUTO.equals(key)) {
                updateEffectiveStateAndApply();
            }
        };
        sharedPref.registerOnSharedPreferenceChangeListener(mPreferenceChangeListener);
    }

    private void updateEffectiveStateAndApply() {
        boolean effectiveState = isTouchSamplingActive(this);
        applyTouchSamplingRate(effectiveState ? 1 : 0);
        if (effectiveState != mLastEffectiveState) {
            if (effectiveState) {
                showNotification();
            } else {
                cancelNotification();
            }
            // Switching the main toggle shows its own toast; this covers the per-app changes.
            if (mStateKnown && !isMainEnabled(this)) {
                ChangeToast.touch(this, effectiveState,
                        effectiveState ? getForegroundApp(this) : null);
            }
            mLastEffectiveState = effectiveState;
        }
        mStateKnown = true;
    }

    private void applyTouchSamplingRate(int state) {
        String currentState = FileUtils.readOneLine(TouchSamplingUtils.HTSR_FILE);
        if (currentState == null || !currentState.equals(Integer.toString(state))) {
            FileUtils.writeLine(TouchSamplingUtils.HTSR_FILE, Integer.toString(state));
        }
    }

    private boolean isScreenOn() {
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return powerManager != null && powerManager.isInteractive();
        } catch (Exception e) {
            return true;
        }
    }

    private void setupNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.touch_sampling_mode_title),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setBlockable(true);
        mNotificationManager.deleteNotificationChannel(OLD_NOTIFICATION_CHANNEL_ID);
        mNotificationManager.createNotificationChannel(channel);
    }

    private void showNotification() {
        Intent intent = new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setContentTitle(getString(R.string.touch_sampling_mode_title))
                .setContentText(getString(R.string.touch_sampling_mode_notification))
                .setSmallIcon(R.drawable.ic_touch_sampling_tile)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setFlag(Notification.FLAG_NO_CLEAR, true)
                .build();
        mNotificationManager.notify(NOTIFICATION_ID, notification);
    }

    private void cancelNotification() {
        mNotificationManager.cancel(NOTIFICATION_ID);
    }

    public static boolean isMainEnabled(Context context) {
        return context.getSharedPreferences(TouchSamplingFragment.SHARED_HTSR,
                Context.MODE_PRIVATE).getBoolean(TouchSamplingFragment.PREF_HTSR_STATE, false);
    }

    public static boolean isAutoEnabled(Context context) {
        return context.getSharedPreferences(TouchSamplingFragment.SHARED_HTSR,
                Context.MODE_PRIVATE).getBoolean(TouchSamplingFragment.PREF_HTSR_AUTO, true);
    }

    public static Set<String> getAutoApps(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getStringSet(TouchSamplingFragment.PREF_HTSR_AUTO_APPS, new HashSet<>());
    }

    public static boolean isTouchSamplingActive(Context context) {
        if (isMainEnabled(context)) {
            return true;
        }
        if (isAutoEnabled(context)) {
            String foreground = getForegroundApp(context);
            return foreground != null && getAutoApps(context).contains(foreground);
        }
        return false;
    }

    private static String getForegroundApp(Context context) {
        // The shared watcher's view, so the periodic check here never acts on an app switch
        // before thermal and bypass hear about it. Falls back to a direct look-up before the
        // watcher's first check. Ignores floating windows over the app.
        String current = ForegroundWatcher.current();
        return current != null ? current : ForegroundApp.INSTANCE.detect(context);
    }
}
