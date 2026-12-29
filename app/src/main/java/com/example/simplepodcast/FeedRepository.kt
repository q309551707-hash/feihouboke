package com.example.simplepodcast

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class FeedRepository(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val cacheFile = File(context.cacheDir, "feed.xml")
    private val tempCacheFile = File(context.cacheDir, "feed.xml.tmp")

    /** Fetches the remote RSS feed and caches it atomically. Throws on network/parse error. */
    suspend fun fetchRemote(): PodcastFeed = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(DEFAULT_FEED_URL)
            .header("User-Agent", "SimplePodcast/1.0 (+Android)")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val xml = response.body?.string().orEmpty()
            val feed = RssParser.parse(xml.byteInputStream())
            if (feed.episodes.isEmpty()) error("该订阅源里没有找到可播放的音频")
            tempCacheFile.writeText(xml)
            if (!tempCacheFile.renameTo(cacheFile)) {
                cacheFile.writeText(xml)
                tempCacheFile.delete()
            }
            feed
        }
    }

    /** Returns cached feed if valid, or bundled offline snapshot. */
    suspend fun loadLocalFallback(): PodcastFeed? = withContext(Dispatchers.IO) {
        readValid(readCache()) ?: readValid(readBundled())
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
