/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.app.Fragment
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

import com.xiaomi.settings.R

class PerAppBypassFragment : Fragment() {

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val icon: Drawable?
    )

    private lateinit var masterSwitch: Switch
    private lateinit var searchBox: EditText
    private lateinit var loadingView: TextView
    private lateinit var adapter: BypassAppAdapter

    private val allApps = mutableListOf<AppEntry>()
    private val selectedApps = mutableSetOf<String>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_per_app_bypass, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        masterSwitch = view.findViewById(R.id.switch_bypass_master)
        searchBox = view.findViewById(R.id.et_search)
        loadingView = view.findViewById(R.id.tv_loading)

        val recycler = view.findViewById<RecyclerView>(R.id.rv_apps)
        recycler.layoutManager = LinearLayoutManager(activity)
        adapter = BypassAppAdapter()
        recycler.adapter = adapter

        val activity = activity ?: return
        masterSwitch.isChecked = PerAppBypassStore.isEnabled(activity)
        masterSwitch.setOnCheckedChangeListener { _, checked ->
            PerAppBypassStore.setEnabled(activity, checked)
            if (checked) {
                PerAppBypassService.start(activity)
            } else {
                PerAppBypassService.stop(activity)
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                adapter.filter(s?.toString() ?: "")
            }
        })

        loadSelectedApps()
        loadAppsAsync()
    }

    override fun onResume() {
        super.onResume()
        loadSelectedApps()
        adapter.notifyDataSetChanged()
    }

    private fun loadSelectedApps() {
        val activity = activity ?: return
        selectedApps.clear()
        selectedApps.addAll(PerAppBypassStore.getApps(activity))
    }

    private fun setAppSelected(packageName: String, selected: Boolean) {
        val activity = activity ?: return
        if (selected) selectedApps.add(packageName) else selectedApps.remove(packageName)
        PerAppBypassStore.setAppEnabled(activity, packageName, selected)
    }

    private fun loadAppsAsync() {
        val activity = activity ?: return
        val pm = activity.packageManager
        Thread {
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
            val resolveInfos = try {
                pm.queryIntentActivities(launcherIntent, 0)
            } catch (e: Exception) {
                emptyList()
            }

            val seen = HashSet<String>()
            val entries = resolveInfos.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == activity.packageName || !seen.add(pkg)) return@mapNotNull null
                try {
                    AppEntry(
                        label = info.loadLabel(pm)?.toString() ?: pkg,
                        packageName = pkg,
                        icon = info.loadIcon(pm)
                    )
                } catch (e: Exception) {
                    null
                }
            }.sortedBy { it.label.lowercase() }

            activity.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                allApps.clear()
                allApps.addAll(entries)
                loadingView.visibility = View.GONE
                adapter.filter(searchBox.text?.toString() ?: "")
            }
        }.start()
    }

    private inner class BypassAppAdapter : RecyclerView.Adapter<BypassAppAdapter.Holder>() {

        private val visible = mutableListOf<AppEntry>()
        private var query: String = ""

        fun filter(newQuery: String) {
            query = newQuery.trim()
            visible.clear()
            visible.addAll(if (query.isEmpty()) allApps else allApps.filter {
                it.label.contains(query, ignoreCase = true) ||
                        it.packageName.contains(query, ignoreCase = true)
            })
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_touch_sampling_app, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = visible.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = visible[position]

            if (app.icon != null) {
                holder.icon.setImageDrawable(app.icon)
            } else {
                holder.icon.setImageResource(R.drawable.ic_m3_apps)
            }
            holder.name.text = app.label
            holder.pkg.text = app.packageName

            holder.switchView.setOnCheckedChangeListener(null)
            holder.switchView.isChecked = selectedApps.contains(app.packageName)
            holder.switchView.setOnCheckedChangeListener { _, checked ->
                setAppSelected(app.packageName, checked)
            }
            holder.itemView.setOnClickListener { holder.switchView.toggle() }
        }

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.iv_app_icon)
            val name: TextView = view.findViewById(R.id.tv_app_name)
            val pkg: TextView = view.findViewById(R.id.tv_app_package)
            val switchView: Switch = view.findViewById(R.id.switch_touch_app)
        }
    }
}
