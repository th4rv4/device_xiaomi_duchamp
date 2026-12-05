/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.app.Fragment
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView

import com.xiaomi.settings.R
import com.xiaomi.settings.utils.ChangeToast
import com.xiaomi.settings.utils.FileUtils

class TouchSamplingFragment : Fragment() {

    private lateinit var prefsMaster: Switch
    private lateinit var tvPerAppCount: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_touch_sampling, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        prefsMaster = view.findViewById(R.id.switch_touch_master)
        tvPerAppCount = view.findViewById(R.id.tv_touch_per_app_count)

        val activity = activity ?: return
        val shared = activity.getSharedPreferences(SHARED_HTSR, Context.MODE_PRIVATE)
        prefsMaster.isChecked = shared.getBoolean(PREF_HTSR_STATE, false)
        prefsMaster.setOnCheckedChangeListener { _, checked ->
            shared.edit().putBoolean(PREF_HTSR_STATE, checked).apply()
            syncServiceState(activity)
            ChangeToast.touch(activity, checked)
        }

        view.findViewById<View>(R.id.card_touch_per_app).setOnClickListener {
            startActivity(Intent(activity, PerAppTouchActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        updatePerAppSummary()
    }

    private fun updatePerAppSummary() {
        val activity = activity ?: return
        val auto = activity.getSharedPreferences(SHARED_HTSR, Context.MODE_PRIVATE)
            .getBoolean(PREF_HTSR_AUTO, true)
        val count = androidx.preference.PreferenceManager
            .getDefaultSharedPreferences(activity)
            .getStringSet(PREF_HTSR_AUTO_APPS, emptySet())?.size ?: 0
        tvPerAppCount.text = if (auto && count > 0) {
            getString(R.string.perapp_bypass_status_on, count)
        } else {
            getString(R.string.perapp_status_off)
        }
    }

    companion object {
        const val SHARED_HTSR = "SHAREDHTSR"
        const val PREF_HTSR_STATE = "htsr_state"
        const val PREF_HTSR_AUTO = "htsr_auto_enable_selected_apps"
        const val PREF_HTSR_AUTO_APPS = "htsr_auto_apps"

        /** Runs the touch sampling service while either the main switch or per-app mode is on. */
        fun syncServiceState(context: Context) {
            val shared = context.getSharedPreferences(SHARED_HTSR, Context.MODE_PRIVATE)
            val main = shared.getBoolean(PREF_HTSR_STATE, false)
            val auto = shared.getBoolean(PREF_HTSR_AUTO, true)
            val intent = Intent(context, TouchSamplingService::class.java)
            if (main || auto) {
                context.startService(intent)
            } else {
                context.stopService(intent)
                FileUtils.writeLine(TouchSamplingUtils.HTSR_FILE, "0")
            }
        }
    }
}
