package com.qblite.app.model

enum class TorrentState {
    DOWNLOADING,
    SEEDING,
    PAUSED,
    COMPLETED,
    CHECKING,
    QUEUED,
    METADATA,
    STALLED,
    ERROR
}

enum class FilePriority(val code: Int, val label: String) {
    SKIP(0, "Skip"),
    LOW(1, "Low"),
    NORMAL(4, "Normal"),
    HIGH(7, "High");

    companion object {
        fun fromCode(code: Int): FilePriority = when {
            code <= 0 -> SKIP
            code <= 2 -> LOW
            code >= 6 -> HIGH
            else -> NORMAL
        }
    }
}

enum class EncryptionMode(val prefValue: String) {
    PREFER("prefer"),
    REQUIRE("require"),
    DISABLE("disable");

    companion object {
        fun fromPrefValue(value: String?): EncryptionMode =
            entries.firstOrNull { it.prefValue == value } ?: PREFER
    }
}

enum class ThemeMode(val prefValue: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromPrefValue(value: String?): ThemeMode =
            entries.firstOrNull { it.prefValue == value } ?: DARK
    }
}

enum class TorrentSortField {
    NAME,
    SIZE,
    PROGRESS,
    DOWNLOAD_SPEED,
    UPLOAD_SPEED,
    ADDED
}

enum class TorrentFilter {
    ALL,
    DOWNLOADING,
    SEEDING,
    PAUSED,
    COMPLETED,
    CHECKING,
    ERROR
}

enum class TrackerStatus {
    WORKING,
    UPDATING,
    NOT_CONTACTED,
    ERROR,
    DISABLED
}

enum class PieceState(val code: Int) {
    MISSING(0),
    DOWNLOADING(1),
    HAVE(2)
}

data class TorrentSummary(
    val infoHash: String,
    val infoHashV2: String = "",
    val name: String,
    val state: TorrentState,
    val progress: Float,
    val totalBytes: Long,
    val wantedBytes: Long,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val downloadSpeedBps: Long,
    val uploadSpeedBps: Long,
    val etaSeconds: Long,
    val numSeeds: Int,
    val totalSeeds: Int,
    val numPeers: Int,
    val totalPeers: Int,
    val ratio: Float,
    val addedTimeMs: Long,
    val completedTimeMs: Long,
    val savePath: String,
    val category: String = "",
    val tags: List<String> = emptyList(),
    val sequential: Boolean = false,
    val forceStarted: Boolean = false,
    val paused: Boolean = false,
    val downloadLimitBps: Int = 0,
    val uploadLimitBps: Int = 0,
    val errorMessage: String = "",
    val hasMetadata: Boolean = true,
    val numPieces: Int = 0,
    val numPiecesHave: Int = 0,
    val pieceLengthBytes: Long = 0L,
    val availability: Float = 0f
)

data class TorrentFileEntry(
    val index: Int,
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val downloadedBytes: Long,
    val progress: Float,
    val priority: FilePriority
)

data class TorrentTrackerInfo(
    val url: String,
    val tier: Int,
    val status: TrackerStatus,
    val seeds: Int,
    val peers: Int,
    val downloaded: Int,
    val message: String,
    val updating: Boolean
)

data class TorrentPeerInfo(
    val address: String,
    val client: String,
    val downloadSpeedBps: Long,
    val uploadSpeedBps: Long,
    val progress: Float,
    val flags: String,
    val isUtp: Boolean,
    val isEncrypted: Boolean,
    val isSeed: Boolean,
    val connectionType: String
)

