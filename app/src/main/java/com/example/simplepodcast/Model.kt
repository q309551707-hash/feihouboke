package com.example.simplepodcast

data class PodcastFeed(
    val title: String = "",
    val author: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val episodes: List<Episode> = emptyList()
)

data class Episode(
    val guid: String,
    val title: String,
    val audioUrl: String,
    val pubDate: String = "",
    val pubDateMs: Long = 0L,
    val description: String = "",
    val duration: String = "",
    val imageUrl: String = ""
)

/** Parses RSS itunes:duration values such as "2:37:20", "48:16", or seconds into milliseconds. */
fun parseDurationMs(raw: String): Long {
    val parts = raw.trim().split(":").mapNotNull { it.trim().toDoubleOrNull() }
    val seconds = when (parts.size) {
        3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
        2 -> parts[0] * 60.0 + parts[1]
        1 -> parts[0]
        else -> return 0L
    }
    return (seconds * 1000.0).toLong().coerceAtLeast(0L)
}

fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0L) / 1000L
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"
