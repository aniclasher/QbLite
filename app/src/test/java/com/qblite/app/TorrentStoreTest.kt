package com.qblite.app

import com.qblite.app.storage.PersistedTorrentRecord
import com.qblite.app.storage.TorrentStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TorrentStoreTest {

    @Test
    fun encodeDecodeRoundTrip_preservesAllFields() {
        val records = listOf(
            PersistedTorrentRecord(
                infoHash = "abcdef1234567890abcdef1234567890abcdef12",
                name = "Ubuntu 24.04",
                savePath = "/storage/downloads/QbLite",
                magnetUri = "magnet:?xt=urn:btih:abcdef1234567890abcdef1234567890abcdef12",
                category = "Linux",
                tags = listOf("iso", "lts"),
                sequential = true,
                firstLastPriority = true,
                forceStarted = false,
                paused = true,
                addedTimeMs = 1700000000000L,
                completedTimeMs = 1700000100000L,
                downloadLimitBps = 102400,
                uploadLimitBps = 51200
            )
        )
        val json = TorrentStore.encodeRecords(records)
        val decoded = TorrentStore.decodeRecords(json)
        assertEquals(records, decoded)
    }

    @Test
    fun saveLoadAndDeleteArtifacts_workOnDisk() {
        val dir = Files.createTempDirectory("qblite_store_test").toFile()
        try {
            val store = TorrentStore(dir)
            val hash = "0123456789abcdef0123456789abcdef01234567"
            val rec = PersistedTorrentRecord(
                infoHash = hash,
                name = "Test Torrent",
                savePath = dir.absolutePath,
                tags = listOf("alpha", "beta")
            )
            store.saveAll(listOf(rec))
            store.saveResumeData(hash, byteArrayOf(1, 2, 3, 4))
            store.saveTorrentFile(hash, byteArrayOf(5, 6, 7))

            assertEquals(listOf(rec), store.loadAll())
            assertTrue(store.loadResumeData(hash).contentEquals(byteArrayOf(1, 2, 3, 4)))
            assertTrue(store.loadTorrentFile(hash).contentEquals(byteArrayOf(5, 6, 7)))

            store.deleteArtifacts(hash)
            assertEquals(null, store.loadResumeData(hash))
            assertEquals(null, store.loadTorrentFile(hash))
        } finally {
            dir.deleteRecursively()
        }
    }
}
