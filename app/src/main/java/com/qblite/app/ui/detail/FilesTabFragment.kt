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
import com.qblite.app.databinding.FragmentTabFilesBinding
import com.qblite.app.model.FilePriority
import com.qblite.app.model.FormatUtils
import kotlinx.coroutines.launch

class FilesTabFragment : Fragment() {

    private var _binding: FragmentTabFilesBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DetailViewModel by activityViewModels()
    private lateinit var adapter: FileEntryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTabFilesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = FileEntryAdapter { fileIndex, priority ->
            viewModel.setFilePriority(fileIndex, priority)
        }

        binding.rvFiles.layoutManager = LinearLayoutManager(requireContext())
        binding.rvFiles.adapter = adapter
        binding.rvFiles.itemAnimator = null
        binding.rvFiles.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )

        binding.btnSelectAll.setOnClickListener {
            viewModel.setAllFilesPriority(FilePriority.NORMAL)
        }
        binding.btnSkipAll.setOnClickListener {
            viewModel.setAllFilesPriority(FilePriority.SKIP)
        }
        binding.btnNormalAll.setOnClickListener {
            viewModel.setAllFilesPriority(FilePriority.NORMAL)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.detail.collect { detail ->
                    val files = detail?.files.orEmpty()
                    adapter.submitList(files)
                    binding.tvEmpty.isVisible = files.isEmpty()

                    var selectedCount = 0
                    var selectedBytes = 0L
                    var totalBytes = 0L
                    for (f in files) {
                        totalBytes += f.sizeBytes
                        if (f.priority != FilePriority.SKIP) {
                            selectedCount++
                            selectedBytes += f.sizeBytes
                        }
                    }
                    binding.tvFilesSummary.text = getString(
                        R.string.detail_files_summary_format,
                        selectedCount,
                        files.size,
                        FormatUtils.formatBytes(selectedBytes),
                        FormatUtils.formatBytes(totalBytes)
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
