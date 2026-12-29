package com.qblite.app.ui.main

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qblite.app.R
import com.qblite.app.databinding.ItemTorrentBinding
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentState
import com.qblite.app.model.TorrentSummary

class TorrentAdapter(
    private val onClick: (TorrentSummary) -> Unit,
    private val onTogglePlayPause: (TorrentSummary) -> Unit,
    private val onForceStart: (TorrentSummary) -> Unit,
    private val onToggleSequential: (TorrentSummary) -> Unit,
    private val onRecheck: (TorrentSummary) -> Unit,
    private val onEditCategoryTag: (TorrentSummary) -> Unit,
    private val onCopyMagnet: (TorrentSummary) -> Unit,
    private val onDelete: (TorrentSummary) -> Unit
) : ListAdapter<TorrentSummary, TorrentAdapter.TorrentViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TorrentViewHolder {
        val binding = ItemTorrentBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return TorrentViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TorrentViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TorrentViewHolder(
        private val binding: ItemTorrentBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: TorrentSummary) {
            val ctx = binding.root.context

            binding.tvName.text = item.name.ifBlank { item.infoHash }

            val (stateLabelRes, stateColorRes) = when (item.state) {
                TorrentState.DOWNLOADING -> R.string.state_downloading to R.color.status_downloading
                TorrentState.SEEDING -> R.string.state_seeding to R.color.status_seeding
                TorrentState.PAUSED -> R.string.state_paused to R.color.status_paused
                TorrentState.COMPLETED -> R.string.state_completed to R.color.status_completed
                TorrentState.CHECKING -> R.string.state_checking to R.color.status_checking
                TorrentState.QUEUED -> R.string.state_queued to R.color.status_paused
                TorrentState.METADATA -> R.string.state_metadata to R.color.status_checking
                TorrentState.STALLED -> R.string.state_queued to R.color.status_paused
                TorrentState.ERROR -> R.string.state_error to R.color.status_error
            }
            val stateColor = ContextCompat.getColor(ctx, stateColorRes)
            binding.tvState.text = ctx.getString(stateLabelRes).uppercase()
            binding.tvState.setTextColor(stateColor)

            binding.tvSeqBadge.visibility = if (item.sequential) View.VISIBLE else View.GONE

            val metaParts = buildList {
                if (item.category.isNotBlank()) add(item.category)
                if (item.tags.isNotEmpty()) add(item.tags.joinToString(", "))
            }
            if (metaParts.isEmpty()) {
                binding.tvCategory.visibility = View.GONE
            } else {
                binding.tvCategory.visibility = View.VISIBLE
                binding.tvCategory.text = metaParts.joinToString(" • ")
            }

            binding.tvProgressPct.text = FormatUtils.formatPercent(item.progress)
            binding.progressBar.progress = (item.progress.coerceIn(0f, 1f) * 1000f).toInt()
            binding.progressBar.setIndicatorColor(stateColor)

            val sizeTotal = if (item.wantedBytes > 0L) item.wantedBytes else item.totalBytes
            binding.tvSize.text = if (sizeTotal > 0L) {
                "${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(sizeTotal)}"
            } else {
                FormatUtils.formatBytes(item.downloadedBytes)
            }

            binding.tvDlSpeed.text = "↓ ${FormatUtils.formatSpeed(item.downloadSpeedBps)}"
            binding.tvUlSpeed.text = "↑ ${FormatUtils.formatSpeed(item.uploadSpeedBps)}"
            binding.tvPeersSeeds.text = ctx.getString(
                R.string.torrent_peers_seeds,
                item.numSeeds,
                item.numPeers
            )
            binding.tvRatio.text = ctx.getString(R.string.torrent_ratio, item.ratio)

            binding.tvEta.text = when {
                item.state == TorrentState.ERROR && item.errorMessage.isNotBlank() ->
                    item.errorMessage.take(36)
                item.state == TorrentState.DOWNLOADING ->
                    ctx.getString(R.string.torrent_eta, FormatUtils.formatEta(item.etaSeconds))
                item.state == TorrentState.SEEDING || item.progress >= 1f ->
                    ctx.getString(R.string.state_completed)
                else -> ""
            }
            binding.tvEta.setTextColor(
                if (item.state == TorrentState.ERROR) {
                    ContextCompat.getColor(ctx, R.color.status_error)
                } else {
                    ContextCompat.getColor(ctx, R.color.text_secondary)
                }
            )

            val isPaused = item.paused || item.state == TorrentState.PAUSED
            binding.btnPlayPause.setImageResource(if (isPaused) R.drawable.ic_play else R.drawable.ic_pause)
            binding.btnPlayPause.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    ctx,
                    if (isPaused) R.color.status_seeding else R.color.accent_primary
                )
            )
            binding.btnPlayPause.contentDescription = ctx.getString(
                if (isPaused) R.string.action_resume else R.string.action_pause
            )

            binding.root.setOnClickListener { onClick(item) }
            binding.btnPlayPause.setOnClickListener { onTogglePlayPause(item) }
            binding.btnMore.setOnClickListener { anchor -> showPopupMenu(anchor, item) }
        }

        private fun showPopupMenu(anchor: View, item: TorrentSummary) {
            val popup = PopupMenu(anchor.context, anchor)
            popup.menuInflater.inflate(R.menu.menu_torrent_item, popup.menu)
            popup.menu.findItem(R.id.action_sequential)?.isChecked = item.sequential
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.action_force_start -> onForceStart(item)
                    R.id.action_sequential -> onToggleSequential(item)
                    R.id.action_recheck -> onRecheck(item)
                    R.id.action_category_tag -> onEditCategoryTag(item)
                    R.id.action_details -> onClick(item)
                    R.id.action_copy_magnet -> onCopyMagnet(item)
                    R.id.action_delete -> onDelete(item)
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            popup.show()
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TorrentSummary>() {
        override fun areItemsTheSame(oldItem: TorrentSummary, newItem: TorrentSummary): Boolean =
            oldItem.infoHash == newItem.infoHash

        override fun areContentsTheSame(oldItem: TorrentSummary, newItem: TorrentSummary): Boolean =
            oldItem == newItem
    }
}
