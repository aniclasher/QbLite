package com.qblite.app.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.qblite.app.R
import com.qblite.app.databinding.DialogAddTrackerBinding
import com.qblite.app.databinding.FragmentTabTrackersBinding
import kotlinx.coroutines.launch

class TrackersTabFragment : Fragment() {

    private var _binding: FragmentTabTrackersBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DetailViewModel by activityViewModels()
    private lateinit var adapter: TrackerAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTabTrackersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = TrackerAdapter(
            onCopyUrl = { url ->
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Tracker URL", url))
                Toast.makeText(
                    requireContext(),
                    getString(R.string.detail_copied_to_clipboard, url),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onRemoveTracker = { url ->
                viewModel.removeTracker(url)
                Toast.makeText(requireContext(), R.string.detail_tracker_removed, Toast.LENGTH_SHORT).show()
            }
        )

        binding.rvTrackers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTrackers.adapter = adapter
        binding.rvTrackers.itemAnimator = null

        binding.btnAddTracker.setOnClickListener { showAddTrackerDialog() }
        binding.btnReannounceAll.setOnClickListener {
            viewModel.reannounce()
            Toast.makeText(requireContext(), R.string.detail_reannounce_sent, Toast.LENGTH_SHORT).show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.detail.collect { detail ->
                    val trackers = detail?.trackers.orEmpty()
                    adapter.submitList(trackers)
                    binding.tvEmpty.isVisible = trackers.isEmpty()
                }
            }
        }
    }

    private fun showAddTrackerDialog() {
        val dialogBinding = DialogAddTrackerBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.detail_dialog_add_tracker_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.detail_dialog_cancel, null)
            .setPositiveButton(R.string.detail_dialog_add) { _, _ ->
                val url = dialogBinding.etTrackerUrl.text?.toString()?.trim().orEmpty()
                val tier = dialogBinding.etTrackerTier.text?.toString()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                if (url.isEmpty() || !url.contains("://")) {
                    Toast.makeText(requireContext(), R.string.detail_invalid_tracker, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewModel.addTracker(url, tier)
                    .onSuccess {
                        Toast.makeText(requireContext(), R.string.detail_tracker_added, Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            requireContext(),
                            err.message ?: getString(R.string.detail_invalid_tracker),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