data class TorrentDetail(
    val summary: TorrentSummary,
    val wastedBytes: Long,
    val avgDownloadSpeedBps: Long,
    val avgUploadSpeedBps: Long,
    val createdBy: String,
    val comment: String,
    val isPrivate: Boolean,
    val files: List<TorrentFileEntry>,
    val trackers: List<TorrentTrackerInfo>,
    val peers: List<TorrentPeerInfo>,
    val pieceStates: ByteArray,
    val firstLastPiecePriority: Boolean,
    val magnetUri: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TorrentDetail) return false
        return summary == other.summary &&
            wastedBytes == other.wastedBytes &&
            avgDownloadSpeedBps == other.avgDownloadSpeedBps &&
            avgUploadSpeedBps == other.avgUploadSpeedBps &&
            createdBy == other.createdBy &&
            comment == other.comment &&
            isPrivate == other.isPrivate &&
            files == other.files &&
            trackers == other.trackers &&
            peers == other.peers &&
            pieceStates.contentEquals(other.pieceStates) &&
            firstLastPiecePriority == other.firstLastPiecePriority &&
            magnetUri == other.magnetUri
    }

    override fun hashCode(): Int {
        var result = summary.hashCode()
        result = 31 * result + wastedBytes.hashCode()
        result = 31 * result + avgDownloadSpeedBps.hashCode()
        result = 31 * result + avgUploadSpeedBps.hashCode()
        result = 31 * result + createdBy.hashCode()
        result = 31 * result + comment.hashCode()
        result = 31 * result + isPrivate.hashCode()
        result = 31 * result + files.hashCode()
        result = 31 * result + trackers.hashCode()
        result = 31 * result + peers.hashCode()
        result = 31 * result + pieceStates.contentHashCode()
        result = 31 * result + firstLastPiecePriority.hashCode()
        result = 31 * result + magnetUri.hashCode()
        return result
    }
}

data class SessionStats(
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val totalTorrents: Int = 0,
    val activeTorrents: Int = 0,
    val downloadingTorrents: Int = 0,
    val seedingTorrents: Int = 0,
    val dhtNodes: Long = 0L,
    val wifiOnlyPaused: Boolean = false,
    val batterySaverActive: Boolean = false,
    val listeningPort: Int = 0,
    val engineReady: Boolean = false,
    val engineError: String = ""
)

data class AddTorrentRequest(
    val magnetUri: String? = null,
    val torrentBytes: ByteArray? = null,
    val savePath: String? = null,
    val category: String = "",
    val tags: List<String> = emptyList(),
    val sequential: Boolean = false,
    val startPaused: Boolean = false,
    val filePriorities: Map<Int, FilePriority>? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AddTorrentRequest) return false
        return magnetUri == other.magnetUri &&
            ((torrentBytes == null && other.torrentBytes == null) ||
                (torrentBytes != null && other.torrentBytes != null && torrentBytes.contentEquals(other.torrentBytes))) &&
            savePath == other.savePath &&
            category == other.category &&
            tags == other.tags &&
            sequential == other.sequential &&
            startPaused == other.startPaused &&
            filePriorities == other.filePriorities
    }

    override fun hashCode(): Int {
        var result = magnetUri?.hashCode() ?: 0
        result = 31 * result + (torrentBytes?.contentHashCode() ?: 0)
        result = 31 * result + (savePath?.hashCode() ?: 0)
        result = 31 * result + category.hashCode()
        result = 31 * result + tags.hashCode()
        result = 31 * result + sequential.hashCode()
        result = 31 * result + startPaused.hashCode()
        result = 31 * result + (filePriorities?.hashCode() ?: 0)
        return result
    }
}

data class EngineSettings(
    val defaultSavePath: String = "",
    val downloadLimitKbps: Int = 0,
    val uploadLimitKbps: Int = 0,
    val maxActiveDownloads: Int = 3,
    val maxActiveSeeds: Int = 3,
    val maxActiveTotal: Int = 6,
    val maxConnections: Int = 200,
    val enableDht: Boolean = true,
    val enablePex: Boolean = true,
    val enableLsd: Boolean = true,
    val enableUtp: Boolean = true,
    val enableUpnp: Boolean = true,
    val encryptionMode: EncryptionMode = EncryptionMode.PREFER,
    val listenPort: Int = 6881,
    val wifiOnly: Boolean = false,
    val batterySaverThrottle: Boolean = true,
    val keepAwakeWhileActive: Boolean = true,
    val startOnBoot: Boolean = false,
    val pauseAllOnExit: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK
)

data class RssFeed(
    val id: String,
    val name: String,
    val url: String,
    val lastUpdatedMs: Long = 0L,
    val lastError: String = ""
)

data class RssItem(
    val id: String,
    val feedId: String,
    val feedName: String,
    val title: String,
    val link: String,
    val description: String,
    val pubDateMs: Long,
    val sizeBytes: Long,
    val isRead: Boolean = false
)

data class PieceStats(
    val total: Int,
    val have: Int,
    val downloading: Int,
    val missing: Int
)
