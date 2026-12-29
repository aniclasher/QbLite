package com.qblite.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object FormatUtils {
    private const val KB = 1024L
    private const val MB = KB * 1024L
    private const val GB = MB * 1024L
    private const val TB = GB * 1024L

    fun formatBytes(bytes: Long): String {
        val safe = if (bytes < 0L) 0L else bytes
        return when {
            safe < KB -> "$safe B"
            safe < MB -> String.format(Locale.US, "%.1f KiB", safe.toDouble() / KB)
            safe < GB -> String.format(Locale.US, "%.2f MiB", safe.toDouble() / MB)
            safe < TB -> String.format(Locale.US, "%.2f GiB", safe.toDouble() / GB)
            else -> String.format(Locale.US, "%.2f TiB", safe.toDouble() / TB)
        }
    }

    fun formatSpeed(bps: Long): String {
        if (bps <= 0L) return "0 B/s"
        return "${formatBytes(bps)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L || seconds >= 8_640_000L) return "∞"
        if (seconds == 0L) return "0s"
        val days = seconds / 86_400L
        val hours = (seconds % 86_400L) / 3_600L
        val minutes = (seconds % 3_600L) / 60L
        val secs = seconds % 60L
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatRatio(ratio: Float): String {
        val safe = if (ratio.isNaN() || ratio.isInfinite() || ratio < 0f) 0f else ratio
        return String.format(Locale.US, "%.2f", safe)
    }

    fun formatPercent(progress: Float): String {
        val clamped = progress.coerceIn(0f, 1f) * 100f
        return if (clamped >= 99.95f) "100%" else String.format(Locale.US, "%.1f%%", clamped)
    }

    fun formatTimestamp(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return fmt.format(Date(epochMs))
    }

    fun isMagnetUri(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith("magnet:?", ignoreCase = true) &&
            trimmed.contains("xt=urn:bt", ignoreCase = true)
    }

    fun extractMagnetInfoHash(uri: String): String? {
        if (!uri.trim().startsWith("magnet:?", ignoreCase = true)) return null
        val regex = Regex("xt=urn:bt(?:ih|mh:1220):([a-zA-Z0-9]+)", RegexOption.IGNORE_CASE)
        return regex.find(uri)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
    }

    fun parseTags(raw: String): List<String> =
        raw.split(Constants.TAG_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }

    fun joinTags(tags: List<String>): String =
        tags.map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("${Constants.TAG_SEPARATOR} ")

    fun computeRatio(uploadedBytes: Long, downloadedBytes: Long): Float {
        if (uploadedBytes <= 0L) return 0f
        if (downloadedBytes <= 0L) return 0f
        return uploadedBytes.toFloat() / downloadedBytes.toFloat()
    }

    fun computeEtaSeconds(wantedBytes: Long, downloadedBytes: Long, downloadSpeedBps: Long): Long {
        val remaining = (wantedBytes - downloadedBytes).coerceAtLeast(0L)
        if (remaining == 0L) return 0L
        if (downloadSpeedBps <= 0L) return -1L
        return remaining / downloadSpeedBps
    }

    fun computeAverageSpeedBps(totalBytes: Long, durationMs: Long): Long {
        if (totalBytes <= 0L || durationMs <= 0L) return 0L
        val durationSec = (durationMs / 1000L).coerceAtLeast(1L)
        return totalBytes / durationSec
    }

    fun cleanPeerAddress(rawAddress: String): String {
        val trimmed = rawAddress.trim()
        return trimmed.replace(Regex("^(?:tcp|utp|udp)://", RegexOption.IGNORE_CASE), "")
    }

    fun filterAndSort(
        items: List<TorrentSummary>,
        query: String,
        filter: TorrentFilter,
        sortField: TorrentSortField,
        ascending: Boolean,
        category: String? = null
    ): List<TorrentSummary> {
        val q = query.trim().lowercase(Locale.US)
        val cat = category?.trim()?.lowercase(Locale.US).orEmpty()

        val filtered = items.filter { item ->
            val matchesFilter = when (filter) {
                TorrentFilter.ALL -> true
                TorrentFilter.DOWNLOADING -> item.state == TorrentState.DOWNLOADING ||
                    item.state == TorrentState.METADATA ||
                    item.state == TorrentState.QUEUED ||
                    item.state == TorrentState.STALLED
                TorrentFilter.SEEDING -> item.state == TorrentState.SEEDING
                TorrentFilter.PAUSED -> item.state == TorrentState.PAUSED
                TorrentFilter.COMPLETED -> item.state == TorrentState.COMPLETED ||
                    item.state == TorrentState.SEEDING ||
                    item.progress >= 1f
                TorrentFilter.CHECKING -> item.state == TorrentState.CHECKING
                TorrentFilter.ERROR -> item.state == TorrentState.ERROR
            }
            if (!matchesFilter) return@filter false

            if (cat.isNotEmpty() && item.category.lowercase(Locale.US) != cat) {
                return@filter false
            }

            if (q.isEmpty()) return@filter true
            item.name.lowercase(Locale.US).contains(q) ||
                item.category.lowercase(Locale.US).contains(q) ||
                item.infoHash.lowercase(Locale.US).contains(q) ||
                item.tags.any { it.lowercase(Locale.US).contains(q) }
        }

        val comparator = when (sortField) {
            TorrentSortField.NAME -> compareBy<TorrentSummary> { it.name.lowercase(Locale.US) }
            TorrentSortField.SIZE -> compareBy<TorrentSummary> { it.totalBytes }
            TorrentSortField.PROGRESS -> compareBy<TorrentSummary> { it.progress }
            TorrentSortField.DOWNLOAD_SPEED -> compareBy<TorrentSummary> { it.downloadSpeedBps }
            TorrentSortField.UPLOAD_SPEED -> compareBy<TorrentSummary> { it.uploadSpeedBps }
            TorrentSortField.ADDED -> compareBy<TorrentSummary> { it.addedTimeMs }
        }

        return if (ascending) {
            filtered.sortedWith(comparator)
        } else {
            filtered.sortedWith(comparator.reversed())
        }
    }

    fun computePieceStats(pieceStates: ByteArray): PieceStats {
        var have = 0
        var downloading = 0
        var missing = 0
        val haveCode = PieceState.HAVE.code.toByte()
        val dlCode = PieceState.DOWNLOADING.code.toByte()
        for (state in pieceStates) {
            when (state) {
                haveCode -> have++
                dlCode -> downloading++
                else -> missing++
            }
        }
        return PieceStats(
            total = pieceStates.size,
            have = have,
            downloading = downloading,
            missing = missing
        )
    }

    /**
     * Buckets a piece-state array into at most [bucketCount] display segments.
     * Priority per bucket: DOWNLOADING > HAVE (all have) > HAVE (majority/any) ->
     * specifically: if any piece is downloading, mark DOWNLOADING; else if all are HAVE,
     * mark HAVE; else if any is HAVE and none missing isn't possible, return MISSING
     * only when none are HAVE, or HAVE when >= 50% are HAVE.
     */
    fun bucketPieceStates(pieceStates: ByteArray, bucketCount: Int): ByteArray {
        if (pieceStates.isEmpty() || bucketCount <= 0) return ByteArray(0)
        if (pieceStates.size <= bucketCount) return pieceStates.copyOf()

        val result = ByteArray(bucketCount)
        val haveCode = PieceState.HAVE.code.toByte()
        val dlCode = PieceState.DOWNLOADING.code.toByte()
        val missingCode = PieceState.MISSING.code.toByte()
        val n = pieceStates.size

        for (b in 0 until bucketCount) {
            val start = (b.toLong() * n / bucketCount).toInt()
            val end = (((b + 1).toLong() * n / bucketCount).toInt()).coerceAtLeast(start + 1).coerceAtMost(n)
            var haveCount = 0
            var anyDownloading = false
            for (i in start until end) {
                val s = pieceStates[i]
                if (s == dlCode) {
                    anyDownloading = true
                    break
                } else if (s == haveCode) {
                    haveCount++
                }
            }
            val span = end - start
            result[b] = when {
                anyDownloading -> dlCode
                haveCount == span -> haveCode
                haveCount > 0 && abs(haveCount * 2) >= span -> haveCode
                else -> missingCode
            }
        }
        return result
    }
}
