package com.example.simplepodcast

import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Minimal RSS 2.0 / Atom parser: extracts channel metadata and audio enclosures. */
object RssParser {
    private val NO_NAMESPACE: String? = null
    private val inputDate = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT")
    }
    private val outputDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT")
    }

    fun parse(input: InputStream): PodcastFeed = input.use { stream ->
        val parser = Xml.newPullParser().apply {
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

    private fun readRss(parser: XmlPullParser): PodcastFeed {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "rss")
        var title = ""
        var author = ""
        var description = ""
        var imageUrl = ""
        val episodes = mutableListOf<Episode>()
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "channel") {
                while (parser.next() != XmlPullParser.END_TAG) {
                    if (parser.eventType != XmlPullParser.START_TAG) continue
                    when (parser.name) {
                        "title" -> title = readText(parser).trim()
                        "description" -> description = plainText(readText(parser))
                        "itunes:author", "author" -> author = readText(parser).trim()
                        "itunes:image", "image" -> {
                            if (imageUrl.isEmpty()) imageUrl = readImageHref(parser)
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
        var guid = ""
        var duration = ""
        var imageUrl = ""
        var audioUrl = ""
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "description" -> description = plainText(readText(parser))
                "pubDate" -> pubDate = formatDate(readText(parser).trim())
                "guid" -> guid = readText(parser).trim()
                "itunes:duration" -> duration = readText(parser).trim()
                "itunes:image", "image" -> {
                    if (imageUrl.isEmpty()) imageUrl = readImageHref(parser)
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
        val episodes = mutableListOf<Episode>()
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "subtitle" -> description = plainText(readText(parser))
                "author" -> author = readText(parser).trim()
                "entry" -> readEntry(parser)?.let { episodes.add(it) }
                else -> skip(parser)
            }
        }
        return PodcastFeed(title, author, description, "", episodes)
    }

    private fun readEntry(parser: XmlPullParser): Episode? {
        parser.require(XmlPullParser.START_TAG, NO_NAMESPACE, "entry")
        var title = ""
        var description = ""
        var pubDate = ""
        var id = ""
        var audioUrl = ""
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "title" -> title = readText(parser).trim()
                "summary", "content" -> description = plainText(readText(parser))
                "updated", "published" -> pubDate = formatDate(readText(parser).trim())
                "id" -> id = readText(parser).trim()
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
            description = description
        )
    }

    /** Reads an <itunes:image href="..."/> or <image><url>...</url></image>. */
    private fun readImageHref(parser: XmlPullParser): String {
        val href = parser.getAttributeValue(null, "href")
        if (!href.isNullOrBlank()) {
            skip(parser)
            return href
        }
        var url = ""
        while (parser.next() != XmlPullParser.END_TAG) {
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
        val unescaped = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
        return unescaped.replace(Regex("\\s+"), " ").trim()
    }

    private fun formatDate(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            outputDate.format(inputDate.parse(raw) ?: return raw)
        } catch (_: Exception) {
            raw
        }
    }

    private fun skip(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) throw IllegalStateException()
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
            }
        }
    }

    private fun isAudioUrl(url: String): Boolean {
        val lower = url.substringBefore('?').lowercase()
        return listOf(".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".flac")
            .any { lower.endsWith(it) }
    }
}
