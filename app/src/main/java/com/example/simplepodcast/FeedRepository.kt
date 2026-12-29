package com.example.simplepodcast

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

class FeedRepository(private val context: Context) {
    private val client = OkHttpClient()
    private val cacheFile = File(context.cacheDir, "feed.xml")

    /** Fetch the bundled show's RSS feed. Falls back to cached/bundled XML when offline. */
    suspend fun load(): PodcastFeed = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(DEFAULT_FEED_URL)
                .header("User-Agent", "SimplePodcast/1.0 (+Android)")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val xml = response.body?.string().orEmpty()
                val feed = RssParser.parse(xml.byteInputStream())
                if (feed.episodes.isEmpty()) error("该订阅源里没有找到可播放的音频")
                cacheFile.writeText(xml)
                feed
            }
        } catch (e: Exception) {
            val cached = readValid(readCache())
            if (cached != null) cached else readBundled() ?: throw e
        }
    }

    fun readCache(): PodcastFeed? {
        if (!cacheFile.exists()) return null
        return try {
            RssParser.parse(cacheFile.readText().byteInputStream())
        } catch (_: Exception) {
            null
        }
    }

    /** Bundled snapshot so the episode list is available even on first offline launch. */
    fun readBundled(): PodcastFeed? = try {
        context.resources.openRawResource(R.raw.feed_cache).use { RssParser.parse(it) }
    } catch (_: Exception) {
        null
    }

    private fun readValid(feed: PodcastFeed?): PodcastFeed? =
        feed?.takeIf { it.episodes.isNotEmpty() }

    companion object {
        const val DEFAULT_FEED_URL = "https://www.ximalaya.com/album/23548094.xml"
    }
}
