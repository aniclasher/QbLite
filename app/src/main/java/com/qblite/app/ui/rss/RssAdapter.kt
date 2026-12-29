package com.qblite.app.ui.rss

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qblite.app.R
import com.qblite.app.databinding.ItemRssBinding
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.RssItem

class RssAdapter(
    private val onAddClick: (RssItem) -> Unit
) : ListAdapter<RssItem, RssAdapter.RssViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RssViewHolder {
        val binding = ItemRssBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return RssViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RssViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class RssViewHolder(
        private val binding: ItemRssBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: RssItem) {
            val ctx = binding.root.context
            binding.tvRssTitle.text = item.title
            binding.tvRssTitle.alpha = if (item.isRead) 0.65f else 1f
            binding.tvRssFeedName.text = item.feedName
            binding.tvRssSize.text = if (item.sizeBytes > 0L) FormatUtils.formatBytes(item.sizeBytes) else ""
            binding.tvRssDate.text = if (item.pubDateMs > 0L) FormatUtils.formatTimestamp(item.pubDateMs) else ""

            binding.btnAddRssItem.setText(if (item.isRead) R.string.rss_added else R.string.rss_add_torrent)
            binding.btnAddRssItem.setOnClickListener { onAddClick(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<RssItem>() {
        override fun areItemsTheSame(oldItem: RssItem, newItem: RssItem): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: RssItem, newItem: RssItem): Boolean =
            oldItem == newItem
    }
}
