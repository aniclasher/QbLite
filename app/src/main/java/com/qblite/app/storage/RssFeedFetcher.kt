package com.qblite.app.storage

import com.qblite.app.model.RssFeed
import com.qblite.app.model.RssItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class RssFeedFetcher(private val storageDir: File) {
    private val feedsFile = File(storageDir, "rss_feeds.json")
    private val itemsFile = File(storageDir, "rss_items.json")
    private val lock = Any()

    private val _feeds = MutableStateFlow<List<RssFeed>>(emptyList())
    val feeds: StateFlow<List<RssFeed>> = _feeds.asStateFlow()

    private val _items = MutableStateFlow<List<RssItem>>(emptyList())
    val items: StateFlow<List<RssItem>> = _items.asStateFlow()

    init {
        if (!storageDir.exists()) storageDir.mkdirs()
        loadFromDisk()
    }

    fun addFeed(name: String, url: String): RssFeed {
        val cleanUrl = url.trim()
        val cleanName = name.trim().ifBlank {
            runCatching { URL(cleanUrl).host }.getOrNull().orEmpty().ifBlank { cleanUrl }
        }
        val feed = RssFeed(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            url = cleanUrl
        )
        synchronized(lock) {
            val updated = _feeds.value + feed
            _feeds.value = updated
            saveFeedsLocked(updated)
        }
        return feed
    }

    fun removeFeed(feedId: String) {
        synchronized(lock) {
            val nextFeeds = _feeds.value.filterNot { it.id == feedId }
            val nextItems = _items.value.filterNot { it.feedId == feedId }
            _feeds.value = nextFeeds
            _items.value = nextItems
            saveFeedsLocked(nextFeeds)
            saveItemsLocked(nextItems)
        }
    }

    suspend fun refreshAll(): Result<Int> = withContext(Dispatchers.IO) {
        val currentFeeds = _feeds.value
        if (currentFeeds.isEmpty()) return@withContext Result.success(0)
        var totalAdded = 0
        var lastErr: Throwable? = null
        for (feed in currentFeeds) {
            refreshFeed(feed.id)
                .onSuccess { totalAdded += it }
                .onFailure { lastErr = it }
        }
        if (totalAdded == 0 && lastErr != null && currentFeeds.size == 1) {
            Result.failure(lastErr!!)
        } else {
            Result.success(totalAdded)
        }
    }

    suspend fun refreshFeed(feedId: String): Result<Int> = withContext(Dispatchers.IO) {
        val feed = _feeds.value.firstOrNull { it.id == feedId }
            ?: return@withContext Result.failure(IllegalArgumentException("Feed not found"))
        runCatching {
            val xml = fetchUrl(feed.url)
            val parsed = parseFeedXml(xml, feed.id, feed.name)
            val now = System.currentTimeMillis()
            var newCount = 0
            synchronized(lock) {
                val existingById = _items.value.associateBy { it.id }.toMutableMap()
                for (item in parsed) {
                    val prev = existingById[item.id]
                    if (prev == null) {
                        existingById[item.id] = item
                        newCount++
                    } else {
                        existingById[item.id] = item.copy(isRead = prev.isRead)
                    }
                }
                val merged = existingById.values
                    .sortedByDescending { it.pubDateMs }
                    .take(MAX_STORED_ITEMS)
                _items.value = merged
                saveItemsLocked(merged)

                val updatedFeeds = _feeds.value.map {
                    if (it.id == feed.id) it.copy(lastUpdatedMs = now, lastError = "") else it
                }
                _feeds.value = updatedFeeds
                saveFeedsLocked(updatedFeeds)
            }
            newCount
        }.onFailure { err ->
            synchronized(lock) {
                val updatedFeeds = _feeds.value.map {
                    if (it.id == feed.id) it.copy(lastError = err.message ?: "Fetch failed") else it
                }
                _feeds.value = updatedFeeds
                saveFeedsLocked(updatedFeeds)
            }
        }
    }

    fun markRead(itemId: String, read: Boolean = true) {
        synchronized(lock) {
            val next = _items.value.map { if (it.id == itemId) it.copy(isRead = read) else it }
            _items.value = next
            saveItemsLocked(next)
        }
    }

    fun markAllRead() {
        synchronized(lock) {
            val next = _items.value.map { if (!it.isRead) it.copy(isRead = true) else it }
            _items.value = next
            saveItemsLocked(next)
        }
    }

    fun filterItems(query: String, feedId: String? = null): List<RssItem> {
        val q = query.trim().lowercase(Locale.US)
        return _items.value.filter { item ->
            val feedOk = feedId.isNullOrBlank() || item.feedId == feedId
            if (!feedOk) return@filter false
            if (q.isEmpty()) return@filter true
            item.title.lowercase(Locale.US).contains(q) ||
                item.feedName.lowercase(Locale.US).contains(q) ||
                item.description.lowercase(Locale.US).contains(q)
        }
    }

    /**
     * Pure-JVM RSS 2.0 / Atom XML parser using javax.xml.parsers with XXE hardening.
     */
    fun parseFeedXml(xml: String, feedId: String, feedName: String): List<RssItem> {
        val trimmed = xml.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return emptyList()

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(trimmed)))
        val root = doc.documentElement ?: return emptyList()
        val results = mutableListOf<RssItem>()

        val rssNodes = root.getElementsByTagName("item")
        if (rssNodes.length > 0) {
            for (i in 0 until rssNodes.length) {
                val el = rssNodes.item(i) as? Element ?: continue
                parseRssItem(el, feedId, feedName)?.let { results.add(it) }
            }
            return results
        }

        val atomNodes = root.getElementsByTagName("entry")
        for (i in 0 until atomNodes.length) {
            val el = atomNodes.item(i) as? Element ?: continue
            parseAtomEntry(el, feedId, feedName)?.let { results.add(it) }
        }
        return results
    }

    private fun parseRssItem(el: Element, feedId: String, feedName: String): RssItem? {
        val title = childText(el, "title").orEmpty().trim()
        val enclosureEl = firstChildElement(el, "enclosure")
        val enclosureUrl = enclosureEl?.getAttribute("url").orEmpty().trim()
        val enclosureLen = enclosureEl?.getAttribute("length")?.toLongOrNull() ?: 0L
        val torrentMagnet = childText(el, "magnetURI").orEmpty().trim()
        val torrentSize = childText(el, "contentLength")?.toLongOrNull() ?: 0L
        val rawLink = childText(el, "link").orEmpty().trim()
        val guid = childText(el, "guid").orEmpty().trim()
        val desc = stripHtml(childText(el, "description").orEmpty())
        val pubDateRaw = childText(el, "pubDate").orEmpty().trim()

        val link = when {
            torrentMagnet.startsWith("magnet:", ignoreCase = true) -> torrentMagnet
            enclosureUrl.isNotEmpty() -> enclosureUrl
            rawLink.isNotEmpty() -> rawLink
            else -> guid
        }
        if (title.isEmpty() && link.isEmpty()) return null

        val stableId = "$feedId::${guid.ifEmpty { link.ifEmpty { title } }}"
        return RssItem(
            id = stableId,
            feedId = feedId,
            feedName = feedName,
            title = title.ifEmpty { link },
            link = link,
            description = desc,
            pubDateMs = parseDateMs(pubDateRaw),
            sizeBytes = if (enclosureLen > 0L) enclosureLen else torrentSize
        )
    }

    private fun parseAtomEntry(el: Element, feedId: String, feedName: String): RssItem? {
        val title = childText(el, "title").orEmpty().trim()
        val idText = childText(el, "id").orEmpty().trim()
        var link = ""
        var size = 0L
        val children = el.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && node.localNameOrTag() == "link") {
                val linkEl = node as Element
                val href = linkEl.getAttribute("href").trim()
                val rel = linkEl.getAttribute("rel").trim()
                val type = linkEl.getAttribute("type").trim()
                val len = linkEl.getAttribute("length").toLongOrNull() ?: 0L
                if (len > 0L && size == 0L) size = len
                if (href.startsWith("magnet:", ignoreCase = true) ||
                    rel.equals("enclosure", ignoreCase = true) ||
                    type.contains("bittorrent", ignoreCase = true)
                ) {
                    link = href
                    break
                } else if (link.isEmpty() && href.isNotEmpty()) {
                    link = href
                }
            }
        }
        if (link.isEmpty()) link = idText
        if (title.isEmpty() && link.isEmpty()) return null
        val summary = stripHtml(
            childText(el, "summary").orEmpty().ifEmpty { childText(el, "content").orEmpty() }
        )
        val dateRaw = childText(el, "updated").orEmpty().ifEmpty { childText(el, "published").orEmpty() }
        val stableId = "$feedId::${idText.ifEmpty { link.ifEmpty { title } }}"
        return RssItem(
            id = stableId,
            feedId = feedId,
            feedName = feedName,
            title = title.ifEmpty { link },
            link = link,
            description = summary,
            pubDateMs = parseDateMs(dateRaw),
            sizeBytes = size
        )
    }

    private fun Node.localNameOrTag(): String = localName ?: nodeName.substringAfter(':')

    private fun firstChildElement(parent: Element, localName: String): Element? {
        val list = parent.childNodes
        for (i in 0 until list.length) {
            val node = list.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && node.localNameOrTag().equals(localName, ignoreCase = true)) {
                return node as Element
            }
        }
        return null
    }

    private fun childText(parent: Element, localName: String): String? =
        firstChildElement(parent, localName)?.textContent

    private fun stripHtml(raw: String): String =
        raw.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(400)

    private fun parseDateMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        for (pattern in DATE_FORMATS) {
            try {
                val parsed = SimpleDateFormat(pattern, Locale.US).parse(raw.trim())
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next
            }
        }
        return 0L
    }

    private fun fetchUrl(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "QbLite/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            runCatching {
                if (feedsFile.exists()) {
                    val arr = JSONArray(feedsFile.readText())
                    val loaded = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        RssFeed(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            url = o.optString("url"),
                            lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                            lastError = o.optString("lastError")
                        ).takeIf { it.id.isNotEmpty() && it.url.isNotEmpty() }
                    }
                    _feeds.value = loaded
                }
            }
            runCatching {
                if (itemsFile.exists()) {
                    val arr = JSONArray(itemsFile.readText())
                    val loaded = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        RssItem(
                            id = o.optString("id"),
                            feedId = o.optString("feedId"),
                            feedName = o.optString("feedName"),
                            title = o.optString("title"),
                            link = o.optString("link"),
                            description = o.optString("description"),
                            pubDateMs = o.optLong("pubDateMs", 0L),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            isRead = o.optBoolean("isRead", false)
                        ).takeIf { it.id.isNotEmpty() }
                    }
                    _items.value = loaded
                }
            }
        }
    }

    private fun saveFeedsLocked(feeds: List<RssFeed>) {
        val arr = JSONArray()
        for (f in feeds) {
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("url", f.url)
                    .put("lastUpdatedMs", f.lastUpdatedMs)
                    .put("lastError", f.lastError)
            )
        }
        atomicWrite(feedsFile, arr.toString())
    }

    private fun saveItemsLocked(items: List<RssItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("feedId", item.feedId)
                    .put("feedName", item.feedName)
                    .put("title", item.title)
                    .put("link", item.link)
                    .put("description", item.description)
                    .put("pubDateMs", item.pubDateMs)
                    .put("sizeBytes", item.sizeBytes)
                    .put("isRead", item.isRead)
            )
        }
        atomicWrite(itemsFile, arr.toString())
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        private const val MAX_STORED_ITEMS = 500
        private val DATE_FORMATS = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
    }
}
