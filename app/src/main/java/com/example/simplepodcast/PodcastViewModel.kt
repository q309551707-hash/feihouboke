package com.example.simplepodcast

import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val feed: PodcastFeed = PodcastFeed(),
    val sortedEpisodes: List<Episode> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val playingGuid: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val sleepMinutesLeft: Int = 0,
    val sortDescending: Boolean = true
)

class PodcastViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("simple_podcast", Context.MODE_PRIVATE)
    private val repo = FeedRepository(app)
    private var controller: MediaController? = null
    private var tickJob: Job? = null
    private var sleepJob: Job? = null
    private var lastSaveAt = 0L

    private val sortDescending = prefs.getBoolean(KEY_SORT_DESC, true)
    private val _ui = MutableStateFlow(UiState(sortDescending = sortDescending))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        connectController()
        (repo.readCache() ?: repo.readBundled())?.let { cached ->
            if (cached.episodes.isNotEmpty()) {
                _ui.update {
                    it.copy(feed = cached, sortedEpisodes = sortEpisodes(cached.episodes, sortDescending))
                }
            }
        }
        refresh()
    }

    private fun connectController() {
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                try {
                    val c = future.get()
                    controller = c
                    c.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) {
                                currentEpisode()?.let { savePosition(it.guid, 0L) }
                                _ui.update { it.copy(isPlaying = false, playingGuid = null) }
                            }
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _ui.update { it.copy(isPlaying = isPlaying) }
                            if (isPlaying) startTicker() else stopTicker()
                        }
                    })
                    startTicker()
                } catch (e: Exception) {
                    _ui.update { it.copy(error = "播放器连接失败：${e.message}") }
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val feed = repo.load()
                _ui.update {
                    it.copy(
                        feed = feed,
                        sortedEpisodes = sortEpisodes(feed.episodes, it.sortDescending),
                        loading = false,
                        error = null
                    )
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        loading = false,
                        error = "加载失败：${e.message ?: "请检查网络"}"
                    )
                }
            }
        }
    }

    fun toggleSort() {
        val next = !_ui.value.sortDescending
        prefs.edit().putBoolean(KEY_SORT_DESC, next).apply()
        _ui.update {
            it.copy(
                sortDescending = next,
                sortedEpisodes = sortEpisodes(it.feed.episodes, next)
            )
        }
    }

    fun onEpisodeClick(episode: Episode) {
        if (_ui.value.playingGuid == episode.guid) togglePlay() else play(episode)
    }

    /** Switch to the previous (-1) or next (+1) episode in the currently displayed order. */
    fun playAdjacent(delta: Int) {
        val list = _ui.value.sortedEpisodes
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.guid == _ui.value.playingGuid }
        val target = if (index < 0) list.firstOrNull() else list.getOrNull(index + delta)
        target?.let { play(it) }
    }

    fun play(episode: Episode) {
        val c = controller ?: return
        currentEpisode()?.let { savePosition(it.guid, c.currentPosition.coerceAtLeast(0L)) }
        val startAt = getPosition(episode.guid)
        val item = MediaItem.Builder()
            .setUri(episode.audioUrl)
            .setMediaId(episode.guid)
            .build()
        c.setMediaItem(item, startAt)
        c.setPlaybackParameters(PlaybackParameters(_ui.value.speed))
        c.prepare()
        c.play()
        _ui.update {
            it.copy(
                playingGuid = episode.guid,
                isPlaying = true,
                positionMs = startAt,
                durationMs = 0L
            )
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else if (c.mediaItemCount == 0) {
            _ui.value.feed.episodes.firstOrNull()?.let { play(it) }
        } else {
            c.play()
        }
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _ui.update { it.copy(positionMs = ms) }
    }

    fun cycleSpeed() {
        val speeds = listOf(1f, 1.25f, 1.5f, 2f)
        val next = speeds.firstOrNull { it > _ui.value.speed + 0.01f } ?: 1f
        controller?.setPlaybackParameters(PlaybackParameters(next))
        _ui.update { it.copy(speed = next) }
    }

    fun cycleSleepTimer() {
        sleepJob?.cancel()
        val options = listOf(0, 15, 30, 60)
        val current = _ui.value.sleepMinutesLeft
        val next = options.firstOrNull { it > current } ?: 0
        if (next == 0) {
            _ui.update { it.copy(sleepMinutesLeft = 0) }
            return
        }
        _ui.update { it.copy(sleepMinutesLeft = next) }
        sleepJob = viewModelScope.launch {
            var left = next * 60
            while (left > 0) {
                delay(60_000L)
                left -= 1
                _ui.update { it.copy(sleepMinutesLeft = left) }
            }
            controller?.pause()
            _ui.update { it.copy(sleepMinutesLeft = 0) }
        }
    }

    fun savedPosition(guid: String): Long = getPosition(guid)

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = viewModelScope.launch {
            while (true) {
                val c = controller
                if (c != null && c.isPlaying) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.coerceAtLeast(0L)
                    _ui.update { it.copy(positionMs = pos, durationMs = dur) }
                    val now = System.currentTimeMillis()
                    if (now - lastSaveAt > 5000) {
                        currentEpisode()?.let { savePosition(it.guid, pos) }
                        lastSaveAt = now
                    }
                }
                delay(1000)
            }
        }
    }

    private fun stopTicker() {
        val c = controller
        if (c != null) currentEpisode()?.let { savePosition(it.guid, c.currentPosition.coerceAtLeast(0L)) }
        tickJob?.cancel()
        tickJob = null
    }

    private fun currentEpisode(): Episode? {
        val guid = _ui.value.playingGuid ?: return null
        return _ui.value.feed.episodes.firstOrNull { it.guid == guid }
    }

    private fun savePosition(guid: String, pos: Long) {
        prefs.edit().putLong("pos:$guid", pos).apply()
    }

    private fun getPosition(guid: String): Long = prefs.getLong("pos:$guid", 0L)

    override fun onCleared() {
        stopTicker()
        sleepJob?.cancel()
        controller?.let { c ->
            currentEpisode()?.let { savePosition(it.guid, c.currentPosition.coerceAtLeast(0L)) }
            c.release()
        }
        controller = null
        super.onCleared()
    }

    companion object {
        private const val KEY_SORT_DESC = "sort_descending"

        private fun sortEpisodes(episodes: List<Episode>, descending: Boolean): List<Episode> {
            val byDate = episodes.sortedByDescending { it.pubDate }
            return if (descending) byDate else byDate.reversed()
        }
    }
}
