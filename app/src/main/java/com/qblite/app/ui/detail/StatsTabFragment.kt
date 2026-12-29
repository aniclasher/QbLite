package com.qblite.app.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.qblite.app.R
import com.qblite.app.databinding.FragmentTabStatsBinding
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentDetail
import kotlinx.coroutines.launch
import java.util.Locale

class StatsTabFragment : Fragment() {

    private var _binding: FragmentTabStatsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DetailViewModel by activityViewModels()

    private val valueViews = mutableMapOf<String, TextView>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTabStatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        buildRows()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.detail.collect { detail ->
                    if (detail != null) {
                        bindDetail(detail)
                    }
                }
            }
        }
    }

    private fun buildRows() {
        valueViews.clear()
        binding.rowsTransfer.removeAllViews()
        binding.rowsInfo.removeAllViews()
        binding.rowsConnections.removeAllViews()

        // Transfer
        addRow(binding.rowsTransfer, KEY_DL_SPEED, R.string.detail_stats_dl_speed)
        addRow(binding.rowsTransfer, KEY_UL_SPEED, R.string.detail_stats_ul_speed)
        addRow(binding.rowsTransfer, KEY_DL_AVG, R.string.detail_stats_dl_avg)
        addRow(binding.rowsTransfer, KEY_UL_AVG, R.string.detail_stats_ul_avg)
        addRow(binding.rowsTransfer, KEY_DOWNLOADED, R.string.detail_stats_downloaded)
        addRow(binding.rowsTransfer, KEY_UPLOADED, R.string.detail_stats_uploaded)
        addRow(binding.rowsTransfer, KEY_TOTAL_SIZE, R.string.detail_stats_total_size)
        addRow(binding.rowsTransfer, KEY_RATIO, R.string.detail_stats_ratio)
        addRow(binding.rowsTransfer, KEY_ETA, R.string.detail_stats_eta)
        addRow(binding.rowsTransfer, KEY_WASTED, R.string.detail_stats_wasted)

        // Info
        addRow(binding.rowsInfo, KEY_HASH_V1, R.string.detail_stats_infohash_v1, copyable = true)
        addRow(binding.rowsInfo, KEY_HASH_V2, R.string.detail_stats_infohash_v2, copyable = true)
        addRow(binding.rowsInfo, KEY_SAVE_PATH, R.string.detail_stats_save_path, copyable = true)
        addRow(binding.rowsInfo, KEY_CATEGORY, R.string.detail_stats_category)
        addRow(binding.rowsInfo, KEY_TAGS, R.string.detail_stats_tags)
        addRow(binding.rowsInfo, KEY_ADDED, R.string.detail_stats_added)
        addRow(binding.rowsInfo, KEY_COMPLETED, R.string.detail_stats_completed)
        addRow(binding.rowsInfo, KEY_CREATED_BY, R.string.detail_stats_created_by)
        addRow(binding.rowsInfo, KEY_COMMENT, R.string.detail_stats_comment)
        addRow(binding.rowsInfo, KEY_PIECES, R.string.detail_stats_pieces)
        addRow(binding.rowsInfo, KEY_PRIVATE, R.string.detail_stats_private)

        // Connections
        addRow(binding.rowsConnections, KEY_SEEDS, R.string.detail_stats_seeds)
        addRow(binding.rowsConnections, KEY_PEERS, R.string.detail_stats_peers)
        addRow(binding.rowsConnections, KEY_AVAILABILITY, R.string.detail_stats_availability)
        addRow(binding.rowsConnections, KEY_SEQUENTIAL, R.string.detail_stats_sequential)
        addRow(binding.rowsConnections, KEY_DL_LIMIT, R.string.detail_stats_dl_limit)
        addRow(binding.rowsConnections, KEY_UL_LIMIT, R.string.detail_stats_ul_limit)
    }

    private fun addRow(
        parent: LinearLayout,
        key: String,
        labelRes: Int,
        copyable: Boolean = false
    ) {
        val ctx = parent.context
        val vPad = (5f * resources.displayMetrics.density).toInt()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, vPad, 0, vPad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val labelText = getString(labelRes)
        val tvLabel = TextView(ctx).apply {
            text = labelText
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                0.38f
            )
        }

        val tvValue = TextView(ctx).apply {
            text = getString(R.string.detail_na)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            textSize = 12.5f
            gravity = Gravity.END
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                0.62f
            )
        }

        if (copyable) {
            row.isClickable = true
            row.isFocusable = true
            row.setOnClickListener {
                val content = tvValue.text?.toString().orEmpty()
                val na = getString(R.string.detail_na)
                if (content.isNotBlank() && content != na) {
                    val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(labelText, content))
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.detail_copied_to_clipboard, labelText),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        row.addView(tvLabel)
        row.addView(tvValue)
        parent.addView(row)
        valueViews[key] = tvValue
    }

    private fun bindDetail(detail: TorrentDetail) {
        val s = detail.summary
        val na = getString(R.string.detail_na)
        val yes = getString(R.string.detail_yes)
        val no = getString(R.string.detail_no)
        val unlimited = getString(R.string.detail_unlimited)

        set(KEY_DL_SPEED, FormatUtils.formatSpeed(s.downloadSpeedBps))
        set(KEY_UL_SPEED, FormatUtils.formatSpeed(s.uploadSpeedBps))
        set(KEY_DL_AVG, FormatUtils.formatSpeed(detail.avgDownloadSpeedBps))
        set(KEY_UL_AVG, FormatUtils.formatSpeed(detail.avgUploadSpeedBps))
        set(KEY_DOWNLOADED, FormatUtils.formatBytes(s.downloadedBytes))
        set(KEY_UPLOADED, FormatUtils.formatBytes(s.uploadedBytes))
        set(KEY_TOTAL_SIZE, FormatUtils.formatBytes(s.totalBytes))
        set(KEY_RATIO, FormatUtils.formatRatio(s.ratio))
        set(KEY_ETA, FormatUtils.formatEta(s.etaSeconds))
        set(KEY_WASTED, FormatUtils.formatBytes(detail.wastedBytes))

        set(KEY_HASH_V1, s.infoHash.ifBlank { na })
        set(KEY_HASH_V2, s.infoHashV2.ifBlank { na })
        set(KEY_SAVE_PATH, s.savePath.ifBlank { na })
        set(KEY_CATEGORY, s.category.ifBlank { na })
        set(KEY_TAGS, FormatUtils.joinTags(s.tags).ifBlank { na })
        set(KEY_ADDED, FormatUtils.formatTimestamp(s.addedTimeMs))
        set(KEY_COMPLETED, FormatUtils.formatTimestamp(s.completedTimeMs))
        set(KEY_CREATED_BY, detail.createdBy.ifBlank { na })
        set(KEY_COMMENT, detail.comment.ifBlank { na })
        val pieceText = if (s.numPieces > 0) {
            getString(
                R.string.detail_stats_pieces_format,
                s.numPiecesHave,
                s.numPieces,
                FormatUtils.formatBytes(s.pieceLengthBytes)
            )
        } else {
            na
        }
        set(KEY_PIECES, pieceText)
        set(KEY_PRIVATE, if (detail.isPrivate) yes else no)

        set(KEY_SEEDS, getString(R.string.detail_stats_conn_format, s.numSeeds, s.totalSeeds))
        set(KEY_PEERS, getString(R.string.detail_stats_conn_format, s.numPeers, s.totalPeers))
        set(KEY_AVAILABILITY, if (s.availability >= 0f) String.format(Locale.US, "%.2f", s.availability) else na)
        set(KEY_SEQUENTIAL, if (s.sequential) yes else no)
        set(
            KEY_DL_LIMIT,
            if (s.downloadLimitBps > 0) FormatUtils.formatSpeed(s.downloadLimitBps.toLong()) else unlimited
        )
        set(
            KEY_UL_LIMIT,
            if (s.uploadLimitBps > 0) FormatUtils.formatSpeed(s.uploadLimitBps.toLong()) else unlimited
        )
    }

    private fun set(key: String, value: String) {
        valueViews[key]?.text = value
    }

    override fun onDestroyView() {
        valueViews.clear()
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val KEY_DL_SPEED = "dl_speed"
        const val KEY_UL_SPEED = "ul_speed"
        const val KEY_DL_AVG = "dl_avg"
        const val KEY_UL_AVG = "ul_avg"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_UPLOADED = "uploaded"
        const val KEY_TOTAL_SIZE = "total_size"
        const val KEY_RATIO = "ratio"
        const val KEY_ETA = "eta"
        const val KEY_WASTED = "wasted"
        const val KEY_HASH_V1 = "hash_v1"
        const val KEY_HASH_V2 = "hash_v2"
        const val KEY_SAVE_PATH = "save_path"
        const val KEY_CATEGORY = "category"
        const val KEY_TAGS = "tags"
        const val KEY_ADDED = "added"
        const val KEY_COMPLETED = "completed"
        const val KEY_CREATED_BY = "created_by"
        const val KEY_COMMENT = "comment"
        const val KEY_PIECES = "pieces"
        const val KEY_PRIVATE = "private"
        const val KEY_SEEDS = "seeds"
        const val KEY_PEERS = "peers"
        const val KEY_AVAILABILITY = "availability"
        const val KEY_SEQUENTIAL = "sequential"
        const val KEY_DL_LIMIT = "dl_limit"
        const val KEY_UL_LIMIT = "ul_limit"
    }
}
