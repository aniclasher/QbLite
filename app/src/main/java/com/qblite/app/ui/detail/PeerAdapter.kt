package com.qblite.app.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qblite.app.R
import com.qblite.app.databinding.ItemPeerBinding
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentPeerInfo

class PeerAdapter : ListAdapter<TorrentPeerInfo, PeerAdapter.PeerViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PeerViewHolder {
        val binding = ItemPeerBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PeerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PeerViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class PeerViewHolder(
        private val binding: ItemPeerBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(peer: TorrentPeerInfo) {
            val ctx = binding.root.context
            binding.tvPeerEndpoint.text = peer.address
            binding.tvPeerClient.text = peer.client.ifBlank {
                ctx.getString(R.string.detail_peer_unknown_client)
            }

            val badges = buildList {
                if (peer.isUtp) add("uTP") else if (peer.connectionType.isNotBlank()) add(peer.connectionType)
                if (peer.isEncrypted) add("ENC")
                if (peer.isSeed) add("SEED")
                if (peer.flags.isNotBlank()) add(peer.flags)
            }
            val badgeText = badges.joinToString(" · ")
            binding.tvPeerFlags.isVisible = badgeText.isNotBlank()
            binding.tvPeerFlags.text = badgeText

            binding.tvPeerProgress.text = FormatUtils.formatPercent(peer.progress)
            binding.peerProgressBar.progress = (peer.progress.coerceIn(0f, 1f) * 1000f).toInt()
            val barColor = if (peer.isSeed) R.color.status_seeding else R.color.status_downloading
            binding.peerProgressBar.setIndicatorColor(ContextCompat.getColor(ctx, barColor))

            binding.tvPeerSpeeds.text = ctx.getString(
                R.string.detail_peer_speeds_format,
                FormatUtils.formatSpeed(peer.downloadSpeedBps),
                FormatUtils.formatSpeed(peer.uploadSpeedBps)
            )
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TorrentPeerInfo>() {
        override fun areItemsTheSame(oldItem: TorrentPeerInfo, newItem: TorrentPeerInfo): Boolean =
            oldItem.address == newItem.address

        override fun areContentsTheSame(oldItem: TorrentPeerInfo, newItem: TorrentPeerInfo): Boolean =
            oldItem == newItem
    }
}
