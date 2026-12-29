package com.qblite.app.ui.main

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.qblite.app.QbLiteApp
import com.qblite.app.R
import com.qblite.app.databinding.ActivityMainBinding
import com.qblite.app.databinding.DialogAddTorrentBinding
import com.qblite.app.databinding.DialogCategoryTagBinding
import com.qblite.app.databinding.DialogDeleteTorrentBinding
import com.qblite.app.model.AddTorrentRequest
import com.qblite.app.model.Constants
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentFilter
import com.qblite.app.model.TorrentSortField
import com.qblite.app.model.TorrentState
import com.qblite.app.model.TorrentSummary
import com.qblite.app.service.TorrentService
import com.qblite.app.ui.detail.TorrentDetailActivity
import com.qblite.app.ui.rss.RssActivity
import com.qblite.app.ui.settings.SettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: QbLiteApp
    private lateinit var adapter: TorrentAdapter
    private val viewModel: MainViewModel by viewModels()

    private var serviceBound = false
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            serviceBound = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceBound = false
        }
    }

    // Active add-dialog state for SAF callbacks
    private var activeAddDialogBinding: DialogAddTorrentBinding? = null
    private var pendingTorrentBytes: ByteArray? = null
    private var pendingTorrentFileName: String? = null

    private val requestNotificationPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, R.string.toast_notification_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private val pickTorrentForDialog = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            loadTorrentFileIntoDialog(uri)
        }
    }

    private val pickTorrentQuick = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            showAddTorrentDialog(initialTorrentUri = uri)
        }
    }

    private val pickSaveFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val resolved = app.safHelper.resolveOrFallbackPath(uri)
            activeAddDialogBinding?.etSavePath?.setText(resolved.path)
            if (resolved.usedFallback) {
                Toast.makeText(this, resolved.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = QbLiteApp.from(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupRecyclerView()
        setupFilters()
        setupEmptyState()
        observeFlows()
        requestNotificationPermissionIfNeeded()

        TorrentService.start(this)
        app.controller.start()

        handleIncomingIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        app.controller.setForegroundUiActive(true)
        bindTorrentService()
    }

    override fun onStop() {
        app.controller.setForegroundUiActive(false)
        unbindTorrentService()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun bindTorrentService() {
        if (!serviceBound) {
            val intent = Intent(this, TorrentService::class.java)
            runCatching {
                bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }
        }
    }

    private fun unbindTorrentService() {
        if (serviceBound) {
            runCatching { unbindService(serviceConnection) }
            serviceBound = false
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setOnMenuItemClickListener { item -> handleMenuClick(item) }
        val searchItem = binding.toolbar.menu.findItem(R.id.action_search)
        val searchView = searchItem?.actionView as? SearchView
        searchView?.queryHint = getString(R.string.action_search)
        searchView?.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                viewModel.setSearchQuery(query.orEmpty())
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                viewModel.setSearchQuery(newText.orEmpty())
                return true
            }
        })
        binding.fabAdd.setOnClickListener { showAddTorrentDialog() }
    }

    private fun handleMenuClick(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_sort -> {
                showSortMenu(binding.toolbar)
                true
            }
            R.id.action_rss -> {
                startActivity(Intent(this, RssActivity::class.java))
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.action_pause_all -> {
                app.controller.pauseAll()
                true
            }
            R.id.action_resume_all -> {
                app.controller.resumeAll()
                true
            }
            R.id.action_exit -> {
                Toast.makeText(this, R.string.toast_exit_confirm, Toast.LENGTH_SHORT).show()
                TorrentService.sendAction(this, Constants.ACTION_EXIT_APP)
                finish()
                true
            }
            else -> false
        }
    }

    private fun showSortMenu(anchor: View) {
        val currentField = viewModel.sortField.value
        val currentAsc = viewModel.sortAscending.value
        val popup = PopupMenu(this, anchor, android.view.Gravity.END)
        val fields = listOf(
            TorrentSortField.NAME to R.string.sort_name,
            TorrentSortField.SIZE to R.string.sort_size,
            TorrentSortField.PROGRESS to R.string.sort_progress,
            TorrentSortField.DOWNLOAD_SPEED to R.string.sort_dl_speed,
            TorrentSortField.UPLOAD_SPEED to R.string.sort_ul_speed,
            TorrentSortField.ADDED to R.string.sort_date_added
        )
        fields.forEachIndexed { idx, (field, labelRes) ->
            val title = getString(labelRes) + if (field == currentField) {
                if (currentAsc) "  ↑" else "  ↓"
            } else ""
            popup.menu.add(Menu.NONE, idx, idx, title)
        }
        popup.setOnMenuItemClickListener { menuItem ->
            val chosen = fields.getOrNull(menuItem.itemId)?.first ?: return@setOnMenuItemClickListener false
            val nextAsc = if (chosen == currentField) !currentAsc else (chosen == TorrentSortField.NAME)
            viewModel.setSort(chosen, nextAsc)
            true
        }
        popup.show()
    }

    private fun setupRecyclerView() {
        adapter = TorrentAdapter(
            onClick = { item -> openDetails(item.infoHash) },
            onTogglePlayPause = { item ->
                if (item.paused || item.state == TorrentState.PAUSED) {
                    app.controller.resumeTorrent(item.infoHash)
                } else {
                    app.controller.pauseTorrent(item.infoHash)
                }
            },
            onForceStart = { item -> app.controller.forceStartTorrent(item.infoHash) },
            onToggleSequential = { item ->
                val next = !item.sequential
                app.controller.setSequential(item.infoHash, next)
                Toast.makeText(
                    this,
                    if (next) R.string.toast_sequential_on else R.string.toast_sequential_off,
                    Toast.LENGTH_SHORT
                ).show()
            },
            onRecheck = { item ->
                app.controller.recheckTorrent(item.infoHash)
                Toast.makeText(this, R.string.toast_recheck_started, Toast.LENGTH_SHORT).show()
            },
            onEditCategoryTag = { item -> showCategoryTagDialog(item) },
            onCopyMagnet = { item -> copyMagnetLink(item.infoHash) },
            onDelete = { item -> showDeleteDialog(item) }
        )
        binding.recyclerTorrents.layoutManager = LinearLayoutManager(this)
        binding.recyclerTorrents.adapter = adapter
        binding.recyclerTorrents.itemAnimator = null
    }

    private fun setupFilters() {
        binding.chipGroupFilters.setOnCheckedStateChangeListener { _, checkedIds ->
            val filter = when (checkedIds.firstOrNull()) {
                R.id.chipDownloading -> TorrentFilter.DOWNLOADING
                R.id.chipSeeding -> TorrentFilter.SEEDING
                R.id.chipPaused -> TorrentFilter.PAUSED
                R.id.chipCompleted -> TorrentFilter.COMPLETED
                R.id.chipChecking -> TorrentFilter.CHECKING
                R.id.chipError -> TorrentFilter.ERROR
                else -> TorrentFilter.ALL
            }
            viewModel.setFilter(filter)
        }
    }

    private fun setupEmptyState() {
        binding.btnEmptyAddMagnet.setOnClickListener { showAddTorrentDialog() }
        binding.btnEmptyOpenFile.setOnClickListener {
            pickTorrentQuick.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
        }
    }

    private fun observeFlows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.visibleTorrents.collect { list ->
                        adapter.submitList(list)
                        updateEmptyState(list.isEmpty(), app.controller.torrents.value.isEmpty())
                    }
                }
                launch {
                    viewModel.sessionStats.collect { stats ->
                        binding.tvTotalDlSpeed.text = FormatUtils.formatSpeed(stats.downloadSpeedBps)
                        binding.tvTotalUlSpeed.text = FormatUtils.formatSpeed(stats.uploadSpeedBps)
                        binding.tvActiveCount.text = getString(
                            R.string.header_active_total,
                            stats.activeTorrents,
                            stats.totalTorrents
                        )
                        binding.tvDhtNodes.text = getString(R.string.header_dht_nodes, stats.dhtNodes)

                        when {
                            stats.wifiOnlyPaused -> {
                                binding.tvStatusBadge.visibility = View.VISIBLE
                                binding.tvStatusBadge.text = getString(R.string.badge_paused_wifi)
                            }
                            stats.batterySaverActive -> {
                                binding.tvStatusBadge.visibility = View.VISIBLE
                                binding.tvStatusBadge.text = getString(R.string.badge_battery_saver)
                            }
                            else -> binding.tvStatusBadge.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun updateEmptyState(listEmpty: Boolean, noTorrentsAtAll: Boolean) {
        if (!listEmpty) {
            binding.emptyState.visibility = View.GONE
            return
        }
        binding.emptyState.visibility = View.VISIBLE
        if (noTorrentsAtAll) {
            binding.tvEmptyTitle.setText(R.string.empty_title)
            binding.tvEmptySubtitle.setText(R.string.empty_subtitle)
            binding.emptyActions.visibility = View.VISIBLE
        } else {
            binding.tvEmptyTitle.setText(R.string.empty_no_match_title)
            binding.tvEmptySubtitle.setText(R.string.empty_no_match_subtitle)
            binding.emptyActions.visibility = View.GONE
        }
    }

    private fun openDetails(infoHash: String) {
        val intent = Intent(this, TorrentDetailActivity::class.java).apply {
            putExtra(Constants.EXTRA_INFO_HASH, infoHash)
        }
        startActivity(intent)
    }

    private fun copyMagnetLink(infoHash: String) {
        val magnet = app.controller.getMagnetUri(infoHash)
        if (magnet.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Magnet", magnet))
        Toast.makeText(this, R.string.toast_magnet_copied, Toast.LENGTH_SHORT).show()
    }

    private fun showDeleteDialog(item: TorrentSummary) {
        val dlgBinding = DialogDeleteTorrentBinding.inflate(LayoutInflater.from(this))
        dlgBinding.tvDeleteMessage.text = getString(R.string.dialog_delete_message, item.name)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_delete_title)
            .setView(dlgBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                app.controller.removeTorrent(item.infoHash, dlgBinding.cbDeleteFiles.isChecked)
                Toast.makeText(this, R.string.toast_torrent_deleted, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showCategoryTagDialog(item: TorrentSummary) {
        val dlgBinding = DialogCategoryTagBinding.inflate(LayoutInflater.from(this))
        dlgBinding.etCategory.setText(item.category)
        dlgBinding.etTags.setText(FormatUtils.joinTags(item.tags))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_category_title)
            .setView(dlgBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val cat = dlgBinding.etCategory.text?.toString()?.trim().orEmpty()
                val tags = FormatUtils.parseTags(dlgBinding.etTags.text?.toString().orEmpty())
                app.controller.setCategoryAndTags(item.infoHash, cat, tags)
            }
            .show()
    }

    private fun showAddTorrentDialog(
        initialMagnet: String? = null,
        initialTorrentUri: Uri? = null
    ) {
        val dlgBinding = DialogAddTorrentBinding.inflate(LayoutInflater.from(this))
        activeAddDialogBinding = dlgBinding
        pendingTorrentBytes = null
        pendingTorrentFileName = null

        val magnetPrefill = initialMagnet ?: readMagnetFromClipboard()
        if (!magnetPrefill.isNullOrBlank()) {
            dlgBinding.etMagnet.setText(magnetPrefill)
        }
        dlgBinding.etSavePath.setText(app.settings.getDefaultSavePath())

        dlgBinding.tilMagnet.setEndIconOnClickListener {
            val clip = readClipboardText()
            if (!clip.isNullOrBlank()) {
                dlgBinding.etMagnet.setText(clip)
            }
        }

        dlgBinding.btnPickTorrentFile.setOnClickListener {
            pickTorrentForDialog.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
        }

        dlgBinding.btnBrowseSavePath.setOnClickListener {
            pickSaveFolder.launch(null)
        }

        if (initialTorrentUri != null) {
            loadTorrentFileIntoDialog(initialTorrentUri)
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_add_title)
            .setView(dlgBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_add, null)
            .create()

        dialog.setOnDismissListener {
            activeAddDialogBinding = null
            pendingTorrentBytes = null
            pendingTorrentFileName = null
        }

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val magnetText = dlgBinding.etMagnet.text?.toString()?.trim().orEmpty()
                val torrentBytes = pendingTorrentBytes
                if (torrentBytes == null && !FormatUtils.isMagnetUri(magnetText)) {
                    Toast.makeText(this, R.string.error_invalid_torrent_input, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val savePath = dlgBinding.etSavePath.text?.toString()?.trim().orEmpty()
                    .ifBlank { app.settings.getDefaultSavePath() }
                val category = dlgBinding.etCategory.text?.toString()?.trim().orEmpty()
                val tags = FormatUtils.parseTags(dlgBinding.etTags.text?.toString().orEmpty())
                val sequential = dlgBinding.switchSequential.isChecked
                val startPaused = dlgBinding.switchStartPaused.isChecked

                val request = AddTorrentRequest(
                    magnetUri = if (torrentBytes == null) magnetText else null,
                    torrentBytes = torrentBytes,
                    savePath = savePath,
                    category = category,
                    tags = tags,
                    sequential = sequential,
                    startPaused = startPaused
                )
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        app.controller.addTorrent(request)
                    }
                    result.onSuccess {
                        Toast.makeText(this@MainActivity, R.string.toast_torrent_added, Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    }.onFailure { err ->
                        Toast.makeText(
                            this@MainActivity,
                            getString(R.string.error_add_failed, err.message ?: "unknown"),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun loadTorrentFileIntoDialog(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.safHelper.readTorrentBytes(uri)
            }
            result.onSuccess { bytes ->
                pendingTorrentBytes = bytes
                val name = resolveDisplayName(uri) ?: "selected.torrent"
                pendingTorrentFileName = name
                activeAddDialogBinding?.tvSelectedFile?.apply {
                    text = getString(R.string.dialog_add_file_selected, name)
                    visibility = View.VISIBLE
                }
            }.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.error_add_failed, err.message ?: "read error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        when (data.scheme?.lowercase()) {
            "magnet" -> showAddTorrentDialog(initialMagnet = data.toString())
            "content", "file", "http", "https" -> showAddTorrentDialog(initialTorrentUri = data)
        }
        intent.data = null
    }

    private fun readClipboardText(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0).coerceToText(this)?.toString()?.trim()
    }

    private fun readMagnetFromClipboard(): String? {
        val text = readClipboardText() ?: return null
        return if (FormatUtils.isMagnetUri(text)) text else null
    }
}
