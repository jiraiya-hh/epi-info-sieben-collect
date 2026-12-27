/*
 * Copyright 2018 Shobhit Agarwal
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.odk.collect.android.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity
import org.odk.collect.android.R
import org.odk.collect.android.adapters.AboutItemClickListener
import org.odk.collect.android.adapters.AboutListAdapter
import org.odk.collect.android.injection.DaggerUtils
import org.odk.collect.androidshared.ui.EdgeToEdge.setView
import org.odk.collect.androidshared.ui.multiclicksafe.MultiClickGuard.allowClick
import org.odk.collect.strings.localization.LocalizedActivity
import org.odk.collect.webpage.WebPageService
import javax.inject.Inject

class AboutActivity : LocalizedActivity(), AboutItemClickListener {
    private lateinit var websiteUri: Uri
    private lateinit var odkUri: Uri

    @Inject
    lateinit var webPageService: WebPageService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setView(R.layout.about_layout, false)
        DaggerUtils.getComponent(this).inject(this)
        initToolbar()

        findViewById<RecyclerView>(R.id.recyclerView).apply {
            layoutManager = LinearLayoutManager(this@AboutActivity)
            adapter = AboutListAdapter(ITEMS, this@AboutActivity)
            itemAnimator = DefaultItemAnimator()
        }

        websiteUri = Uri.parse(SIEBEN_URL)
        odkUri = Uri.parse(getString(org.odk.collect.strings.R.string.app_url))
    }

    private fun initToolbar() {
        val toolbar = findViewById<Toolbar>(org.odk.collect.androidshared.R.id.toolbar)
        title = getString(org.odk.collect.strings.R.string.about_preferences)
        setSupportActionBar(toolbar)
    }

    override fun onClick(position: Int) {
        if (allowClick(javaClass.name)) {
            when (position) {
                0 -> webPageService.openWebPage(this, websiteUri)
                1 -> webPageService.openWebPage(this, odkUri)
                2 -> startActivity(Intent(this, OssLicensesMenuActivity::class.java))
            }
        }
    }

    companion object {
        private const val SIEBEN_URL = "https://jiraiya-hh.github.io/epi-info-sieben-rust-rebuild/"
        private val ITEMS = arrayOf(
            intArrayOf(
                R.drawable.ic_outline_website_24,
                R.string.sieben_website,
                R.string.sieben_website_summary
            ),
            intArrayOf(
                R.drawable.ic_outline_website_24,
                R.string.sieben_odk,
                R.string.sieben_odk_summary
            ),
            intArrayOf(
                R.drawable.ic_outline_stars_24,
                org.odk.collect.strings.R.string.all_open_source_licenses,
                org.odk.collect.strings.R.string.all_open_source_licenses_msg
            )
        )
    }
}
