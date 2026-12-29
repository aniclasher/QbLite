package com.qblite.app

import com.qblite.app.storage.RssFeedFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class RssFeedFetcherTest {

    @Test
    fun parseFeedXml_parsesRss20WithEnclosureAndMagnet() {
        val dir = Files.createTempDirectory("qblite_rss_test").toFile()
        try {
            val fetcher = RssFeedFetcher(dir)
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0" xmlns:torrent="http://xmlns.ezrss.it/0.1/">
                  <channel>
                    <title>Linux ISOs</title>
                    <item>
                      <title>Ubuntu 24.04 Desktop</title>
                      <guid>item-1</guid>
                      <description><![CDATA[<b>Fast</b> LTS release]]></description>
                      <enclosure url="https://releases.example.com/ubuntu.torrent" length="4294967296" type="application/x-bittorrent" />
                      <pubDate>Mon, 29 Apr 2024 12:00:00 +0000</pubDate>
                    </item>
                    <item>
                      <title>Debian 12 Netinst</title>
                      <guid>item-2</guid>
                      <torrent:magnetURI>magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567</torrent:magnetURI>
                      <torrent:contentLength>671088640</torrent:contentLength>
                      <link>https://debian.example.com/info</link>
                    </item>
                  </channel>
                </rss>
            """.trimIndent()

            val items = fetcher.parseFeedXml(xml, "f1", "Linux ISOs")
            assertEquals(2, items.size)
            assertEquals("Ubuntu 24.04 Desktop", items[0].title)
            assertEquals("https://releases.example.com/ubuntu.torrent", items[0].link)
            assertEquals(4294967296L, items[0].sizeBytes)
            assertEquals("Fast LTS release", items[0].description)
            assertTrue(items[0].pubDateMs > 0L)

            assertEquals("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567", items[1].link)
            assertEquals(671088640L, items[1].sizeBytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun parseFeedXml_parsesAtomFeed() {
        val dir = Files.createTempDirectory("qblite_atom_test").toFile()
        try {
            val fetcher = RssFeedFetcher(dir)
            val atom = """
                <?xml version="1.0" encoding="utf-8"?>
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <title>Atom Torrents</title>
                  <entry>
                    <id>entry-1</id>
                    <title>Fedora Workstation</title>
                    <link rel="enclosure" type="application/x-bittorrent" length="2147483648" href="https://fedora.example.com/ws.torrent" />
                    <updated>2024-05-01T10:30:00Z</updated>
                    <summary>Official release</summary>
                  </entry>
                </feed>
            """.trimIndent()

            val items = fetcher.parseFeedXml(atom, "f2", "Atom Torrents")
            assertEquals(1, items.size)
            assertEquals("Fedora Workstation", items[0].title)
            assertEquals("https://fedora.example.com/ws.torrent", items[0].link)
            assertEquals(2147483648L, items[0].sizeBytes)
            assertTrue(items[0].pubDateMs > 0L)
        } finally {
            dir.deleteRecursively()
        }
    }
}
