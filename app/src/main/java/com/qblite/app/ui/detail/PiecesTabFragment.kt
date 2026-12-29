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
import com.qblite.app.R
import com.qblite.app.databinding.FragmentTabPiecesBinding
import com.qblite.app.model.FormatUtils
import kotlinx.coroutines.launch
import java.util.Locale

class PiecesTabFragment : Fragment() {

    private var _binding: FragmentTabPiecesBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DetailViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTabPiecesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.detail.collect { detail ->
                    if (detail == null) return@collect
                    val s = detail.summary
                    val states = detail.pieceStates

                    binding.piecesBarView.setPieceStates(
                        states = states,
                        sequential = s.sequential,
                        firstLastPriority = detail.firstLastPiecePriority
                    )
                    binding.tvPiecesEmpty.isVisible = states.isEmpty()

                    binding.tvSequentialBadge.isVisible = s.sequential
                    binding.tvFirstLastBadge.isVisible = detail.firstLastPiecePriority

                    val haveCount = if (states.isNotEmpty()) {
                        FormatUtils.computePieceStats(states).have
                    } else {
                        s.numPiecesHave
                    }
                    val totalCount = if (states.isNotEmpty()) states.size else s.numPieces

                    binding.tvPiecesHave.text = if (totalCount > 0) {
                        getString(R.string.detail_pieces_count_format, haveCount, totalCount)
                    } else {
                        getString(R.string.detail_na)
                    }
                    binding.tvPieceSize.text = if (s.pieceLengthBytes > 0L) {
                        FormatUtils.formatBytes(s.pieceLengthBytes)
                    } else {
                        getString(R.string.detail_na)
                    }
                    binding.tvSequentialState.text = getString(
                        if (s.sequential) R.string.detail_yes else R.string.detail_no
                    )
                    binding.tvAvailability.text = if (s.availability >= 0f) {
                        String.format(Locale.US, "%.2f", s.availability)
                    } else {
                        getString(R.string.detail_na)
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
