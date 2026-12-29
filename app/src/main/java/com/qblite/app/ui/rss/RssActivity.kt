package com.qblite.app.ui.rss

import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.qblite.app.QbLiteApp
import com.qblite.app.R
import com.qblite.app.databinding.ActivityRssBinding
import com.qblite.app.databinding.DialogAddRssFeedBinding
import com.qblite.app.model.AddTorrentRequest
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.RssItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RssActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRssBinding
    private lateinit var app: QbLiteApp
    private lateinit var adapter: RssAdapter

    private val queryFlow = MutableStateFlow("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = QbLiteApp.from(this)
        binding = ActivityRssBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_rss_refresh -> {
                    refreshFeeds()
                    true
                }
                R.id.action_rss_manage -> {
                    showAddFeedDialog()
                    true
                }
                else -> false
            }
        }

        adapter = RssAdapter { item -> addRssItemTorrent(item) }
        binding.recyclerRss.layoutManager = LinearLayoutManager(this)
        binding.recyclerRss.adapter = adapter

        binding.fabAddFeed.setOnClickListener { showAddFeedDialog() }
        binding.btnManageFeeds.setOnClickListener { showManageFeedsDialog() }

        binding.etFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                queryFlow.value = s?.toString().orEmpty()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        observeData()
    }

    private fun observeData() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.rssStore.feeds.collect { feeds ->
                        binding.btnManageFeeds.text = getString(R.string.rss_manage_feeds, feeds.size)
                        updateEmptyState(app.rssStore.items.value.isEmpty(), feeds.isEmpty())
                    }
                }
                launch {
                    combine(app.rssStore.items, queryFlow) { _, query ->
                        app.rssStore.filterItems(query)
                    }.collect { filtered ->
                        adapter.submitList(filtered)
                        updateEmptyState(filtered.isEmpty(), app.rssStore.feeds.value.isEmpty())
                    }
                }
            }
        }
    }

    private fun updateEmptyState(listEmpty: Boolean, noFeeds: Boolean) {
        if (!listEmpty) {
            binding.rssEmptyState.visibility = View.GONE
            return
        }
        binding.rssEmptyState.visibility = View.VISIBLE
        if (noFeeds) {
            binding.tvRssEmptyTitle.setText(R.string.rss_empty_title)
            binding.tvRssEmptySubtitle.setText(R.string.rss_empty_subtitle)
        } else {
            binding.tvRssEmptyTitle.setText(R.string.rss_all_feeds)
            binding.tvRssEmptySubtitle.setText(R.string.rss_no_items)
        }
    }

    private fun showAddFeedDialog() {
        val dlgBinding = DialogAddRssFeedBinding.inflate(LayoutInflater.from(this))
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rss_add_feed)
            .setView(dlgBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_add, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = dlgBinding.etFeedUrl.text?.toString()?.trim().orEmpty()
                val name = dlgBinding.etFeedName.text?.toString()?.trim().orEmpty()
                if (!url.startsWith("http://", ignoreCase = true) &&
                    !url.startsWith("https://", ignoreCase = true)
                ) {
                    Toast.makeText(this, R.string.rss_error_url, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val feed = app.rssStore.addFeed(name, url)
                Toast.makeText(this, R.string.rss_feed_added, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                refreshSingleFeed(feed.id)
            }
        }
        dialog.show()
    }

    private fun showManageFeedsDialog() {
        val feeds = app.rssStore.feeds.value
        if (feeds.isEmpty()) {
            Toast.makeText(this, R.string.rss_no_feeds_to_manage, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = feeds.map { f ->
            if (f.lastError.isNotBlank()) "${f.name}  (Error)" else f.name
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.rss_manage_feeds, feeds.size))
            .setItems(labels) { _, idx ->
                val selected = feeds[idx]
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.rss_delete_feed_title)
                    .setMessage(getString(R.string.rss_delete_feed_msg, selected.name))
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.action_delete) { _, _ ->
                        app.rssStore.removeFeed(selected.id)
                        Toast.makeText(this, R.string.rss_feed_removed, Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
            .setNeutralButton(R.string.rss_add_feed) { _, _ -> showAddFeedDialog() }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    private fun refreshFeeds() {
        val count = app.rssStore.feeds.value.size
        if (count == 0) {
            showAddFeedDialog()
            return
        }
        binding.progressRefresh.visibility = View.VISIBLE
        Toast.makeText(this, getString(R.string.rss_refreshing, count), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = app.rssStore.refreshAll()
            binding.progressRefresh.visibility = View.GONE
            result.onSuccess { added ->
                Toast.makeText(
                    this@RssActivity,
                    getString(R.string.rss_refreshed, added),
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@RssActivity,
                    getString(R.string.rss_refresh_error, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun refreshSingleFeed(feedId: String) {
        binding.progressRefresh.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = app.rssStore.refreshFeed(feedId)
            binding.progressRefresh.visibility = View.GONE
            result.onSuccess { added ->
                Toast.makeText(
                    this@RssActivity,
                    getString(R.string.rss_refreshed, added),
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@RssActivity,
                    getString(R.string.rss_refresh_error, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun addRssItemTorrent(item: RssItem) {
        val link = item.link.trim()
        if (link.isEmpty()) return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (FormatUtils.isMagnetUri(link)) {
                    app.controller.addMagnet(
                        uri = link,
                        savePath = app.settings.getDefaultSavePath(),
                        category = item.feedName
                    )
                } else {
                    app.safHelper.readTorrentBytes(Uri.parse(link)).fold(
                        onSuccess = { bytes ->
                            app.controller.addTorrent(
                                AddTorrentRequest(
                                    torrentBytes = bytes,
                                    savePath = app.settings.getDefaultSavePath(),
                                    category = item.feedName
                                )
                            )
                        },
                        onFailure = { err -> Result.failure(err) }
                    )
                }
            }
            result.onSuccess {
                app.rssStore.markRead(item.id, true)
                Toast.makeText(this@RssActivity, R.string.toast_torrent_added, Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@RssActivity,
                    getString(R.string.error_add_failed, err.message ?: "error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
