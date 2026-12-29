package com.qblite.app.storage

import com.qblite.app.model.FormatUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedTorrentRecord(
    val infoHash: String,
    val name: String,
    val savePath: String,
    val magnetUri: String = "",
    val category: String = "",
    val tags: List<String> = emptyList(),
    val sequential: Boolean = false,
    val firstLastPriority: Boolean = false,
    val forceStarted: Boolean = false,
    val paused: Boolean = false,
    val addedTimeMs: Long = System.currentTimeMillis(),
    val completedTimeMs: Long = 0L,
    val downloadLimitBps: Int = 0,
    val uploadLimitBps: Int = 0
)

class TorrentStore(private val baseDir: File) {
    private val indexFile = File(baseDir, "torrents.json")
    private val resumeDir = File(baseDir, "resume")
    private val torrentsDir = File(baseDir, "torrents")
    private val lock = Any()

    init {
        if (!baseDir.exists()) baseDir.mkdirs()
        if (!resumeDir.exists()) resumeDir.mkdirs()
        if (!torrentsDir.exists()) torrentsDir.mkdirs()
    }

    fun loadAll(): List<PersistedTorrentRecord> = synchronized(lock) {
        if (!indexFile.exists()) return emptyList()
        return try {
            decodeRecords(indexFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAll(records: Collection<PersistedTorrentRecord>) = synchronized(lock) {
        val json = encodeRecords(records)
        atomicWriteBytes(indexFile, json.toByteArray(Charsets.UTF_8))
    }

    fun resumeFile(infoHash: String): File = File(resumeDir, "${sanitizeKey(infoHash)}.resume")

    fun torrentFile(infoHash: String): File = File(torrentsDir, "${sanitizeKey(infoHash)}.torrent")

    fun saveResumeData(infoHash: String, bytes: ByteArray) = synchronized(lock) {
        if (bytes.isEmpty()) return@synchronized
        atomicWriteBytes(resumeFile(infoHash), bytes)
    }

    fun loadResumeData(infoHash: String): ByteArray? = synchronized(lock) {
        val file = resumeFile(infoHash)
        if (!file.exists()) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun saveTorrentFile(infoHash: String, bytes: ByteArray) = synchronized(lock) {
        if (bytes.isEmpty()) return@synchronized
        atomicWriteBytes(torrentFile(infoHash), bytes)
    }

    fun loadTorrentFile(infoHash: String): ByteArray? = synchronized(lock) {
        val file = torrentFile(infoHash)
        if (!file.exists()) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun deleteArtifacts(infoHash: String) = synchronized(lock) {
        resumeFile(infoHash).delete()
        torrentFile(infoHash).delete()
    }

    private fun sanitizeKey(infoHash: String): String =
        infoHash.lowercase().replace(Regex("[^a-f0-9]"), "").ifEmpty { "unknown" }

    private fun atomicWriteBytes(target: File, data: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            target.writeBytes(data)
            tmp.delete()
        }
    }

    companion object {
        fun encodeRecords(records: Collection<PersistedTorrentRecord>): String {
            val arr = JSONArray()
            for (r in records) {
                val tagsArr = JSONArray()
                r.tags.forEach { tagsArr.put(it) }
                arr.put(
                    JSONObject()
                        .put("infoHash", r.infoHash)
                        .put("name", r.name)
                        .put("savePath", r.savePath)
                        .put("magnetUri", r.magnetUri)
                        .put("category", r.category)
                        .put("tags", tagsArr)
                        .put("sequential", r.sequential)
                        .put("firstLastPriority", r.firstLastPriority)
                        .put("forceStarted", r.forceStarted)
                        .put("paused", r.paused)
                        .put("addedTimeMs", r.addedTimeMs)
                        .put("completedTimeMs", r.completedTimeMs)
                        .put("downloadLimitBps", r.downloadLimitBps)
                        .put("uploadLimitBps", r.uploadLimitBps)
                )
            }
            return arr.toString()
        }

        fun decodeRecords(json: String): List<PersistedTorrentRecord> {
            val trimmed = json.trim()
            if (trimmed.isEmpty()) return emptyList()
            val arr = JSONArray(trimmed)
            val result = mutableListOf<PersistedTorrentRecord>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val hash = o.optString("infoHash").trim().lowercase()
                if (hash.isEmpty()) continue
                val tagsJson = o.optJSONArray("tags")
                val tags = if (tagsJson != null) {
                    (0 until tagsJson.length()).mapNotNull { idx ->
                        tagsJson.optString(idx).trim().takeIf { it.isNotEmpty() }
                    }
                } else {
                    FormatUtils.parseTags(o.optString("tags"))
                }
                result.add(
                    PersistedTorrentRecord(
                        infoHash = hash,
                        name = o.optString("name", hash),
                        savePath = o.optString("savePath"),
                        magnetUri = o.optString("magnetUri"),
                        category = o.optString("category"),
                        tags = tags,
                        sequential = o.optBoolean("sequential", false),
                        firstLastPriority = o.optBoolean("firstLastPriority", false),
                        forceStarted = o.optBoolean("forceStarted", false),
                        paused = o.optBoolean("paused", false),
                        addedTimeMs = o.optLong("addedTimeMs", 0L),
                        completedTimeMs = o.optLong("completedTimeMs", 0L),
                        downloadLimitBps = o.optInt("downloadLimitBps", 0),
                        uploadLimitBps = o.optInt("uploadLimitBps", 0)
                    )
                )
            }
            return result
        }
    }
}
