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
    val description: String = "",
    val duration: String = "",
    val imageUrl: String = ""
)
