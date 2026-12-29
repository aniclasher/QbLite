package com.qblite.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.qblite.app.model.FilePriority
import com.qblite.app.model.TorrentController
import com.qblite.app.model.TorrentDetail
import com.qblite.app.model.TorrentSummary
import kotlinx.coroutines.flow.StateFlow

class DetailViewModel(
    private val controller: TorrentController,
    val infoHash: String
) : ViewModel() {

    val detail: StateFlow<TorrentDetail?> = controller.observeTorrentDetail(infoHash)

    private var wasPresent = false

    fun markSeen() {
        wasPresent = true
    }

    fun hasBeenSeen(): Boolean = wasPresent

    fun togglePlayPause(summary: TorrentSummary) {
        if (summary.paused) {
            controller.resumeTorrent(infoHash)
        } else {
            controller.pauseTorrent(infoHash)
        }
    }

    fun forceStart() {
        controller.forceStartTorrent(infoHash)
    }

    fun setSequential(enabled: Boolean) {
        controller.setSequential(infoHash, enabled)
    }

    fun setFirstLastPiecePriority(enabled: Boolean) {
        controller.setFirstLastPiecePriority(infoHash, enabled)
    }

    fun recheck() {
        controller.recheckTorrent(infoHash)
    }

    fun getMagnetUri(): String {
        return detail.value?.magnetUri?.takeIf { it.isNotBlank() }
            ?: controller.getMagnetUri(infoHash)
    }

    fun moveStorage(newSavePath: String): Result<Unit> {
        return controller.moveStorage(infoHash, newSavePath)
    }

    fun setCategoryAndTags(category: String, tags: List<String>) {
        controller.setCategoryAndTags(infoHash, category, tags)
    }

    fun setSpeedLimits(downloadLimitBps: Int, uploadLimitBps: Int) {
        controller.setTorrentSpeedLimits(infoHash, downloadLimitBps, uploadLimitBps)
    }

    fun removeTorrent(deleteData: Boolean) {
        controller.removeTorrent(infoHash, deleteData)
    }

    fun setFilePriority(fileIndex: Int, priority: FilePriority) {
        controller.setFilePriority(infoHash, fileIndex, priority)
    }

    fun setAllFilesPriority(priority: FilePriority) {
        controller.setAllFilesPriority(infoHash, priority)
    }

    fun addTracker(url: String, tier: Int): Result<Unit> {
        return controller.addTracker(infoHash, url, tier)
    }

    fun removeTracker(url: String) {
        controller.removeTracker(infoHash, url)
    }

    fun reannounce() {
        controller.reannounce(infoHash)
    }

    class Factory(
        private val controller: TorrentController,
        private val infoHash: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DetailViewModel::class.java)) {
                return DetailViewModel(controller, infoHash) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
