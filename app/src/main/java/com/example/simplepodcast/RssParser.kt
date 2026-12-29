package com.example.simplepodcast

import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Thread-safe minimal RSS 2.0 / Atom parser: extracts channel metadata and audio enclosures. */
object RssParser {
    private val NO_NAMESPACE: String? = null
    private val OUTPUT_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val EXTRA_DATE_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss Z", Locale.US),
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm Z", Locale.US),
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss z", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    )

    fun parse(input: InputStream): PodcastFeed = input.use { stream ->
        val parser = createPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(stream, null)
        }
        parser.nextTag()
        when (parser.name) {
            "rss" -> readRss(parser)
            "feed" -> readAtom(parser)
            else -> throw XmlPullParserException("Unsupported feed root: ${parser.name}")
        }
    }

    private fun createPullParser(): XmlPullParser = try {
        Xml.newPullParser()
    } catch (_: RuntimeException) {
        XmlPullParserFactory.newInstance().newPullParser()
    }

    private fun readRss(parser: XmlPullParser): PodcastFeed {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "rss")
        var title = ""
        var author = ""
        var description = ""
        var imageUrl = ""
        val episodes = mutableListOf<Episode>()
        while (nextWithinTag(parser)) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "channel") {
                while (nextWithinTag(parser)) {
                    if (parser.eventType != XmlPullParser.START_TAG) continue
                    when (parser.name) {
                        "title" -> title = readText(parser).trim()
                        "description" -> description = plainText(readText(parser))
                        "itunes:author", "author" -> {
                            val value = readText(parser).trim()
                            if (author.isEmpty() && value.isNotEmpty()) author = value
                        }
                        "itunes:image", "image" -> {
                            if (imageUrl.isEmpty()) imageUrl = readImageHref(parser)
                            else skip(parser)
                        }
                        "item" -> readItem(parser)?.let { episodes.add(it) }
                        else -> skip(parser)
                    }
                }
            } else {
                skip(parser)
            }
        }
        return PodcastFeed(title, author, description, imageUrl, episodes)
    }

    private fun readItem(parser: XmlPullParser): Episode? {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "item")
        var title = ""
        var description = ""
        var pubDate = ""
        var pubDateMs = 0L
        var guid = ""
        var duration = ""
        var imageUrl = ""
        var audioUrl = ""
        while (nextWithinTag(parser)) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "description" -> description = plainText(readText(parser))
                "pubDate" -> {
                    val (formatted, millis) = parseDate(readText(parser).trim())
                    pubDate = formatted
                    pubDateMs = millis
                }
                "guid" -> guid = readText(parser).trim()
                "itunes:duration" -> duration = readText(parser).trim()
                "itunes:image", "image" -> {
                    if (imageUrl.isEmpty()) imageUrl = readImageHref(parser)
                    else skip(parser)
                }
                "enclosure" -> {
                    val url = parser.getAttributeValue(null, "url").orEmpty()
                    val type = parser.getAttributeValue(null, "type").orEmpty()
                    if (audioUrl.isEmpty() && (type.startsWith("audio/") || isAudioUrl(url))) {
                        audioUrl = url
                    }
                    skip(parser)
                }
                else -> skip(parser)
            }
        }
        if (audioUrl.isEmpty()) return null
        return Episode(
            guid = guid.ifEmpty { audioUrl },
            title = title.ifEmpty { "(无标题)" },
            audioUrl = audioUrl,
            pubDate = pubDate,
            pubDateMs = pubDateMs,
            description = description,
            duration = duration,
            imageUrl = imageUrl
        )
    }

    private fun readAtom(parser: XmlPullParser): PodcastFeed {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "feed")
        var title = ""
        var author = ""
        var description = ""
        var imageUrl = ""
        val episodes = mutableListOf<Episode>()
        while (nextWithinTag(parser)) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "subtitle" -> description = plainText(readText(parser))
                "author" -> author = readAtomAuthor(parser)
                "itunes:image", "logo", "icon" -> {
                    if (imageUrl.isEmpty()) {
                        imageUrl = parser.getAttributeValue(null, "href")?.takeIf { it.isNotBlank() }
                            ?.also { skip(parser) }
                            ?: readText(parser).trim()
                    } else {
                        skip(parser)
                    }
                }
                "entry" -> readEntry(parser)?.let { episodes.add(it) }
                else -> skip(parser)
            }
        }
        return PodcastFeed(title, author, description, imageUrl, episodes)
    }

    private fun readEntry(parser: XmlPullParser): Episode? {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "entry")
        var title = ""
        var description = ""
        var pubDate = ""
        var pubDateMs = 0L
        var id = ""
        var duration = ""
        var imageUrl = ""
        var audioUrl = ""
        while (nextWithinTag(parser)) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "summary", "content" -> {
                    val text = plainText(readText(parser))
                    if (description.isEmpty() || text.length > description.length) description = text
                }
                "updated", "published" -> {
                    val raw = readText(parser).trim()
                    if (pubDateMs == 0L || parser.name == "published") {
                        val (formatted, millis) = parseDate(raw)
                        pubDate = formatted
                        pubDateMs = millis
                    }
                }
                "id" -> id = readText(parser).trim()
                "itunes:duration" -> duration = readText(parser).trim()
                "itunes:image", "media:thumbnail" -> {
                    val href = parser.getAttributeValue(null, "href")
                        ?: parser.getAttributeValue(null, "url")
                    if (imageUrl.isEmpty() && !href.isNullOrBlank()) imageUrl = href
                    skip(parser)
                }
                "link" -> {
                    val href = parser.getAttributeValue(null, "href").orEmpty()
                    val rel = parser.getAttributeValue(null, "rel").orEmpty()
                    val type = parser.getAttributeValue(null, "type").orEmpty()
                    if (audioUrl.isEmpty() &&
                        (rel == "enclosure" || type.startsWith("audio/") || isAudioUrl(href))
                    ) {
                        audioUrl = href
                    }
                    skip(parser)
                }
                else -> skip(parser)
            }
        }
        if (audioUrl.isEmpty()) return null
        return Episode(
            guid = id.ifEmpty { audioUrl },
            title = title.ifEmpty { "(无标题)" },
            audioUrl = audioUrl,
            pubDate = pubDate,
            pubDateMs = pubDateMs,
            description = description,
            duration = duration,
            imageUrl = imageUrl
        )
    }

    /** Reads Atom `<author><name>...</name></author>` or plain `<author>...</author>`. */
    private fun readAtomAuthor(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var name = ""
        while (nextWithinTag(parser)) {
            when (parser.eventType) {
                XmlPullParser.TEXT -> sb.append(parser.text)
                XmlPullParser.START_TAG -> {
                    if (parser.name == "name" && name.isEmpty()) {
                        name = readText(parser).trim()
                    } else {
                        skip(parser)
                    }
                }
            }
        }
        return name.ifEmpty { sb.toString().trim() }
    }

    /** Reads an <itunes:image href="..."/> or <image><url>...</url></image>. */
    private fun readImageHref(parser: XmlPullParser): String {
        val href = parser.getAttributeValue(null, "href")
        if (!href.isNullOrBlank()) {
            skip(parser)
            return href
        }
        var url = ""
        while (nextWithinTag(parser)) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "url") url = readText(parser).trim() else skip(parser)
        }
        return url
    }

    /** Collects TEXT and CDATA chunks, skipping unexpected nested tags. */
    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        while (true) {
            when (parser.next()) {
                XmlPullParser.TEXT -> sb.append(parser.text)
                XmlPullParser.START_TAG -> skip(parser)
                XmlPullParser.END_TAG, XmlPullParser.END_DOCUMENT -> return sb.toString()
            }
        }
    }

    private fun plainText(raw: String): String {
        if (raw.isBlank()) return ""
        val unescaped = try {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
        } catch (_: RuntimeException) {
            stripHtmlFallback(raw)
        }
        return unescaped.replace(Regex("\\s+"), " ").trim()
    }

    private fun stripHtmlFallback(raw: String): String {
        val noTags = raw
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), " ")
            .replace(Regex("<[^>]+>"), "")
        return noTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
    }

    private fun parseDate(raw: String): Pair<String, Long> {
        if (raw.isBlank()) return "" to 0L
        val zone = ZoneId.systemDefault()
        val instant = parseInstant(raw, zone) ?: return raw to 0L
        val formatted = OUTPUT_DATE.format(instant.atZone(zone))
        return formatted to instant.toEpochMilli()
    }

    private fun parseInstant(raw: String, zone: ZoneId): Instant? {
        for (formatter in EXTRA_DATE_FORMATTERS) {
            try {
                return ZonedDateTime.parse(raw, formatter).toInstant()
            } catch (_: Exception) {
            }
            try {
                return LocalDateTime.parse(raw, formatter).atZone(zone).toInstant()
            } catch (_: Exception) {
            }
        }
        return try {
            OffsetDateTime.parse(raw).toInstant()
        } catch (_: Exception) {
            try {
                Instant.parse(raw)
            } catch (_: Exception) {
                try {
                    LocalDate.parse(raw).atStartOfDay(zone).toInstant()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private fun nextWithinTag(parser: XmlPullParser): Boolean {
        val event = parser.next()
        return event != XmlPullParser.END_TAG && event != XmlPullParser.END_DOCUMENT
    }

    private fun skip(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) throw IllegalStateException()
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun isAudioUrl(url: String): Boolean {
        val lower = url.substringBefore('?').lowercase(Locale.US)
        return listOf(".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".flac")
            .any { lower.endsWith(it) }
    }
}
