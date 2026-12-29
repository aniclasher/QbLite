package com.qblite.app.ui.detail

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qblite.app.R
import com.qblite.app.databinding.ItemFileEntryBinding
import com.qblite.app.model.FilePriority
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentFileEntry

class FileEntryAdapter(
    private val onPriorityChanged: (fileIndex: Int, priority: FilePriority) -> Unit
) : ListAdapter<TorrentFileEntry, FileEntryAdapter.FileViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileViewHolder {
        val binding = ItemFileEntryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FileViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FileViewHolder(
        private val binding: ItemFileEntryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: TorrentFileEntry) {
            val ctx = binding.root.context
            binding.tvFilePath.text = entry.path.ifBlank { entry.name }
            binding.tvFileSize.text = FormatUtils.formatBytes(entry.sizeBytes)
            binding.tvFileProgress.text = FormatUtils.formatPercent(entry.progress)
            binding.fileProgressBar.progress = (entry.progress.coerceIn(0f, 1f) * 1000f).toInt()

            val included = entry.priority != FilePriority.SKIP
            binding.cbInclude.isChecked = included
            binding.cbInclude.setOnClickListener {
                val target = if (binding.cbInclude.isChecked) FilePriority.NORMAL else FilePriority.SKIP
                onPriorityChanged(entry.index, target)
            }

            val (labelRes, colorRes) = when (entry.priority) {
                FilePriority.SKIP -> R.string.detail_priority_skip to R.color.status_paused
                FilePriority.LOW -> R.string.detail_priority_low to R.color.text_secondary
                FilePriority.NORMAL -> R.string.detail_priority_normal to R.color.accent_primary
                FilePriority.HIGH -> R.string.detail_priority_high to R.color.status_checking
            }
            binding.tvPriorityChip.setText(labelRes)
            binding.tvPriorityChip.setTextColor(ContextCompat.getColor(ctx, colorRes))
            binding.tvPriorityChip.setOnClickListener { anchor ->
                showPriorityMenu(anchor, entry.index)
            }

            val alpha = if (included) 1f else 0.55f
            binding.tvFilePath.alpha = alpha
            binding.tvFileSize.alpha = alpha
            binding.tvFileProgress.alpha = alpha
            binding.fileProgressBar.alpha = alpha
        }

        private fun showPriorityMenu(anchor: View, fileIndex: Int) {
            val popup = PopupMenu(anchor.context, anchor)
            popup.menu.add(0, FilePriority.SKIP.code, 0, R.string.detail_priority_skip)
            popup.menu.add(0, FilePriority.LOW.code, 1, R.string.detail_priority_low)
            popup.menu.add(0, FilePriority.NORMAL.code, 2, R.string.detail_priority_normal)
            popup.menu.add(0, FilePriority.HIGH.code, 3, R.string.detail_priority_high)
            popup.setOnMenuItemClickListener { item ->
                val priority = FilePriority.fromCode(item.itemId)
                onPriorityChanged(fileIndex, priority)
                true
            }
            popup.show()
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TorrentFileEntry>() {
        override fun areItemsTheSame(oldItem: TorrentFileEntry, newItem: TorrentFileEntry): Boolean =
            oldItem.index == newItem.index

        override fun areContentsTheSame(oldItem: TorrentFileEntry, newItem: TorrentFileEntry): Boolean =
            oldItem == newItem
    }
}
