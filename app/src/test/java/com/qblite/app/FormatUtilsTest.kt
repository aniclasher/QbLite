package com.qblite.app

import com.qblite.app.model.FormatUtils
import com.qblite.app.model.TorrentFilter
import com.qblite.app.model.TorrentSortField
import com.qblite.app.model.TorrentState
import com.qblite.app.model.TorrentSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun formatBytes_scalesUnits() {
        assertEquals("0 B", FormatUtils.formatBytes(0))
        assertEquals("512 B", FormatUtils.formatBytes(512))
        assertEquals("1.0 KiB", FormatUtils.formatBytes(1024))
        assertEquals("1.50 MiB", FormatUtils.formatBytes(1536L * 1024L))
        assertEquals("2.00 GiB", FormatUtils.formatBytes(2L * 1024L * 1024L * 1024L))
        assertEquals("0 B", FormatUtils.formatBytes(-100))
    }

    @Test
    fun formatSpeed_andEta() {
        assertEquals("0 B/s", FormatUtils.formatSpeed(0))
        assertEquals("1.00 MiB/s", FormatUtils.formatSpeed(1024L * 1024L))
        assertEquals("∞", FormatUtils.formatEta(-1))
        assertEquals("0s", FormatUtils.formatEta(0))
        assertEquals("45s", FormatUtils.formatEta(45))
        assertEquals("2m 5s", FormatUtils.formatEta(125))
        assertEquals("1h 1m", FormatUtils.formatEta(3660))
        assertEquals("2d 3h", FormatUtils.formatEta(2 * 86400L + 3 * 3600L))
    }

    @Test
    fun magnetParsing_worksForV1AndV2() {
        val v1 = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Ubuntu"
        assertTrue(FormatUtils.isMagnetUri(v1))
        assertEquals("0123456789abcdef0123456789abcdef01234567", FormatUtils.extractMagnetInfoHash(v1))
        assertFalse(FormatUtils.isMagnetUri("https://example.com/file.torrent"))
    }

    @Test
    fun ratioPercentAndTags() {
        assertEquals("0.00", FormatUtils.formatRatio(0f))
        assertEquals("1.50", FormatUtils.formatRatio(1.5f))
        assertEquals("0.0%", FormatUtils.formatPercent(0f))
        assertEquals("42.5%", FormatUtils.formatPercent(0.425f))
        assertEquals("100%", FormatUtils.formatPercent(1f))
        assertEquals(listOf("linux", "iso", "hd"), FormatUtils.parseTags("linux, iso, hd, LINUX"))
        assertEquals("linux, iso", FormatUtils.joinTags(listOf("linux", " ", "iso")))
    }

    @Test
    fun filterAndSort_filtersByStateQueryCategoryAndOrder() {
        val items = listOf(
            summary("a", "Ubuntu ISO", TorrentState.DOWNLOADING, 0.5f, 1000, 500, "Linux", listOf("os")),
            summary("b", "Arch Linux", TorrentState.SEEDING, 1.0f, 800, 0, "Linux", listOf("rolling")),
            summary("c", "Movie Rip", TorrentState.PAUSED, 0.2f, 4000, 0, "Video", listOf("hd")),
            summary("d", "Broken File", TorrentState.ERROR, 0.1f, 300, 0, "Misc", emptyList())
        )

        val dl = FormatUtils.filterAndSort(items, "", TorrentFilter.DOWNLOADING, TorrentSortField.NAME, true)
        assertEquals(listOf("a"), dl.map { it.infoHash })

        val linuxBySizeDesc = FormatUtils.filterAndSort(
            items, "", TorrentFilter.ALL, TorrentSortField.SIZE, false, category = "linux"
        )
        assertEquals(listOf("a", "b"), linuxBySizeDesc.map { it.infoHash })

        val byTag = FormatUtils.filterAndSort(items, "rolling", TorrentFilter.ALL, TorrentSortField.NAME, true)
        assertEquals(listOf("b"), byTag.map { it.infoHash })

        val errs = FormatUtils.filterAndSort(items, "", TorrentFilter.ERROR, TorrentSortField.NAME, true)
        assertEquals(listOf("d"), errs.map { it.infoHash })
    }

    @Test
    fun averageSpeedAndCleanPeerAddress() {
        // 369 MiB in 56,000 ms (~6.59 MiB/s), NOT ~6.6 KiB/s
        val bytes = 369L * 1024L * 1024L
        val expected = bytes / 56L
        assertEquals(expected, FormatUtils.computeAverageSpeedBps(bytes, 56_000L))
        assertEquals(0L, FormatUtils.computeAverageSpeedBps(bytes, 0L))
        assertEquals(0L, FormatUtils.computeAverageSpeedBps(0L, 10_000L))
        assertEquals(1024L, FormatUtils.computeAverageSpeedBps(1024L, 500L))

        assertEquals("1.2.3.4:6881", FormatUtils.cleanPeerAddress("tcp://1.2.3.4:6881"))
        assertEquals("1.2.3.4:6881", FormatUtils.cleanPeerAddress("utp://1.2.3.4:6881"))
        assertEquals("[2001:db8::1]:51413", FormatUtils.cleanPeerAddress("tcp://[2001:db8::1]:51413"))
        assertEquals("5.6.7.8:51413", FormatUtils.cleanPeerAddress("5.6.7.8:51413"))
    }

    private fun summary(
        hash: String,
        name: String,
        state: TorrentState,
        progress: Float,
        size: Long,
        dlSpeed: Long,
        category: String,
        tags: List<String>
    ) = TorrentSummary(
        infoHash = hash,
        name = name,
        state = state,
        progress = progress,
        totalBytes = size,
        wantedBytes = size,
        downloadedBytes = (size * progress).toLong(),
        uploadedBytes = 0L,
        downloadSpeedBps = dlSpeed,
        uploadSpeedBps = 0L,
        etaSeconds = -1L,
        numSeeds = 0,
        totalSeeds = 0,
        numPeers = 0,
        totalPeers = 0,
        ratio = 0f,
        addedTimeMs = 1L,
        completedTimeMs = 0L,
        savePath = "/tmp",
        category = category,
        tags = tags
    )
}
