package com.qblite.app.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.MenuItem
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayoutMediator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.qblite.app.QbLiteApp
import com.qblite.app.R
import com.qblite.app.databinding.ActivityDetailBinding
import com.qblite.app.databinding.DialogMoveStorageBinding
import com.qblite.app.model.Constants
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentDetail
import com.qblite.app.model.TorrentState
import com.qblite.app.model.TorrentSummary
import kotlinx.coroutines.launch

class TorrentDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding
    private lateinit var infoHash: String

    private val app by lazy { QbLiteApp.from(this) }

    private val viewModel: DetailViewModel by viewModels {
        DetailViewModel.Factory(app.controller, infoHash)
    }

    private var currentDetail: TorrentDetail? = null
    private var tabMediator: TabLayoutMediator? = null
    private var pendingMovePathInput: TextInputEditText? = null
    private var finishing = false

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val resolution = app.safHelper.resolveOrFallbackPath(uri)
        pendingMovePathInput?.setText(resolution.path)
        if (resolution.usedFallback) {
            Toast.makeText(this, resolution.message, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val hash = intent.getStringExtra(Constants.EXTRA_INFO_HASH).orEmpty()
        if (hash.isBlank()) {
            Toast.makeText(this, R.string.detail_torrent_not_found, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        infoHash = hash

        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupPager()
        observeDetail()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            handleMenuItem(item)
        }
        binding.btnPlayPause.setOnClickListener {
            currentDetail?.summary?.let { viewModel.togglePlayPause(it) }
        }
    }

    private fun setupPager() {
        val adapter = DetailPagerAdapter(this)
        binding.viewPager.adapter = adapter
        binding.viewPager.offscreenPageLimit = 1

        tabMediator = TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, pos ->
            tab.text = when (pos) {
                DetailPagerAdapter.TAB_STATS -> getString(R.string.detail_tab_stats)
                DetailPagerAdapter.TAB_FILES -> getString(R.string.detail_tab_files)
                DetailPagerAdapter.TAB_TRACKERS -> getString(R.string.detail_tab_trackers)
                DetailPagerAdapter.TAB_PEERS -> getString(R.string.detail_tab_peers)
                DetailPagerAdapter.TAB_PIECES -> getString(R.string.detail_tab_pieces)
                else -> ""
            }
        }.also { it.attach() }
    }

    private fun observeDetail() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var emittedAny = false
                viewModel.detail.collect { detail ->
                    if (detail == null) {
                        if (viewModel.hasBeenSeen() || emittedAny) {
                            handleMissingTorrent()
                        }
                        emittedAny = true
                        return@collect
                    }
                    emittedAny = true
                    viewModel.markSeen()
                    currentDetail = detail
                    bindHeader(detail.summary)
                }
            }
        }
    }

    private fun handleMissingTorrent() {
        if (finishing) return
        finishing = true
        Toast.makeText(this, R.string.detail_torrent_not_found, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun bindHeader(summary: TorrentSummary) {
        binding.toolbar.title = summary.name.ifBlank { summary.infoHash }

        val stateColorRes = when (summary.state) {
            TorrentState.DOWNLOADING, TorrentState.METADATA -> R.color.status_downloading
            TorrentState.SEEDING, TorrentState.COMPLETED -> R.color.status_seeding
            TorrentState.PAUSED, TorrentState.QUEUED, TorrentState.STALLED -> R.color.status_paused
            TorrentState.CHECKING -> R.color.status_checking
            TorrentState.ERROR -> R.color.status_error
        }
        val stateColor = ContextCompat.getColor(this, stateColorRes)
        binding.tvStateBadge.text = summary.state.name
        binding.tvStateBadge.setTextColor(stateColor)

        binding.tvProgressPercent.text = FormatUtils.formatPercent(summary.progress)
        binding.progressBar.progress = (summary.progress.coerceIn(0f, 1f) * 1000f).toInt()
        binding.progressBar.setIndicatorColor(stateColor)

        val dl = FormatUtils.formatSpeed(summary.downloadSpeedBps)
        val ul = FormatUtils.formatSpeed(summary.uploadSpeedBps)
        binding.tvSpeeds.text = "${getString(R.string.detail_speed_dl_format, dl)}  ${getString(R.string.detail_speed_ul_format, ul)}"

        val iconRes = if (summary.paused) R.drawable.ic_detail_play else R.drawable.ic_detail_pause
        val descRes = if (summary.paused) R.string.detail_action_play else R.string.detail_action_pause
        binding.btnPlayPause.setImageResource(iconRes)
        binding.btnPlayPause.contentDescription = getString(descRes)

        binding.toolbar.menu.findItem(R.id.action_sequential)?.isChecked = summary.sequential
    }

    private fun handleMenuItem(item: MenuItem): Boolean {
        val summary = currentDetail?.summary ?: return false
        return when (item.itemId) {
            R.id.action_force_start -> {
                viewModel.forceStart()
                Toast.makeText(this, R.string.detail_force_start_on, Toast.LENGTH_SHORT).show()
                true
            }
            R.id.action_sequential -> {
                val next = !summary.sequential
                viewModel.setSequential(next)
                item.isChecked = next
                Toast.makeText(
                    this,
                    if (next) R.string.detail_sequential_on else R.string.detail_sequential_off,
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
            R.id.action_recheck -> {
                viewModel.recheck()
                Toast.makeText(this, R.string.detail_recheck_started, Toast.LENGTH_SHORT).show()
                true
            }
            R.id.action_copy_magnet -> {
                val magnet = viewModel.getMagnetUri()
                if (magnet.isNotBlank()) {
                    copyToClipboard(getString(R.string.detail_menu_copy_magnet), magnet)
                    Toast.makeText(this, R.string.detail_magnet_copied, Toast.LENGTH_SHORT).show()
                }
                true
            }
            R.id.action_move_storage -> {
                showMoveStorageDialog(summary.savePath)
                true
            }
            R.id.action_edit_category_tag -> {
                showCategoryTagDialog(summary)
                true
            }
            R.id.action_limit_speeds -> {
                showSpeedLimitsDialog(summary)
                true
            }
            R.id.action_delete -> {
                showDeleteDialog(summary)
                true
            }
            else -> false
        }
    }

    private fun showMoveStorageDialog(currentPath: String) {
        val dialogBinding = DialogMoveStorageBinding.inflate(layoutInflater)
        dialogBinding.etMovePath.setText(currentPath)
        pendingMovePathInput = dialogBinding.etMovePath

        dialogBinding.btnPickFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_dialog_move_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.detail_dialog_cancel, null)
            .setPositiveButton(R.string.detail_dialog_move) { _, _ ->
                val target = dialogBinding.etMovePath.text?.toString()?.trim().orEmpty()
                if (target.isEmpty()) {
                    Toast.makeText(this, R.string.detail_invalid_path, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewModel.moveStorage(target)
                    .onSuccess {
                        Toast.makeText(this, R.string.detail_storage_moved, Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            this,
                            err.message ?: getString(R.string.detail_invalid_path),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .setOnDismissListener {
                pendingMovePathInput = null
            }
            .create()
        dialog.show()
    }

    private fun showCategoryTagDialog(summary: TorrentSummary) {
        val container = createDialogContainer()
        val (tilCat, etCat) = createInputField(
            hint = getString(R.string.detail_dialog_category_hint),
            initial = summary.category,
            inputType = InputType.TYPE_CLASS_TEXT
        )
        val (tilTags, etTags) = createInputField(
            hint = getString(R.string.detail_dialog_tags_hint),
            initial = FormatUtils.joinTags(summary.tags),
            inputType = InputType.TYPE_CLASS_TEXT,
            topMarginDp = 12
        )
        container.addView(tilCat)
        container.addView(tilTags)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_dialog_category_title)
            .setView(container)
            .setNegativeButton(R.string.detail_dialog_cancel, null)
            .setPositiveButton(R.string.detail_dialog_save) { _, _ ->
                val category = etCat.text?.toString()?.trim().orEmpty()
                val tags = FormatUtils.parseTags(etTags.text?.toString().orEmpty())
                viewModel.setCategoryAndTags(category, tags)
                Toast.makeText(this, R.string.detail_category_updated, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showSpeedLimitsDialog(summary: TorrentSummary) {
        val container = createDialogContainer()
        val currentDlKbps = if (summary.downloadLimitBps > 0) summary.downloadLimitBps / 1024 else 0
        val currentUlKbps = if (summary.uploadLimitBps > 0) summary.uploadLimitBps / 1024 else 0

        val (tilDl, etDl) = createInputField(
            hint = getString(R.string.detail_dialog_limits_dl_hint),
            initial = currentDlKbps.toString(),
            inputType = InputType.TYPE_CLASS_NUMBER
        )
        val (tilUl, etUl) = createInputField(
            hint = getString(R.string.detail_dialog_limits_ul_hint),
            initial = currentUlKbps.toString(),
            inputType = InputType.TYPE_CLASS_NUMBER,
            topMarginDp = 12
        )
        container.addView(tilDl)
        container.addView(tilUl)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_dialog_limits_title)
            .setView(container)
            .setNegativeButton(R.string.detail_dialog_cancel, null)
            .setPositiveButton(R.string.detail_dialog_apply) { _, _ ->
                val dlKbps = etDl.text?.toString()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                val ulKbps = etUl.text?.toString()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                viewModel.setSpeedLimits(dlKbps * 1024, ulKbps * 1024)
                Toast.makeText(this, R.string.detail_limits_updated, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showDeleteDialog(summary: TorrentSummary) {
        val container = createDialogContainer()
        val cbDeleteFiles = CheckBox(this).apply {
            text = getString(R.string.detail_dialog_delete_files)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
        container.addView(cbDeleteFiles)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_dialog_delete_title)
            .setMessage(getString(R.string.detail_dialog_delete_message, summary.name))
            .setView(container)
            .setNegativeButton(R.string.detail_dialog_cancel, null)
            .setPositiveButton(R.string.detail_dialog_delete) { _, _ ->
                finishing = true
                viewModel.removeTorrent(cbDeleteFiles.isChecked)
                finish()
            }
            .show()
    }

    private fun createDialogContainer(): LinearLayout {
        val hPad = dp(20)
        val vPad = dp(8)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, vPad, hPad, 0)
        }
    }

    private fun createInputField(
        hint: String,
        initial: String,
        inputType: Int,
        topMarginDp: Int = 0
    ): Pair<TextInputLayout, TextInputEditText> {
        val til = TextInputLayout(this).apply {
            this.hint = hint
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (topMarginDp > 0) topMargin = dp(topMarginDp)
            }
        }
        val et = TextInputEditText(til.context).apply {
            setText(initial)
            this.inputType = inputType
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
        til.addView(et)
        return til to et
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        tabMediator?.detach()
        tabMediator = null
        pendingMovePathInput = null
        super.onDestroy()
    }

    companion object {
        fun createIntent(context: Context, infoHash: String): Intent {
            return Intent(context, TorrentDetailActivity::class.java).apply {
                putExtra(Constants.EXTRA_INFO_HASH, infoHash)
            }
        }
    }
}
