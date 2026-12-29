package com.qblite.app.engine

import android.content.Context
import com.qblite.app.model.AddTorrentRequest
import com.qblite.app.model.EngineSettings
import com.qblite.app.model.FilePriority
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.PieceState
import com.qblite.app.model.SessionStats
import com.qblite.app.model.TorrentController
import com.qblite.app.model.TorrentDetail
import com.qblite.app.model.TorrentFileEntry
import com.qblite.app.model.TorrentPeerInfo
import com.qblite.app.model.TorrentState
import com.qblite.app.model.TorrentSummary
import com.qblite.app.model.TorrentTrackerInfo
import com.qblite.app.model.TrackerStatus
import com.qblite.app.service.NotificationHelper
import com.qblite.app.storage.PersistedTorrentRecord
import com.qblite.app.storage.SafStorageHelper
import com.qblite.app.storage.SettingsRepository
import com.qblite.app.storage.TorrentStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.PeerInfo
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.StateUpdateAlert
import org.libtorrent4j.alerts.StorageMovedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.peer_info
import org.libtorrent4j.swig.session_handle
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class TorrentEngine(
    private val context: Context,
    private val store: TorrentStore,
    private val settingsRepo: SettingsRepository,
    private val safHelper: SafStorageHelper
) : TorrentController {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notificationHelper = NotificationHelper(context)

    private val _torrents = MutableStateFlow<List<TorrentSummary>>(emptyList())
    override val torrents: StateFlow<List<TorrentSummary>> = _torrents.asStateFlow()

    private val _sessionStats = MutableStateFlow(SessionStats())
    override val sessionStats: StateFlow<SessionStats> = _sessionStats.asStateFlow()

    private val _categories = MutableStateFlow<List<String>>(emptyList())
    override val categories: StateFlow<List<String>> = _categories.asStateFlow()

    private val detailFlows = ConcurrentHashMap<String, MutableStateFlow<TorrentDetail?>>()
    private val metadataMap = ConcurrentHashMap<String, TorrentMeta>()
    private val errorMessages = ConcurrentHashMap<String, String>()
    private val completedNotified = ConcurrentHashMap.newKeySet<String>()
    private val torrentExtras = ConcurrentHashMap<String, Pair<String, String>>() // hash -> (createdBy, comment)

    private var sessionManager: SessionManager? = null
    private var alertBridge: LibtorrentAlertBridge? = null
    private var tickerJob: Job? = null

    private val started = AtomicBoolean(false)
    private val foregroundUiActive = AtomicBoolean(true)
    private val wifiOnlyPaused = AtomicBoolean(false)
    private val batterySaverActive = AtomicBoolean(false)

    @Volatile
    private var currentSettings: EngineSettings = settingsRepo.current()

    @Volatile
    private var lastMetadataSaveMs: Long = 0L

    private data class TorrentMeta(
        val infoHash: String,
        var name: String,
        var savePath: String,
        var magnetUri: String = "",
        var category: String = "",
        var tags: List<String> = emptyList(),
        var sequential: Boolean = false,
        var firstLastPriority: Boolean = false,
        var forceStarted: Boolean = false,
        var paused: Boolean = false,
        var addedTimeMs: Long = System.currentTimeMillis(),
        var completedTimeMs: Long = 0L,
        var downloadLimitBps: Int = 0,
        var uploadLimitBps: Int = 0
    )

    override fun start() {
        if (!started.compareAndSet(false, true)) return
        engineScope.launch {
            try {
                notificationHelper.ensureChannels()
                currentSettings = settingsRepo.current()
                val pack = SessionConfigBuilder.buildSettingsPack(
                    currentSettings,
                    batterySaverActive.get()
                )
                val sm = SessionManager(false)
                val bridge = LibtorrentAlertBridge(
                    onAddTorrent = ::handleAddTorrentAlert,
                    onMetadataReceived = ::handleMetadataReceivedAlert,
                    onSaveResumeData = ::handleSaveResumeDataAlert,
                    onTorrentFinished = ::handleTorrentFinishedAlert,
                    onTorrentError = ::handleTorrentErrorAlert,
                    onStorageMoved = ::handleStorageMovedAlert,
                    onStateUpdate = ::handleStateUpdateAlert,
                    onTorrentChanged = ::handleTorrentChangedAlert
                )
                sm.addListener(bridge)
                sm.start(SessionParams(pack))
                sessionManager = sm
                alertBridge = bridge

                restorePersistedTorrents(sm)
                if (wifiOnlyPaused.get()) {
                    sm.pause()
                }
                publishSnapshot()
                startTicker()
            } catch (t: Throwable) {
                started.set(false)
                _sessionStats.value = _sessionStats.value.copy(
                    engineReady = false,
                    engineError = t.message ?: t.javaClass.simpleName
                )
            }
        }
    }

    override fun shutdown(saveOnly: Boolean) {
        saveResumeDataNow()
        persistMetadata()
        if (saveOnly) return
        tickerJob?.cancel()
        tickerJob = null
        val sm = sessionManager
        if (sm != null) {
            runCatching {
                alertBridge?.let { sm.removeListener(it) }
                sm.stop()
            }
        }
        sessionManager = null
        alertBridge = null
        started.set(false)
        _sessionStats.value = _sessionStats.value.copy(
            engineReady = false,
            downloadSpeedBps = 0L,
            uploadSpeedBps = 0L,
            activeTorrents = 0
        )
    }

    override fun addTorrent(request: AddTorrentRequest): Result<String> = runCatching {
        val sm = ensureSessionRunning()
        val resolvedDir = safHelper.ensureWritableDirectory(
            request.savePath ?: settingsRepo.getDefaultSavePath()
        ).absolutePath

        val params: AddTorrentParams
        val infoHashHex: String
        var magnetUri = request.magnetUri?.trim().orEmpty()
        var torrentBytes = request.torrentBytes

        when {
            torrentBytes != null && torrentBytes.isNotEmpty() -> {
                val ti = TorrentInfo(torrentBytes)
                if (!ti.isValid) error("Invalid .torrent file")
                infoHashHex = ti.infoHash().toHex().lowercase(Locale.US)
                params = AddTorrentParams().apply {
                    setTorrentInfo(ti)
                    setSavePath(resolvedDir)
                }
                store.saveTorrentFile(infoHashHex, torrentBytes)
            }
            magnetUri.isNotEmpty() -> {
                if (!FormatUtils.isMagnetUri(magnetUri)) {
                    error("Invalid magnet URI")
                }
                val ec = error_code()
                val swigParams = libtorrent.parse_magnet_uri(magnetUri, ec)
                if (ec.value() != 0) {
                    error("Failed to parse magnet: ${ec.message()}")
                }
                params = AddTorrentParams(swigParams)
                params.setSavePath(resolvedDir)
                infoHashHex = params.getInfoHashes().getBest().toHex().lowercase(Locale.US)
                    .ifEmpty { FormatUtils.extractMagnetInfoHash(magnetUri).orEmpty() }
            }
            else -> error("Provide either a magnet URI or a .torrent file")
        }

        if (infoHashHex.isEmpty()) error("Unable to determine torrent infohash")

        // Apply initial flags
        var flags = params.getFlags()
        flags = flags.and_(TorrentFlags.AUTO_MANAGED.inv())
        if (request.sequential) {
            flags = flags.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        }
        if (request.startPaused) {
            flags = flags.or_(TorrentFlags.PAUSED)
        } else {
            flags = flags.and_(TorrentFlags.PAUSED.inv())
            flags = flags.or_(TorrentFlags.AUTO_MANAGED)
        }
        params.setFlags(flags)

        request.filePriorities?.takeIf { it.isNotEmpty() }?.let { priosMap ->
            val ti = params.getTorrentInfo()
            if (ti != null && ti.isValid) {
                val arr = Array(ti.numFiles()) { idx ->
                    toLibtorrentPriority(priosMap[idx] ?: FilePriority.NORMAL)
                }
                params.filePriorities(arr)
            }
        }

        val existing = metadataMap[infoHashHex]
        val initialName = params.getName().orEmpty()
            .ifBlank { params.getTorrentInfo()?.name().orEmpty() }
            .ifBlank { existing?.name.orEmpty() }
            .ifBlank { infoHashHex.take(12) }

        metadataMap[infoHashHex] = TorrentMeta(
            infoHash = infoHashHex,
            name = initialName,
            savePath = resolvedDir,
            magnetUri = magnetUri,
            category = request.category.trim(),
            tags = request.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            sequential = request.sequential,
            firstLastPriority = existing?.firstLastPriority ?: false,
            forceStarted = false,
            paused = request.startPaused,
            addedTimeMs = existing?.addedTimeMs ?: System.currentTimeMillis(),
            completedTimeMs = existing?.completedTimeMs ?: 0L,
            downloadLimitBps = existing?.downloadLimitBps ?: 0,
            uploadLimitBps = existing?.uploadLimitBps ?: 0
        )

        val addEc = error_code()
        sm.swig().add_torrent(params.swig(), addEc)
        if (addEc.value() != 0) {
            error("libtorrent add_torrent failed: ${addEc.message()}")
        }

        errorMessages.remove(infoHashHex)
        persistMetadata()
        publishSnapshot()
        infoHashHex
    }

    override fun addMagnet(
        uri: String,
        savePath: String?,
        category: String,
        tags: List<String>,
        sequential: Boolean,
        startPaused: Boolean
    ): Result<String> = addTorrent(
        AddTorrentRequest(
            magnetUri = uri,
            savePath = savePath,
            category = category,
            tags = tags,
            sequential = sequential,
            startPaused = startPaused
        )
    )

    override fun pauseTorrent(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
            h.pause()
        }
        metadataMap[key]?.let {
            it.paused = true
            it.forceStarted = false
        }
        persistMetadata()
        publishSnapshot()
    }

    override fun resumeTorrent(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            h.setFlags(TorrentFlags.AUTO_MANAGED)
            h.resume()
        }
        metadataMap[key]?.let {
            it.paused = false
            it.forceStarted = false
        }
        errorMessages.remove(key)
        persistMetadata()
        publishSnapshot()
    }

    override fun forceStartTorrent(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
            h.resume()
        }
        metadataMap[key]?.let {
            it.paused = false
            it.forceStarted = true
        }
        errorMessages.remove(key)
        persistMetadata()
        publishSnapshot()
    }

    override fun pauseAll() {
        val sm = sessionManager ?: return
        for (h in allHandles(sm)) {
            val key = handleKey(h)
            runCatching {
                h.unsetFlags(TorrentFlags.AUTO_MANAGED)
                h.pause()
            }
            metadataMap[key]?.let {
                it.paused = true
                it.forceStarted = false
            }
        }
        persistMetadata()
        publishSnapshot()
    }

    override fun resumeAll() {
        val sm = sessionManager ?: return
        if (wifiOnlyPaused.get()) {
            // Do not override Wi-Fi-only pause while on metered/cellular.
            return
        }
        sm.resume()
        for (h in allHandles(sm)) {
            val key = handleKey(h)
            runCatching {
                h.setFlags(TorrentFlags.AUTO_MANAGED)
                h.resume()
            }
            metadataMap[key]?.paused = false
        }
        persistMetadata()
        publishSnapshot()
    }

    override fun recheckTorrent(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { it.forceRecheck() }
        errorMessages.remove(key)
        publishSnapshot()
    }

    override fun removeTorrent(infoHash: String, deleteData: Boolean) {
        val key = infoHash.lowercase(Locale.US)
        val sm = sessionManager
        if (sm != null) {
            val handle = findHandle(sm, key)
            if (handle != null && handle.isValid) {
                if (deleteData) {
                    sm.remove(handle, session_handle.delete_files.or_(session_handle.delete_partfile))
                } else {
                    sm.remove(handle)
                }
            }
        }
        metadataMap.remove(key)
        errorMessages.remove(key)
        completedNotified.remove(key)
        torrentExtras.remove(key)
        detailFlows.remove(key)?.value = null
        store.deleteArtifacts(key)
        persistMetadata()
        publishSnapshot()
    }

    override fun setSequential(infoHash: String, enabled: Boolean) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            if (enabled) h.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            else h.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        }
        metadataMap[key]?.sequential = enabled
        persistMetadata()
        publishSnapshot()
    }

    override fun setFirstLastPiecePriority(infoHash: String, enabled: Boolean) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            val ti = h.torrentFile() ?: return@withHandle
            if (!ti.isValid) return@withHandle
            val fs = ti.files()
            for (fileIdx in 0 until ti.numFiles()) {
                val filePrio = h.filePriority(fileIdx)
                if (filePrio == Priority.IGNORE) continue
                val first = fs.pieceIndexAtFile(fileIdx)
                val last = fs.lastPieceIndexAtFile(fileIdx)
                val targetPrio = if (enabled) Priority.TOP_PRIORITY else filePrio
                if (first in 0 until ti.numPieces()) h.piecePriority(first, targetPrio)
                if (last in 0 until ti.numPieces()) h.piecePriority(last, targetPrio)
            }
        }
        metadataMap[key]?.firstLastPriority = enabled
        persistMetadata()
        publishSnapshot()
    }

    override fun setFilePriority(infoHash: String, fileIndex: Int, priority: FilePriority) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            h.filePriority(fileIndex, toLibtorrentPriority(priority))
            if (h.needSaveResumeData()) h.saveResumeData()
        }
        publishSnapshot()
    }

    override fun setAllFilesPriority(infoHash: String, priority: FilePriority) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            val ti = h.torrentFile() ?: return@withHandle
            val prios = Array(ti.numFiles()) { toLibtorrentPriority(priority) }
            h.prioritizeFiles(prios)
            if (h.needSaveResumeData()) h.saveResumeData()
        }
        publishSnapshot()
    }

    override fun setTorrentSpeedLimits(infoHash: String, downloadLimitBps: Int, uploadLimitBps: Int) {
        val key = infoHash.lowercase(Locale.US)
        val dl = downloadLimitBps.coerceAtLeast(0)
        val ul = uploadLimitBps.coerceAtLeast(0)
        withHandle(key) { h ->
            h.setDownloadLimit(dl)
            h.setUploadLimit(ul)
        }
        metadataMap[key]?.let {
            it.downloadLimitBps = dl
            it.uploadLimitBps = ul
        }
        persistMetadata()
        publishSnapshot()
    }

    override fun setCategoryAndTags(infoHash: String, category: String, tags: List<String>) {
        val key = infoHash.lowercase(Locale.US)
        metadataMap[key]?.let {
            it.category = category.trim()
            it.tags = tags.map { t -> t.trim() }.filter { t -> t.isNotEmpty() }.distinct()
        }
        persistMetadata()
        publishSnapshot()
    }

    override fun addTracker(infoHash: String, trackerUrl: String, tier: Int): Result<Unit> = runCatching {
        val clean = trackerUrl.trim()
        if (clean.isEmpty() || (!clean.startsWith("http://") && !clean.startsWith("https://") && !clean.startsWith("udp://") && !clean.startsWith("wss://"))) {
            error("Tracker URL must start with http://, https://, udp://, or wss://")
        }
        val key = infoHash.lowercase(Locale.US)
        val h = findHandle(sessionManager ?: error("Engine not started"), key) ?: error("Torrent not found")
        val entry = AnnounceEntry(clean).apply {
            tier(tier.coerceIn(0, 255).toShort())
        }
        h.addTracker(entry)
        h.forceReannounce()
        h.saveResumeData()
        publishSnapshot()
    }

    override fun removeTracker(infoHash: String, trackerUrl: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            val remaining = h.trackers().filterNot { it.url() == trackerUrl }
            h.replaceTrackers(remaining)
            h.saveResumeData()
        }
        publishSnapshot()
    }

    override fun reannounce(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        withHandle(key) { h ->
            h.forceReannounce(0, -1, TorrentHandle.IGNORE_MIN_INTERVAL)
            h.forceDHTAnnounce()
            h.forceLSDAnnounce()
        }
    }

    override fun moveStorage(infoHash: String, newSavePath: String): Result<Unit> = runCatching {
        val dir = File(newSavePath)
        if (!safHelper.canWriteDirectory(dir)) {
            error("Selected directory is not directly writable by the engine. Choose an accessible folder.")
        }
        val key = infoHash.lowercase(Locale.US)
        val h = findHandle(sessionManager ?: error("Engine not started"), key) ?: error("Torrent not found")
        h.moveStorage(dir.absolutePath)
        metadataMap[key]?.savePath = dir.absolutePath
        persistMetadata()
        publishSnapshot()
    }

    override fun getMagnetUri(infoHash: String): String {
        val key = infoHash.lowercase(Locale.US)
        val sm = sessionManager
        if (sm != null) {
            val h = findHandle(sm, key)
            if (h != null && h.isValid) {
                val uri = runCatching { h.makeMagnetUri() }.getOrNull().orEmpty()
                if (uri.isNotEmpty()) return uri
            }
        }
        return metadataMap[key]?.magnetUri.orEmpty().ifEmpty { "magnet:?xt=urn:btih:$key" }
    }

    override fun observeTorrentDetail(infoHash: String): StateFlow<TorrentDetail?> {
        val key = infoHash.lowercase(Locale.US)
        val flow = detailFlows.getOrPut(key) { MutableStateFlow(null) }
        refreshDetail(key)
        return flow.asStateFlow()
    }

    override fun setForegroundUiActive(active: Boolean) {
        foregroundUiActive.set(active)
    }

    override fun applySettings(settings: EngineSettings) {
        currentSettings = settings
        val sm = sessionManager ?: return
        val pack = SessionConfigBuilder.buildSettingsPack(settings, batterySaverActive.get())
        runCatching { sm.applySettings(pack) }
    }

    override fun setWifiOnlyPaused(paused: Boolean) {
        val changed = wifiOnlyPaused.getAndSet(paused) != paused
        if (!changed) return
        val sm = sessionManager ?: return
        if (paused) {
            sm.pause()
        } else {
            sm.resume()
        }
        publishSnapshot()
    }

    override fun setBatterySaverActive(active: Boolean) {
        val changed = batterySaverActive.getAndSet(active) != active
        if (!changed) return
        val sm = sessionManager ?: return
        val pack = SessionConfigBuilder.buildSettingsPack(currentSettings, active)
        runCatching { sm.applySettings(pack) }
        publishSnapshot()
    }

    override fun saveResumeDataNow() {
        val sm = sessionManager ?: return
        for (h in allHandles(sm)) {
            if (h.isValid && h.needSaveResumeData()) {
                runCatching { h.saveResumeData(TorrentHandle.SAVE_INFO_DICT) }
            }
        }
        persistMetadata()
    }

    override fun hasActiveTorrents(): Boolean {
        val list = _torrents.value
        return list.any {
            it.state == TorrentState.DOWNLOADING ||
                it.state == TorrentState.SEEDING ||
                it.state == TorrentState.METADATA ||
                it.state == TorrentState.CHECKING
        }
    }

    override fun getTorrentSummary(infoHash: String): TorrentSummary? {
        val key = infoHash.lowercase(Locale.US)
        return _torrents.value.firstOrNull { it.infoHash == key }
    }

    override fun exportTorrentFile(infoHash: String): ByteArray? {
        val key = infoHash.lowercase(Locale.US)
        return store.loadTorrentFile(key)
    }

    private fun ensureSessionRunning(): SessionManager {
        sessionManager?.let { return it }
        start()
        // Wait briefly for startup if called immediately after start()
        val deadline = System.currentTimeMillis() + 5_000L
        while (sessionManager == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L)
        }
        return sessionManager ?: error(_sessionStats.value.engineError.ifBlank { "Engine is starting up" })
    }

    private fun restorePersistedTorrents(sm: SessionManager) {
        val records = store.loadAll()
        for (r in records) {
            val meta = TorrentMeta(
                infoHash = r.infoHash,
                name = r.name,
                savePath = safHelper.ensureWritableDirectory(r.savePath).absolutePath,
                magnetUri = r.magnetUri,
                category = r.category,
                tags = r.tags,
                sequential = r.sequential,
                firstLastPriority = r.firstLastPriority,
                forceStarted = r.forceStarted,
                paused = r.paused,
                addedTimeMs = r.addedTimeMs,
                completedTimeMs = r.completedTimeMs,
                downloadLimitBps = r.downloadLimitBps,
                uploadLimitBps = r.uploadLimitBps
            )
            metadataMap[r.infoHash] = meta

            runCatching {
                val resumeBytes = store.loadResumeData(r.infoHash)
                val torrentBytes = store.loadTorrentFile(r.infoHash)
                val params: AddTorrentParams? = when {
                    resumeBytes != null && resumeBytes.isNotEmpty() -> {
                        val ec = error_code()
                        val vec = Vectors.bytes2byte_vector(resumeBytes)
                        val p = libtorrent.read_resume_data_ex(vec, ec)
                        if (ec.value() == 0) {
                            AddTorrentParams(p).apply {
                                if (torrentBytes != null && torrentBytes.isNotEmpty()) {
                                    val ti = TorrentInfo(torrentBytes)
                                    if (ti.isValid) setTorrentInfo(ti)
                                }
                                setSavePath(meta.savePath)
                            }
                        } else null
                    }
                    torrentBytes != null && torrentBytes.isNotEmpty() -> {
                        val ti = TorrentInfo(torrentBytes)
                        if (ti.isValid) {
                            AddTorrentParams().apply {
                                setTorrentInfo(ti)
                                setSavePath(meta.savePath)
                            }
                        } else null
                    }
                    r.magnetUri.isNotEmpty() -> {
                        val ec = error_code()
                        val p = libtorrent.parse_magnet_uri(r.magnetUri, ec)
                        if (ec.value() == 0) AddTorrentParams(p).apply { setSavePath(meta.savePath) } else null
                    }
                    else -> null
                }

                if (params != null) {
                    var flags = params.getFlags()
                    if (meta.sequential) flags = flags.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    if (meta.paused) {
                        flags = flags.or_(TorrentFlags.PAUSED).and_(TorrentFlags.AUTO_MANAGED.inv())
                    } else if (meta.forceStarted) {
                        flags = flags.and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.AUTO_MANAGED.inv())
                    } else {
                        flags = flags.and_(TorrentFlags.PAUSED.inv()).or_(TorrentFlags.AUTO_MANAGED)
                    }
                    params.setFlags(flags)
                    if (meta.downloadLimitBps > 0) params.setDownloadLimit(meta.downloadLimitBps)
                    if (meta.uploadLimitBps > 0) params.setUploadLimit(meta.uploadLimitBps)

                    val ec = error_code()
                    sm.swig().add_torrent(params.swig(), ec)
                }
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = engineScope.launch {
            var tickCount = 0
            while (isActive) {
                val intervalMs = when {
                    batterySaverActive.get() -> 3_000L
                    foregroundUiActive.get() -> 1_000L
                    else -> 3_000L
                }
                delay(intervalMs)
                val sm = sessionManager ?: continue
                runCatching {
                    sm.postTorrentUpdates()
                    sm.postSessionStats()
                    sm.postDhtStats()
                    publishSnapshot()
                }
                tickCount++
                if (tickCount % 30 == 0) {
                    saveResumeDataNow()
                }
            }
        }
    }

    private fun handleAddTorrentAlert(alert: AddTorrentAlert) {
        val h = alert.handle()
        if (alert.error().value != 0) {
            val key = runCatching { handleKey(h) }.getOrNull().orEmpty()
            if (key.isNotEmpty()) errorMessages[key] = alert.error().message.orEmpty()
            return
        }
        val key = handleKey(h)
        val meta = metadataMap[key]
        if (meta != null) {
            if (meta.downloadLimitBps > 0) runCatching { h.setDownloadLimit(meta.downloadLimitBps) }
            if (meta.uploadLimitBps > 0) runCatching { h.setUploadLimit(meta.uploadLimitBps) }
        }
        runCatching {
            val p = alert.params()
            torrentExtras[key] = Pair(p.getCreatedBy().orEmpty(), p.getComment().orEmpty())
        }
        publishSnapshot()
    }

    private fun handleMetadataReceivedAlert(alert: MetadataReceivedAlert) {
        val h = alert.handle()
        if (!h.isValid) return
        val key = handleKey(h)
        runCatching {
            val ti = h.torrentFile()
            if (ti != null && ti.isValid) {
                metadataMap[key]?.name = ti.name().orEmpty().ifBlank { key.take(12) }
                val magnet = runCatching { h.makeMagnetUri() }.getOrNull().orEmpty()
                if (magnet.isNotEmpty()) metadataMap[key]?.magnetUri = magnet
                if (metadataMap[key]?.firstLastPriority == true) {
                    setFirstLastPiecePriority(key, true)
                }
            }
            h.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
        }
        persistMetadata()
        publishSnapshot()
    }

    private fun handleSaveResumeDataAlert(alert: SaveResumeDataAlert) {
        val h = alert.handle()
        if (!h.isValid) return
        val key = handleKey(h)
        runCatching {
            val vec = libtorrent.write_resume_data_buf_ex(alert.params().swig())
            val bytes = Vectors.byte_vector2bytes(vec)
            store.saveResumeData(key, bytes)

            // Also persist .torrent metadata when info dict is available for easy restore/export
            val ti = h.torrentFile()
            if (ti != null && ti.isValid && !store.torrentFile(key).exists()) {
                val tVec = libtorrent.write_torrent_file_buf_ex(alert.params().swig())
                val tBytes = Vectors.byte_vector2bytes(tVec)
                if (tBytes.isNotEmpty()) store.saveTorrentFile(key, tBytes)
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastMetadataSaveMs > 5_000L) {
            lastMetadataSaveMs = now
            persistMetadata()
        }
    }

    private fun handleTorrentFinishedAlert(alert: TorrentFinishedAlert) {
        val h = alert.handle()
        if (!h.isValid) return
        val key = handleKey(h)
        val meta = metadataMap[key]
        if (meta != null && meta.completedTimeMs == 0L) {
            meta.completedTimeMs = System.currentTimeMillis()
            if (completedNotified.add(key)) {
                notificationHelper.notifyTorrentCompleted(key, meta.name)
            }
        }
        runCatching { h.saveResumeData(TorrentHandle.SAVE_INFO_DICT) }
        persistMetadata()
        publishSnapshot()
    }

    private fun handleTorrentErrorAlert(alert: TorrentErrorAlert) {
        val h = alert.handle()
        if (!h.isValid) return
        val key = handleKey(h)
        val msg = alert.error().message.orEmpty()
        errorMessages[key] = if (alert.filename().isNullOrBlank()) msg else "$msg (${alert.filename()})"
        publishSnapshot()
    }

    private fun handleStorageMovedAlert(alert: StorageMovedAlert) {
        val h = alert.handle()
        if (!h.isValid) return
        val key = handleKey(h)
        metadataMap[key]?.savePath = alert.storagePath().orEmpty()
        runCatching { h.saveResumeData(TorrentHandle.SAVE_INFO_DICT) }
        persistMetadata()
        publishSnapshot()
    }

    private fun handleStateUpdateAlert(alert: StateUpdateAlert) {
        // Trigger snapshot refresh cleanly on the background ticker/handler
        publishSnapshot()
    }

    private fun handleTorrentChangedAlert(alert: Alert<*>) {
        publishSnapshot()
    }

    private fun publishSnapshot() {
        val sm = sessionManager ?: return
        val handles = allHandles(sm)
        val summaries = mutableListOf<TorrentSummary>()
        var activeCount = 0
        var dlCount = 0
        var seedCount = 0

        for (h in handles) {
            if (!h.isValid) continue
            val summary = buildSummary(h) ?: continue
            summaries.add(summary)
            when (summary.state) {
                TorrentState.DOWNLOADING, TorrentState.METADATA, TorrentState.CHECKING -> {
                    activeCount++
                    dlCount++
                }
                TorrentState.SEEDING -> {
                    activeCount++
                    seedCount++
                }
                else -> Unit
            }
        }

        _torrents.value = summaries
        _categories.value = summaries.map { it.category }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.US) }
            .sorted()

        _sessionStats.value = SessionStats(
            downloadSpeedBps = runCatching { sm.downloadRate() }.getOrDefault(0L),
            uploadSpeedBps = runCatching { sm.uploadRate() }.getOrDefault(0L),
            totalTorrents = summaries.size,
            activeTorrents = activeCount,
            downloadingTorrents = dlCount,
            seedingTorrents = seedCount,
            dhtNodes = runCatching { sm.dhtNodes() }.getOrDefault(0L),
            wifiOnlyPaused = wifiOnlyPaused.get(),
            batterySaverActive = batterySaverActive.get(),
            listeningPort = currentSettings.listenPort,
            engineReady = sm.isRunning,
            engineError = ""
        )

        // Only compute expensive per-torrent detail snapshots for actively observed screens.
        for (hash in detailFlows.keys) {
            val flow = detailFlows[hash] ?: continue
            if (flow.subscriptionCount.value > 0) {
                refreshDetail(hash)
            }
        }
    }

    private fun buildSummary(h: TorrentHandle): TorrentSummary? = runCatching {
        val statusFlags = TorrentHandle.QUERY_DISTRIBUTED_COPIES
            .or_(TorrentHandle.QUERY_NAME)
            .or_(TorrentHandle.QUERY_SAVE_PATH)
            .or_(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS)
        val status = h.status(statusFlags)
        val key = handleKey(h)
        val meta = metadataMap.getOrPut(key) {
            TorrentMeta(
                infoHash = key,
                name = status.name().orEmpty().ifBlank { key.take(12) },
                savePath = h.savePath().orEmpty()
            )
        }
        val name = status.name().orEmpty().ifBlank { meta.name.ifBlank { key.take(12) } }
        meta.name = name
        val savePath = h.savePath().orEmpty().ifBlank { meta.savePath }
        meta.savePath = savePath

        val flags = h.getFlags()
        val isPaused = flags.and_(TorrentFlags.PAUSED).to_int() != 0 || meta.paused
        val isSequential = flags.and_(TorrentFlags.SEQUENTIAL_DOWNLOAD).to_int() != 0
        meta.sequential = isSequential

        val ec = status.errorCode()
        val errMsg = when {
            ec != null && ec.value != 0 -> ec.message.orEmpty()
            else -> errorMessages[key].orEmpty()
        }

        val state = mapState(status, isPaused, errMsg.isNotEmpty())
        val total = status.total()
        val wanted = status.totalWanted()
        val wantedDone = status.totalWantedDone()
        val allTimeDl = status.allTimeDownload()
        val allTimeUl = status.allTimeUpload()
        val dlRate = status.downloadPayloadRate().toLong().coerceAtLeast(0L)
        val ulRate = status.uploadPayloadRate().toLong().coerceAtLeast(0L)
        val progress = status.progress().coerceIn(0f, 1f)
        val ratio = FormatUtils.computeRatio(allTimeUl, if (allTimeDl > 0L) allTimeDl else wantedDone)
        val eta = if (isPaused || state == TorrentState.SEEDING || state == TorrentState.COMPLETED) {
            -1L
        } else {
            FormatUtils.computeEtaSeconds(wanted, wantedDone, dlRate)
        }

        val ti = if (status.hasMetadata()) runCatching { h.torrentFile() }.getOrNull() else null
        val numPieces = ti?.numPieces() ?: 0
        val pieceLen = ti?.pieceLength()?.toLong() ?: 0L
        val infoHashV2 = if (status.getInfoHashes().hasV2()) {
            runCatching { status.getInfoHashes().swig().getV2().to_hex().lowercase(Locale.US) }.getOrDefault("")
        } else ""

        TorrentSummary(
            infoHash = key,
            infoHashV2 = infoHashV2,
            name = name,
            state = state,
            progress = progress,
            totalBytes = if (total > 0L) total else ti?.totalSize() ?: 0L,
            wantedBytes = wanted,
            downloadedBytes = wantedDone,
            uploadedBytes = allTimeUl,
            downloadSpeedBps = dlRate,
            uploadSpeedBps = ulRate,
            etaSeconds = eta,
            numSeeds = status.numSeeds(),
            totalSeeds = status.numComplete().coerceAtLeast(status.listSeeds()),
            numPeers = status.numPeers(),
            totalPeers = status.numIncomplete().coerceAtLeast(status.listPeers()),
            ratio = ratio,
            addedTimeMs = meta.addedTimeMs,
            completedTimeMs = meta.completedTimeMs,
            savePath = savePath,
            category = meta.category,
            tags = meta.tags,
            sequential = isSequential,
            forceStarted = meta.forceStarted,
            paused = isPaused,
            downloadLimitBps = h.getDownloadLimit().coerceAtLeast(0),
            uploadLimitBps = h.getUploadLimit().coerceAtLeast(0),
            errorMessage = errMsg,
            hasMetadata = status.hasMetadata(),
            numPieces = numPieces,
            numPiecesHave = status.numPieces(),
            pieceLengthBytes = pieceLen,
            availability = status.distributedCopies()
        )
    }.getOrNull()

    private fun refreshDetail(infoHash: String) {
        val key = infoHash.lowercase(Locale.US)
        val flow = detailFlows[key] ?: return
        val sm = sessionManager ?: return
        val h = findHandle(sm, key) ?: run {
            flow.value = null
            return
        }
        val summary = buildSummary(h) ?: return
        val detail = runCatching {
            val detailFlags = TorrentHandle.QUERY_PIECES
                .or_(TorrentHandle.QUERY_DISTRIBUTED_COPIES)
                .or_(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS)
            val status = h.status(detailFlags)
            val meta = metadataMap[key]
            val ti = if (status.hasMetadata()) runCatching { h.torrentFile() }.getOrNull() else null
            val files = buildFiles(h, ti)
            val trackers = buildTrackers(h)
            val peers = buildPeers(h)
            val pieceStates = buildPieceStates(h, status, ti?.numPieces() ?: 0)
            val extras = torrentExtras[key]
            val activeDurationMs = status.activeDuration()
            val avgDl = FormatUtils.computeAverageSpeedBps(status.allTimeDownload(), activeDurationMs)
            val avgUl = FormatUtils.computeAverageSpeedBps(status.allTimeUpload(), activeDurationMs)

            TorrentDetail(
                summary = summary,
                wastedBytes = status.totalFailedBytes() + status.totalRedundantBytes(),
                avgDownloadSpeedBps = avgDl,
                avgUploadSpeedBps = avgUl,
                createdBy = extras?.first.orEmpty(),
                comment = extras?.second.orEmpty(),
                isPrivate = ti?.isPrivate ?: false,
                files = files,
                trackers = trackers,
                peers = peers,
                pieceStates = pieceStates,
                firstLastPiecePriority = meta?.firstLastPriority ?: false,
                magnetUri = runCatching { h.makeMagnetUri() }.getOrNull().orEmpty()
                    .ifEmpty { meta?.magnetUri.orEmpty() }
            )
        }.getOrNull()
        if (detail != null) {
            flow.value = detail
        }
    }

    private fun buildFiles(h: TorrentHandle, ti: TorrentInfo?): List<TorrentFileEntry> {
        if (ti == null || !ti.isValid) return emptyList()
        val fs = ti.files()
        val count = ti.numFiles()
        val progressBytes = runCatching { h.fileProgress(TorrentHandle.PIECE_GRANULARITY) }.getOrNull()
        val priorities = runCatching { h.filePriorities() }.getOrNull()
        val list = ArrayList<TorrentFileEntry>(count)
        for (i in 0 until count) {
            val size = fs.fileSize(i)
            val done = progressBytes?.getOrNull(i) ?: 0L
            val prio = priorities?.getOrNull(i)?.swig()?.toInt() ?: Priority.DEFAULT.swig().toInt()
            val prog = if (size > 0L) (done.toFloat() / size.toFloat()).coerceIn(0f, 1f) else 1f
            list.add(
                TorrentFileEntry(
                    index = i,
                    path = fs.filePath(i).orEmpty(),
                    name = fs.fileName(i).orEmpty(),
                    sizeBytes = size,
                    downloadedBytes = done,
                    progress = prog,
                    priority = FilePriority.fromCode(prio)
                )
            )
        }
        return list
    }

    private fun buildTrackers(h: TorrentHandle): List<TorrentTrackerInfo> {
        val entries = runCatching { h.trackers() }.getOrDefault(emptyList())
        return entries.map { entry ->
            val endpoints = runCatching { entry.endpoints() }.getOrDefault(emptyList())
            val firstEp = endpoints.firstOrNull()?.swig()
            val info = firstEp?.get_infohash_v1()
            val enabled = firstEp?.enabled ?: true
            val updating = info?.updating ?: false
            val fails = info?.fails?.toInt() ?: 0
            val msg = info?.message.orEmpty()
            val errVal = info?.last_error?.value() ?: 0
            val seeds = (info?.scrape_complete ?: -1).coerceAtLeast(0)
            val peers = (info?.scrape_incomplete ?: -1).coerceAtLeast(0)
            val downloaded = (info?.scrape_downloaded ?: -1).coerceAtLeast(0)
            val status = when {
                !enabled -> TrackerStatus.DISABLED
                updating -> TrackerStatus.UPDATING
                errVal != 0 || fails > 0 -> TrackerStatus.ERROR
                entry.isVerified -> TrackerStatus.WORKING
                else -> TrackerStatus.NOT_CONTACTED
            }
            TorrentTrackerInfo(
                url = entry.url().orEmpty(),
                tier = entry.tier(),
                status = status,
                seeds = seeds,
                peers = peers,
                downloaded = downloaded,
                message = msg.ifBlank { if (errVal != 0) info?.last_error?.message().orEmpty() else "" },
                updating = updating
            )
        }
    }

    private fun buildPeers(h: TorrentHandle): List<TorrentPeerInfo> {
        val peerList = runCatching { h.peerInfo() }.getOrDefault(emptyList())
        val utpMask = peer_info.utp_socket.to_int()
        val encMask = peer_info.rc4_encrypted.to_int()
        val seedMask = peer_info.seed.to_int()
        val localMask = peer_info.local_connection.to_int()

        return peerList.map { p ->
            val f = p.flags()
            val isUtp = (f and utpMask) != 0
            val isEnc = (f and encMask) != 0
            val isSeed = (f and seedMask) != 0
            val isLocal = (f and localMask) != 0
            val flagLabels = if (isLocal) "OUT" else "IN"
            val connType = when (p.connectionType()) {
                PeerInfo.ConnectionType.WEB_SEED -> "WebSeed"
                PeerInfo.ConnectionType.HTTP_SEED -> "HTTPSeed"
                PeerInfo.ConnectionType.STANDARD_BITTORRENT -> if (isUtp) "uTP" else "TCP"
                else -> "Peer"
            }
            TorrentPeerInfo(
                address = FormatUtils.cleanPeerAddress(p.ip().orEmpty()),
                client = p.client().orEmpty().ifBlank { "Unknown" },
                downloadSpeedBps = p.downSpeed().toLong().coerceAtLeast(0L),
                uploadSpeedBps = p.upSpeed().toLong().coerceAtLeast(0L),
                progress = p.progress().coerceIn(0f, 1f),
                flags = flagLabels,
                isUtp = isUtp,
                isEncrypted = isEnc,
                isSeed = isSeed,
                connectionType = connType
            )
        }
    }

    private fun buildPieceStates(h: TorrentHandle, status: TorrentStatus, numPieces: Int): ByteArray {
        if (numPieces <= 0) return ByteArray(0)
        val result = ByteArray(numPieces) { PieceState.MISSING.code.toByte() }
        val haveCode = PieceState.HAVE.code.toByte()
        val dlCode = PieceState.DOWNLOADING.code.toByte()

        val pieces = status.pieces()
        val maxIdx = minOf(numPieces, pieces.size())
        for (i in 0 until maxIdx) {
            if (pieces.getBit(i)) result[i] = haveCode
        }
        val queue = runCatching { h.getDownloadQueue() }.getOrDefault(emptyList())
        for (partial in queue) {
            val idx = partial.pieceIndex()
            if (idx in 0 until numPieces && result[idx] != haveCode) {
                result[idx] = dlCode
            }
        }
        return result
    }

    private fun mapState(status: TorrentStatus, isPaused: Boolean, hasError: Boolean): TorrentState = when {
        hasError -> TorrentState.ERROR
        isPaused -> if (status.isFinished) TorrentState.COMPLETED else TorrentState.PAUSED
        status.state() == TorrentStatus.State.CHECKING_FILES ||
            status.state() == TorrentStatus.State.CHECKING_RESUME_DATA -> TorrentState.CHECKING
        status.state() == TorrentStatus.State.DOWNLOADING_METADATA -> TorrentState.METADATA
        status.isSeeding -> TorrentState.SEEDING
        status.isFinished -> TorrentState.COMPLETED
        status.state() == TorrentStatus.State.DOWNLOADING -> {
            if (status.downloadPayloadRate() > 0) TorrentState.DOWNLOADING else TorrentState.STALLED
        }
        else -> TorrentState.QUEUED
    }

    private fun persistMetadata() {
        val records = metadataMap.values.map {
            PersistedTorrentRecord(
                infoHash = it.infoHash,
                name = it.name,
                savePath = it.savePath,
                magnetUri = it.magnetUri,
                category = it.category,
                tags = it.tags,
                sequential = it.sequential,
                firstLastPriority = it.firstLastPriority,
                forceStarted = it.forceStarted,
                paused = it.paused,
                addedTimeMs = it.addedTimeMs,
                completedTimeMs = it.completedTimeMs,
                downloadLimitBps = it.downloadLimitBps,
                uploadLimitBps = it.uploadLimitBps
            )
        }
        store.saveAll(records)
    }

    private fun withHandle(infoHash: String, action: (TorrentHandle) -> Unit) {
        val sm = sessionManager ?: return
        val handle = findHandle(sm, infoHash) ?: return
        if (handle.isValid) {
            runCatching { action(handle) }
        }
    }

    private fun allHandles(sm: SessionManager): List<TorrentHandle> {
        val vec = runCatching { sm.swig().get_torrents() }.getOrNull() ?: return emptyList()
        val count = vec.size
        val list = ArrayList<TorrentHandle>(count)
        for (i in 0 until count) {
            list.add(TorrentHandle(vec[i]))
        }
        return list
    }

    private fun findHandle(sm: SessionManager, infoHash: String): TorrentHandle? {
        val key = infoHash.lowercase(Locale.US)
        if (key.length == 40) {
            val h = runCatching { sm.find(Sha1Hash.parseHex(key)) }.getOrNull()
            if (h != null && h.isValid) return h
        }
        return allHandles(sm).firstOrNull { handleKey(it) == key }
    }

    private fun handleKey(h: TorrentHandle): String =
        runCatching { h.infoHash().toHex().lowercase(Locale.US) }.getOrDefault("")

    private fun toLibtorrentPriority(priority: FilePriority): Priority = when (priority) {
        FilePriority.SKIP -> Priority.IGNORE
        FilePriority.LOW -> Priority.LOW
        FilePriority.NORMAL -> Priority.DEFAULT
        FilePriority.HIGH -> Priority.TOP_PRIORITY
    }
}
