package com.qblite.app.engine

import org.libtorrent4j.AlertListener
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.StateUpdateAlert
import org.libtorrent4j.alerts.StorageMovedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert

class LibtorrentAlertBridge(
    private val onAddTorrent: (AddTorrentAlert) -> Unit,
    private val onMetadataReceived: (MetadataReceivedAlert) -> Unit,
    private val onSaveResumeData: (SaveResumeDataAlert) -> Unit,
    private val onTorrentFinished: (TorrentFinishedAlert) -> Unit,
    private val onTorrentError: (TorrentErrorAlert) -> Unit,
    private val onStorageMoved: (StorageMovedAlert) -> Unit,
    private val onStateUpdate: (StateUpdateAlert) -> Unit,
    private val onTorrentChanged: (Alert<*>) -> Unit
) : AlertListener {

    private val subscribedTypes = intArrayOf(
        AlertType.ADD_TORRENT.swig(),
        AlertType.METADATA_RECEIVED.swig(),
        AlertType.SAVE_RESUME_DATA.swig(),
        AlertType.TORRENT_FINISHED.swig(),
        AlertType.TORRENT_ERROR.swig(),
        AlertType.STORAGE_MOVED.swig(),
        AlertType.STATE_UPDATE.swig(),
        AlertType.TORRENT_PAUSED.swig(),
        AlertType.TORRENT_RESUMED.swig(),
        AlertType.TORRENT_CHECKED.swig(),
        AlertType.STATE_CHANGED.swig()
    )

    override fun types(): IntArray = subscribedTypes

    override fun alert(alert: Alert<*>) {
        when (alert.type()) {
            AlertType.ADD_TORRENT -> (alert as? AddTorrentAlert)?.let(onAddTorrent)
            AlertType.METADATA_RECEIVED -> (alert as? MetadataReceivedAlert)?.let(onMetadataReceived)
            AlertType.SAVE_RESUME_DATA -> (alert as? SaveResumeDataAlert)?.let(onSaveResumeData)
            AlertType.TORRENT_FINISHED -> (alert as? TorrentFinishedAlert)?.let(onTorrentFinished)
            AlertType.TORRENT_ERROR -> (alert as? TorrentErrorAlert)?.let(onTorrentError)
            AlertType.STORAGE_MOVED -> (alert as? StorageMovedAlert)?.let(onStorageMoved)
            AlertType.STATE_UPDATE -> (alert as? StateUpdateAlert)?.let(onStateUpdate)
            AlertType.TORRENT_PAUSED,
            AlertType.TORRENT_RESUMED,
            AlertType.TORRENT_CHECKED,
            AlertType.STATE_CHANGED -> onTorrentChanged(alert)
            else -> Unit
        }
    }
}
