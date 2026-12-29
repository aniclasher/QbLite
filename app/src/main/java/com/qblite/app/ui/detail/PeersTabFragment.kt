package com.qblite.app.ui.detail

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.qblite.app.R
import com.qblite.app.databinding.FragmentTabPeersBinding
import kotlinx.coroutines.launch

class PeersTabFragment : Fragment() {

    private var _binding: FragmentTabPeersBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DetailViewModel by activityViewModels()
    private lateinit var adapter: PeerAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTabPeersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = PeerAdapter()
        binding.rvPeers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPeers.adapter = adapter
        binding.rvPeers.itemAnimator = null
        binding.rvPeers.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.detail.collect { detail ->
                    val peers = detail?.peers.orEmpty()
                    adapter.submitList(peers)
                    binding.tvEmpty.isVisible = peers.isEmpty()

                    var seeds = 0
                    var utp = 0
                    for (p in peers) {
                        if (p.isSeed) seeds++
                        if (p.isUtp) utp++
                    }
                    val leechers = peers.size - seeds
                    val tcp = peers.size - utp

                    binding.tvPeersSummary.text = getString(
                        R.string.detail_peers_summary_format,
                        peers.size,
                        seeds,
                        leechers
                    )
                    binding.tvPeersProto.text = getString(
                        R.string.detail_peers_proto_format,
                        utp,
                        tcp
                    )
                }
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
