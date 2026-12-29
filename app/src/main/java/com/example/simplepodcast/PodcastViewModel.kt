package com.example.simplepodcast

import android.app.Application
import android.content.ComponentName
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class UiState(
    val feed: PodcastFeed = PodcastFeed(),
    val sortedEpisodes: List<Episode> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val playingGuid: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val sleepSecondsLeft: Int = 0,
    val sortDescending: Boolean = true,
    val savedPositions: Map<String, Long> = emptyMap(),
    val trackDirection: Int = 1
)

class PodcastViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = PodcastPreferences(app)
    private val repo = FeedRepository(app)
    private val fallbackArtworkUri: Uri =
        Uri.parse("android.resource://${app.packageName}/${R.raw.cover}")

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pendingPlayEpisode: Episode? = null

    private var tickJob: Job? = null
    private var sleepJob: Job? = null
    private var refreshJob: Job? = null

    private var selectedSleepMinutes = 0
    private var seekGuardTargetMs = 0L
    private var seekGuardUntilElapsedMs = 0L

    private val _ui = MutableStateFlow(
        UiState(
            sortDescending = prefs.sortDescending,
            speed = prefs.speed
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when {
            key == null -> {
                val all = prefs.loadAllPositions()
                _ui.update { it.copy(savedPositions = all) }
            }
            key.startsWith(PodcastPreferences.KEY_POS_PREFIX) -> {
                val guid = key.removePrefix(PodcastPreferences.KEY_POS_PREFIX)
                val pos = prefs.getPosition(guid)
                _ui.update { state ->
                    val updated = if (pos > 0L) {
                        state.savedPositions + (guid to pos)
                    } else {
                        state.savedPositions - guid
                    }
                    state.copy(savedPositions = updated)
                }
            }
        }
    }

    init {
        prefs.registerListener(prefListener)
        connectController()
        viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val (cached, positions) = withContext(Dispatchers.IO) {
                repo.loadLocalFallback() to prefs.loadAllPositions()
            }
            if (cached != null && cached.episodes.isNotEmpty()) {
                applyLoadedFeed(cached, positions)
            } else if (positions.isNotEmpty()) {
                _ui.update { it.copy(savedPositions = positions) }
            }
            refresh(isManual = false)
        }
    }

    private fun connectController() {
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val c = future.get()
                    controller = c
                    c.addListener(playerListener)
                    val pending = pendingPlayEpisode
                    pendingPlayEpisode = null
                    if (pending != null) {
                        play(pending)
                    } else if (c.mediaItemCount > 0) {
                        syncFromController(c)
                        syncPlaylistOrder()
                    }
                } catch (e: Exception) {
                    _ui.update { it.copy(error = "播放器连接失败：${e.message}") }
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller ?: return
            val activeGuid = c.currentMediaItem?.mediaId
            _ui.update { state ->
                val ended = playbackState == Player.STATE_ENDED
                state.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isPlaying = c.playWhenReady && !ended,
                    positionMs = if (ended) 0L else state.positionMs,
                    durationMs = resolveDurationMs(c, activeGuid ?: state.playingGuid)
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                stopTicker()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val c = controller ?: return
            val ended = c.playbackState == Player.STATE_ENDED
            _ui.update { it.copy(isPlaying = playWhenReady && !ended) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) startTicker() else stopTicker()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller ?: return
            val guid = mediaItem?.mediaId ?: return
            seekGuardUntilElapsedMs = 0L
            val pos = c.currentPosition.coerceAtLeast(0L)
            val dur = resolveDurationMs(c, guid)
            _ui.update { state ->
                val oldIdx = state.sortedEpisodes.indexOfFirst { it.guid == state.playingGuid }
                val newIdx = state.sortedEpisodes.indexOfFirst { it.guid == guid }
                val dir = if (oldIdx >= 0 && newIdx >= 0 && oldIdx != newIdx) {
                    if (newIdx > oldIdx) 1 else -1
                } else {
                    state.trackDirection
                }
                state.copy(
                    playingGuid = guid,
                    positionMs = pos,
                    durationMs = dur,
                    isPlaying = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
                    isBuffering = c.playbackState == Player.STATE_BUFFERING,
                    error = null,
                    trackDirection = dir
                )
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                val pos = newPosition.positionMs.coerceAtLeast(0L)
                val now = SystemClock.elapsedRealtime()
                if (now >= seekGuardUntilElapsedMs || abs(pos - seekGuardTargetMs) <= 2_000L) {
                    seekGuardUntilElapsedMs = 0L
                    _ui.update { it.copy(positionMs = pos) }
                }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _ui.update { it.copy(speed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopTicker()
            _ui.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = "播放失败：${error.localizedMessage ?: "请检查网络连接"}"
                )
            }
        }
    }

    fun refresh(isManual: Boolean = true) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = if (isManual) null else it.error) }
            try {
                val feed = repo.fetchRemote()
                applyLoadedFeed(feed, _ui.value.savedPositions)
                _ui.update { it.copy(loading = false, error = null) }
            } catch (e: Exception) {
                val showError = isManual || _ui.value.sortedEpisodes.isEmpty()
                _ui.update {
                    it.copy(
                        loading = false,
                        error = if (showError) "刷新失败：${e.message ?: "请检查网络"}" else it.error
                    )
                }
            }
        }
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    fun toggleSort() {
        val next = !_ui.value.sortDescending
        prefs.sortDescending = next
        _ui.update {
            it.copy(
                sortDescending = next,
                sortedEpisodes = sortEpisodes(it.feed.episodes, next)
            )
        }
        syncPlaylistOrder()
    }

    /** Opens or resumes an episode from the main list without accidentally pausing an active track. */
    fun onEpisodeRowClick(episode: Episode) {
        val c = controller
        if (c != null &&
            c.mediaItemCount > 0 &&
            c.currentMediaItem?.mediaId == episode.guid &&
            c.playWhenReady &&
            c.playbackState != Player.STATE_ENDED
        ) {
            return
        }
        play(episode)
    }

    /** Toggles play/pause from the inline play button on an episode row. */
    fun onEpisodePlayButtonClick(episode: Episode) {
        if (_ui.value.playingGuid == episode.guid) {
            togglePlay()
        } else {
            play(episode)
        }
    }

    /** Picks an episode from the queue drawer without restarting buffering if already loaded. */
    fun onQueueItemClick(episode: Episode) {
        val c = controller
        if (c != null &&
            c.mediaItemCount > 0 &&
            c.currentMediaItem?.mediaId == episode.guid
        ) {
            if (!c.playWhenReady || c.playbackState == Player.STATE_ENDED || c.playbackState == Player.STATE_IDLE) {
                togglePlay()
            }
        } else {
            play(episode)
        }
    }

    /** Switches to the previous (-1) or next (+1) episode in the currently displayed order. */
    fun playAdjacent(delta: Int) {
        val list = _ui.value.sortedEpisodes
        if (list.isEmpty()) return
        val c = controller
        if (c != null && c.mediaItemCount > 1 && c.currentMediaItem?.mediaId == _ui.value.playingGuid) {
            val moved = if (delta < 0) {
                if (c.hasPreviousMediaItem()) {
                    c.seekToPreviousMediaItem()
                    true
                } else {
                    false
                }
            } else {
                if (c.hasNextMediaItem()) {
                    c.seekToNextMediaItem()
                    true
                } else {
                    false
                }
            }
            if (moved) {
                if (c.playbackState == Player.STATE_IDLE || c.playbackState == Player.STATE_ENDED) {
                    c.prepare()
                }
                if (!c.playWhenReady) {
                    c.play()
                }
            }
            return
        }
        val index = list.indexOfFirst { it.guid == _ui.value.playingGuid }
        val target = if (index < 0) list.firstOrNull() else list.getOrNull(index + delta)
        target?.let { play(it) }
    }

    fun play(episode: Episode) {
        prefs.lastGuid = episode.guid
        seekGuardUntilElapsedMs = 0L

        val knownDur = parseDurationMs(episode.duration)
        val saved = prefs.getPosition(episode.guid)
        val startAt = if (knownDur > 0L && saved >= knownDur - 1_500L) 0L else saved

        val c = controller
        if (c == null) {
            pendingPlayEpisode = episode
            _ui.update {
                it.copy(
                    playingGuid = episode.guid,
                    isPlaying = true,
                    isBuffering = true,
                    positionMs = startAt,
                    durationMs = knownDur,
                    error = null
                )
            }
            return
        }

        if (c.mediaItemCount > 0 && c.currentMediaItem?.mediaId == episode.guid) {
            when (c.playbackState) {
                Player.STATE_ENDED -> {
                    c.seekTo(c.currentMediaItemIndex, 0L)
                    c.play()
                }
                Player.STATE_IDLE -> {
                    c.seekTo(c.currentMediaItemIndex, startAt)
                    c.setPlaybackParameters(PlaybackParameters(_ui.value.speed))
                    c.prepare()
                    c.play()
                }
                else -> {
                    c.setPlaybackParameters(PlaybackParameters(_ui.value.speed))
                    if (!c.playWhenReady) c.play()
                }
            }
            _ui.update { it.copy(playingGuid = episode.guid, error = null) }
            return
        }

        val outgoingGuid = c.currentMediaItem?.mediaId
        if (outgoingGuid != null && outgoingGuid != episode.guid && c.playbackState != Player.STATE_ENDED) {
            val outPos = c.currentPosition.coerceAtLeast(0L)
            val outDur = c.duration
            val toSave = if (outDur > 0L && outPos >= outDur - 1_500L) 0L else outPos
            prefs.savePosition(outgoingGuid, toSave)
        }

        val feed = _ui.value.feed
        val playlist = _ui.value.sortedEpisodes.takeIf { list ->
            list.any { it.guid == episode.guid }
        } ?: listOf(episode)
        val oldIndex = playlist.indexOfFirst { it.guid == outgoingGuid }
        val targetIndex = playlist.indexOfFirst { it.guid == episode.guid }.coerceAtLeast(0)
        val dir = if (oldIndex >= 0 && oldIndex != targetIndex) {
            if (targetIndex > oldIndex) 1 else -1
        } else {
            _ui.value.trackDirection
        }
        val mediaItems = playlist.map { buildMediaItem(it, feed) }

        c.setMediaItems(mediaItems, targetIndex, startAt)
        c.setPlaybackParameters(PlaybackParameters(_ui.value.speed))
        c.prepare()
        c.play()

        _ui.update {
            it.copy(
                playingGuid = episode.guid,
                isPlaying = true,
                isBuffering = true,
                positionMs = startAt,
                durationMs = knownDur,
                error = null,
                trackDirection = dir
            )
        }
    }

    fun togglePlay() {
        val c = controller
        if (c == null) {
            val target = currentEpisode() ?: _ui.value.sortedEpisodes.firstOrNull()
            target?.let { play(it) }
            return
        }
        when {
            c.mediaItemCount == 0 -> {
                val target = currentEpisode() ?: _ui.value.sortedEpisodes.firstOrNull()
                target?.let { play(it) }
            }
            c.playbackState == Player.STATE_ENDED -> {
                val idx = c.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: 0
                c.seekTo(idx, 0L)
                c.play()
            }
            c.playbackState == Player.STATE_IDLE -> {
                c.prepare()
                c.play()
            }
            c.playWhenReady -> c.pause()
            else -> c.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (_ui.value.playingGuid == null) return
        seekTo(_ui.value.positionMs + deltaMs)
    }

    fun seekTo(ms: Long) {
        val state = _ui.value
        val ep = currentEpisode()
        val maxDur = state.durationMs.takeIf { it > 0L } ?: parseDurationMs(ep?.duration.orEmpty())
        val target = if (maxDur > 0L) ms.coerceIn(0L, maxDur) else ms.coerceAtLeast(0L)
        seekGuardTargetMs = target
        seekGuardUntilElapsedMs = SystemClock.elapsedRealtime() + 1_500L

        val c = controller
        if (c != null && c.mediaItemCount > 0 && c.currentMediaItem?.mediaId == state.playingGuid) {
            c.seekTo(target)
        } else {
            ep?.let { prefs.savePosition(it.guid, target) }
        }
        _ui.update { it.copy(positionMs = target) }
    }

    fun cycleSpeed() {
        val speeds = listOf(1f, 1.25f, 1.5f, 2f)
        val next = speeds.firstOrNull { it > _ui.value.speed + 0.01f } ?: 1f
        prefs.speed = next
        controller?.setPlaybackParameters(PlaybackParameters(next))
        _ui.update { it.copy(speed = next) }
    }

    fun cycleSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        val options = listOf(0, 15, 30, 60)
        val next = options.firstOrNull { it > selectedSleepMinutes } ?: 0
        selectedSleepMinutes = next
        if (next == 0) {
            _ui.update { it.copy(sleepSecondsLeft = 0) }
            return
        }
        val endElapsed = SystemClock.elapsedRealtime() + next * 60_000L
        _ui.update { it.copy(sleepSecondsLeft = next * 60) }
        sleepJob = viewModelScope.launch {
            while (true) {
                val leftSec = ((endElapsed - SystemClock.elapsedRealtime() + 999L) / 1000L)
                    .toInt()
                    .coerceAtLeast(0)
                _ui.update { it.copy(sleepSecondsLeft = leftSec) }
                if (leftSec <= 0) break
                delay(1_000L)
            }
            controller?.pause()
            selectedSleepMinutes = 0
            _ui.update { it.copy(sleepSecondsLeft = 0) }
        }
    }

    private fun applyLoadedFeed(feed: PodcastFeed, positions: Map<String, Long>) {
        val sorted = sortEpisodes(feed.episodes, _ui.value.sortDescending)
        _ui.update { state ->
            val currentGuid = state.playingGuid ?: prefs.lastGuid?.takeIf { guid ->
                sorted.any { it.guid == guid }
            }
            val currentEp = currentGuid?.let { guid -> sorted.firstOrNull { it.guid == guid } }
            val restoredPos = if (state.playingGuid == null && currentGuid != null) {
                positions[currentGuid] ?: 0L
            } else {
                state.positionMs
            }
            val restoredDur = if (state.durationMs > 0L) {
                state.durationMs
            } else {
                parseDurationMs(currentEp?.duration.orEmpty())
            }
            state.copy(
                feed = feed,
                sortedEpisodes = sorted,
                savedPositions = positions,
                playingGuid = currentGuid,
                positionMs = restoredPos,
                durationMs = restoredDur
            )
        }
        syncPlaylistOrder()
    }

    private fun syncFromController(c: MediaController) {
        val activeGuid = c.currentMediaItem?.mediaId
        val ended = c.playbackState == Player.STATE_ENDED
        val pos = if (ended) 0L else c.currentPosition.coerceAtLeast(0L)
        val dur = resolveDurationMs(c, activeGuid)
        _ui.update { state ->
            state.copy(
                playingGuid = activeGuid ?: state.playingGuid,
                isPlaying = c.playWhenReady && !ended,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = pos,
                durationMs = dur,
                speed = c.playbackParameters.speed
            )
        }
        if (c.isPlaying) startTicker() else stopTicker()
    }

    private fun syncPlaylistOrder() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val activeGuid = c.currentMediaItem?.mediaId ?: return
        val sorted = _ui.value.sortedEpisodes
        val targetIndex = sorted.indexOfFirst { it.guid == activeGuid }
        if (targetIndex < 0) return

        val matches = c.mediaItemCount == sorted.size &&
            (0 until c.mediaItemCount).all { i -> c.getMediaItemAt(i).mediaId == sorted[i].guid }
        if (matches) return

        val feed = _ui.value.feed
        val allItems = sorted.map { buildMediaItem(it, feed) }
        val currentIdx = c.currentMediaItemIndex
        if (currentIdx == C.INDEX_UNSET) return

        if (currentIdx > 0 || targetIndex > 0) {
            c.replaceMediaItems(0, currentIdx, allItems.subList(0, targetIndex))
        }
        if (targetIndex + 1 < allItems.size || targetIndex + 1 < c.mediaItemCount) {
            c.replaceMediaItems(
                targetIndex + 1,
                c.mediaItemCount,
                allItems.subList(targetIndex + 1, allItems.size)
            )
        }
    }

    private fun buildMediaItem(episode: Episode, feed: PodcastFeed): MediaItem {
        val artUri = episode.imageUrl.ifBlank { feed.imageUrl }
            .takeIf { it.isNotBlank() }
            ?.let(Uri::parse)
            ?: fallbackArtworkUri
        val metadata = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(feed.author.ifBlank { "春典" })
            .setAlbumTitle(feed.title.ifBlank { "三角铁" })
            .setArtworkUri(artUri)
            .build()
        return MediaItem.Builder()
            .setUri(episode.audioUrl)
            .setMediaId(episode.guid)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun resolveDurationMs(c: MediaController, guid: String?): Long {
        val playerDur = c.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        if (playerDur != null) return playerDur
        val ep = guid?.let { id -> _ui.value.feed.episodes.firstOrNull { it.guid == id } }
        return parseDurationMs(ep?.duration.orEmpty())
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = viewModelScope.launch {
            while (true) {
                val c = controller
                if (c != null && c.isPlaying) {
                    val rawPos = c.currentPosition.coerceAtLeast(0L)
                    val now = SystemClock.elapsedRealtime()
                    val pos = if (now < seekGuardUntilElapsedMs && abs(rawPos - seekGuardTargetMs) > 2_000L) {
                        seekGuardTargetMs
                    } else {
                        seekGuardUntilElapsedMs = 0L
                        rawPos
                    }
                    val dur = resolveDurationMs(c, c.currentMediaItem?.mediaId)
                    _ui.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(1_000L)
            }
        }
    }

    private fun stopTicker() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun currentEpisode(): Episode? {
        val guid = _ui.value.playingGuid ?: return null
        return _ui.value.feed.episodes.firstOrNull { it.guid == guid }
    }

    override fun onCleared() {
        prefs.unregisterListener(prefListener)
        stopTicker()
        sleepJob?.cancel()
        refreshJob?.cancel()
        controller?.let { c ->
            c.removeListener(playerListener)
            val guid = c.currentMediaItem?.mediaId
            if (guid != null && c.playbackState != Player.STATE_ENDED && c.playbackState != Player.STATE_IDLE) {
                val pos = c.currentPosition.coerceAtLeast(0L)
                val dur = c.duration
                val toSave = if (dur > 0L && pos >= dur - 1_500L) 0L else pos
                prefs.savePosition(guid, toSave)
            }
            c.release()
        }
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onCleared()
    }

    companion object {
        internal fun sortEpisodes(episodes: List<Episode>, descending: Boolean): List<Episode> {
            val byDate = episodes.sortedWith(
                compareByDescending<Episode> { it.pubDateMs }
                    .thenByDescending { it.pubDate }
            )
            return if (descending) byDate else byDate.reversed()
        }
    }
}
