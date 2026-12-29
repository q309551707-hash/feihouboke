package com.example.simplepodcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

class PodcastCoreTest {

    @Test
    fun parseDurationMs_handlesAllFormats() {
        assertEquals(9_440_000L, parseDurationMs("2:37:20"))
        assertEquals(2_896_000L, parseDurationMs("48:16"))
        assertEquals(95_000L, parseDurationMs("95"))
        assertEquals(3_723_500L, parseDurationMs("01:02:03.5"))
        assertEquals(0L, parseDurationMs(""))
        assertEquals(0L, parseDurationMs("invalid"))
        assertEquals(0L, parseDurationMs("-10"))
    }

    @Test
    fun formatTime_clampsNegativeAndFormatsHours() {
        assertEquals("00:00", formatTime(-1_500L))
        assertEquals("00:00", formatTime(0L))
        assertEquals("00:59", formatTime(59_000L))
        assertEquals("1:01:01", formatTime(3_661_000L))
    }

    @Test
    fun formatSpeed_omitsTrailingZeroForWholeNumbers() {
        assertEquals("1x", formatSpeed(1f))
        assertEquals("1.25x", formatSpeed(1.25f))
        assertEquals("1.5x", formatSpeed(1.5f))
        assertEquals("2x", formatSpeed(2f))
    }

    @Test
    fun rssParser_parsesRss2WithCdataHtmlAndSkipsNonAudio() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title><![CDATA[测试播客]]></title>
                <itunes:author><![CDATA[主播甲]]></itunes:author>
                <description><![CDATA[<p>第一段<br/>第二段 &amp; 更多</p>]]></description>
                <itunes:image href="https://example.com/show.jpg"/>
                <item>
                  <guid>ep-1</guid>
                  <title><![CDATA[第一期节目]]></title>
                  <description><![CDATA[<p>简介内容</p>]]></description>
                  <pubDate>Sun, 27 Dec 2026 16:00:00 GMT</pubDate>
                  <itunes:duration>1:05:10</itunes:duration>
                  <itunes:image href="https://example.com/ep1.jpg"/>
                  <enclosure url="https://example.com/ep1.m4a" type="audio/x-m4a"/>
                </item>
                <item>
                  <guid>non-audio</guid>
                  <title>PDF 附件</title>
                  <enclosure url="https://example.com/notes.pdf" type="application/pdf"/>
                </item>
                <item>
                  <enclosure url="https://example.com/ep2.mp3" type=""/>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = RssParser.parse(xml.byteInputStream())
        assertEquals("测试播客", feed.title)
        assertEquals("主播甲", feed.author)
        assertEquals("第一段 第二段 & 更多", feed.description)
        assertEquals("https://example.com/show.jpg", feed.imageUrl)
        assertEquals(2, feed.episodes.size)

        val ep1 = feed.episodes[0]
        assertEquals("ep-1", ep1.guid)
        assertEquals("第一期节目", ep1.title)
        assertEquals("简介内容", ep1.description)
        assertEquals("1:05:10", ep1.duration)
        assertEquals("https://example.com/ep1.jpg", ep1.imageUrl)
        assertEquals(1798387200000L, ep1.pubDateMs)

        val ep2 = feed.episodes[1]
        assertEquals("https://example.com/ep2.mp3", ep2.guid)
        assertEquals("(无标题)", ep2.title)
    }

    @Test
    fun rssParser_parsesAtomWithNestedAuthorAndIsoDates() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <title>Atom Show</title>
              <subtitle>Atom Sub</subtitle>
              <author><name>Jane Doe</name></author>
              <entry>
                <id>atom-1</id>
                <title>Atom Episode</title>
                <published>2026-06-01T12:00:00Z</published>
                <itunes:duration>12:34</itunes:duration>
                <itunes:image href="https://example.com/atom1.png"/>
                <summary><![CDATA[<p>Summary text</p>]]></summary>
                <link rel="enclosure" href="https://example.com/atom1.mp3" type="audio/mpeg"/>
              </entry>
            </feed>
        """.trimIndent()

        val feed = RssParser.parse(xml.byteInputStream())
        assertEquals("Atom Show", feed.title)
        assertEquals("Jane Doe", feed.author)
        assertEquals(1, feed.episodes.size)
        val ep = feed.episodes.first()
        assertEquals("atom-1", ep.guid)
        assertEquals("12:34", ep.duration)
        assertEquals("https://example.com/atom1.png", ep.imageUrl)
        assertTrue(ep.pubDateMs > 0L)
    }

    @Test
    fun bundledFeedCache_parsesAll270EpisodesAndSortsByTimestamp() {
        val candidates = listOf(
            File("src/main/res/raw/feed_cache.xml"),
            File("app/src/main/res/raw/feed_cache.xml")
        )
        val feedFile = candidates.firstOrNull { it.exists() }
            ?: error("feed_cache.xml not found from ${File(".").absolutePath}")

        val prevTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            val feed = feedFile.inputStream().use { RssParser.parse(it) }
            assertEquals("三角铁", feed.title)
            assertEquals("春典", feed.author)
            assertEquals(270, feed.episodes.size)
            assertTrue(feed.episodes.all { it.audioUrl.isNotBlank() })
            assertTrue(feed.episodes.all { it.imageUrl.isNotBlank() })
            assertTrue(feed.episodes.all { it.pubDateMs > 0L })

            val desc = PodcastViewModel.sortEpisodes(feed.episodes, descending = true)
            assertEquals("2026-12-28", desc.first().pubDate)
            assertEquals("2020-05-11", desc.last().pubDate)

            // Verify millisecond tie-breaking on 2022-05-08 (two episodes same day)
            val sameDayDesc = desc.filter { it.pubDate == "2022-05-08" || it.pubDate == "2022-05-09" }
            assertTrue(sameDayDesc.size >= 2)
            assertTrue(sameDayDesc[0].pubDateMs >= sameDayDesc[1].pubDateMs)

            val asc = PodcastViewModel.sortEpisodes(feed.episodes, descending = false)
            assertEquals("2020-05-11", asc.first().pubDate)
            assertEquals("2026-12-28", asc.last().pubDate)
            for (i in 1 until asc.size) {
                assertTrue("Ascending sort order failed at index $i", asc[i].pubDateMs >= asc[i - 1].pubDateMs)
            }
        } finally {
            TimeZone.setDefault(prevTz)
        }
    }
}
