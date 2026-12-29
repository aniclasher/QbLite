package com.qblite.app.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qblite.app.R
import com.qblite.app.databinding.ItemTrackerBinding
import com.qblite.app.model.TorrentTrackerInfo
import com.qblite.app.model.TrackerStatus

class TrackerAdapter(
    private val onCopyUrl: (String) -> Unit,
    private val onRemoveTracker: (String) -> Unit
) : ListAdapter<TorrentTrackerInfo, TrackerAdapter.TrackerViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TrackerViewHolder {
        val binding = ItemTrackerBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TrackerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TrackerViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TrackerViewHolder(
        private val binding: ItemTrackerBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(tracker: TorrentTrackerInfo) {
            val ctx = binding.root.context
            binding.tvTrackerUrl.text = tracker.url
            binding.tvTrackerTier.text = ctx.getString(R.string.detail_tracker_tier_format, tracker.tier)

            val (statusRes, colorRes) = when {
                tracker.updating -> R.string.detail_tracker_status_updating to R.color.status_checking
                tracker.status == TrackerStatus.WORKING -> R.string.detail_tracker_status_working to R.color.status_seeding
                tracker.status == TrackerStatus.UPDATING -> R.string.detail_tracker_status_updating to R.color.status_checking
                tracker.status == TrackerStatus.ERROR -> R.string.detail_tracker_status_error to R.color.status_error
                tracker.status == TrackerStatus.DISABLED -> R.string.detail_tracker_status_disabled to R.color.status_paused
                else -> R.string.detail_tracker_status_idle to R.color.text_secondary
            }
            binding.tvTrackerStatus.setText(statusRes)
            binding.tvTrackerStatus.setTextColor(ContextCompat.getColor(ctx, colorRes))

            binding.tvTrackerStats.text = ctx.getString(
                R.string.detail_tracker_stats_format,
                tracker.seeds.coerceAtLeast(0),
                tracker.peers.coerceAtLeast(0),
                tracker.downloaded.coerceAtLeast(0)
            )

            binding.tvTrackerMessage.isVisible = tracker.message.isNotBlank()
            binding.tvTrackerMessage.text = tracker.message

            binding.btnCopyTracker.setOnClickListener { onCopyUrl(tracker.url) }
            binding.btnRemoveTracker.setOnClickListener { onRemoveTracker(tracker.url) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TorrentTrackerInfo>() {
        override fun areItemsTheSame(oldItem: TorrentTrackerInfo, newItem: TorrentTrackerInfo): Boolean =
            oldItem.url == newItem.url

        override fun areContentsTheSame(oldItem: TorrentTrackerInfo, newItem: TorrentTrackerInfo): Boolean =
            oldItem == newItem
    }
}
