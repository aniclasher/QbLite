package com.qblite.app.model

import kotlinx.coroutines.flow.StateFlow

interface TorrentController {
    val torrents: StateFlow<List<TorrentSummary>>
    val sessionStats: StateFlow<SessionStats>
    val categories: StateFlow<List<String>>

    fun start()
    fun shutdown(saveOnly: Boolean = false)

    fun addTorrent(request: AddTorrentRequest): Result<String>
    fun addMagnet(
        uri: String,
        savePath: String? = null,
        category: String = "",
        tags: List<String> = emptyList(),
        sequential: Boolean = false,
        startPaused: Boolean = false
    ): Result<String>

    fun pauseTorrent(infoHash: String)
    fun resumeTorrent(infoHash: String)
    fun forceStartTorrent(infoHash: String)
    fun pauseAll()
    fun resumeAll()
    fun recheckTorrent(infoHash: String)
    fun removeTorrent(infoHash: String, deleteData: Boolean)

    fun setSequential(infoHash: String, enabled: Boolean)
    fun setFirstLastPiecePriority(infoHash: String, enabled: Boolean)
    fun setFilePriority(infoHash: String, fileIndex: Int, priority: FilePriority)
    fun setAllFilesPriority(infoHash: String, priority: FilePriority)
    fun setTorrentSpeedLimits(infoHash: String, downloadLimitBps: Int, uploadLimitBps: Int)
    fun setCategoryAndTags(infoHash: String, category: String, tags: List<String>)

    fun addTracker(infoHash: String, trackerUrl: String, tier: Int = 0): Result<Unit>
    fun removeTracker(infoHash: String, trackerUrl: String)
    fun reannounce(infoHash: String)

    fun moveStorage(infoHash: String, newSavePath: String): Result<Unit>
    fun getMagnetUri(infoHash: String): String
    fun observeTorrentDetail(infoHash: String): StateFlow<TorrentDetail?>

    fun setForegroundUiActive(active: Boolean)
    fun applySettings(settings: EngineSettings)
    fun setWifiOnlyPaused(paused: Boolean)
    fun setBatterySaverActive(active: Boolean)
    fun saveResumeDataNow()
    fun hasActiveTorrents(): Boolean
    fun getTorrentSummary(infoHash: String): TorrentSummary?
    fun exportTorrentFile(infoHash: String): ByteArray?
}
