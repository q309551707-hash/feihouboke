package com.example.simplepodcast

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Background playback via Media3 with audio focus, notification artwork, and progress persistence. */
class PlaybackService : MediaSessionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: PodcastPreferences
    private lateinit var exoPlayer: ExoPlayer
    private var mediaSession: MediaSession? = null
    private var saveJob: Job? = null
    private var activeGuid: String? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        prefs = PodcastPreferences(this)

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("simple_podcast_playback")
                .setChannelName(R.string.playback_channel_name)
                .build()
        )

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .setUsage(C.USAGE_MEDIA)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
            }

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startSavingProgress()
                } else {
                    stopSavingProgress()
                    if (exoPlayer.playbackState != Player.STATE_ENDED &&
                        exoPlayer.playbackState != Player.STATE_IDLE
                    ) {
                        saveCurrentPosition()
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    stopSavingProgress()
                    activeGuid?.let { prefs.savePosition(it, 0L) }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val prevGuid = activeGuid
                val newGuid = mediaItem?.mediaId
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    if (prevGuid != null && prevGuid != newGuid) {
                        prefs.savePosition(prevGuid, 0L)
                    }
                    if (newGuid != null) {
                        val saved = prefs.getPosition(newGuid)
                        if (saved > 0L) exoPlayer.seekTo(saved)
                    }
                }
                activeGuid = newGuid
                if (newGuid != null) prefs.lastGuid = newGuid
            }
        })

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, PodcastForwardingPlayer(exoPlayer))
            .setSessionActivity(sessionActivity)
            .setBitmapLoader(CacheBitmapLoader(FallbackBitmapLoader(this)))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (::exoPlayer.isInitialized) {
            saveCurrentPosition()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopSavingProgress()
        if (::exoPlayer.isInitialized) {
            saveCurrentPosition()
        }
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
        if (::exoPlayer.isInitialized) {
            exoPlayer.release()
        }
        super.onDestroy()
    }

    private fun startSavingProgress() {
        if (saveJob?.isActive == true) return
        saveJob = serviceScope.launch {
            while (true) {
                delay(5_000L)
                if (exoPlayer.isPlaying) {
                    saveCurrentPosition()
                }
            }
        }
    }

    private fun stopSavingProgress() {
        saveJob?.cancel()
        saveJob = null
    }

    private fun saveCurrentPosition() {
        val guid = exoPlayer.currentMediaItem?.mediaId ?: return
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            prefs.savePosition(guid, 0L)
            return
        }
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration
        val toSave = if (dur > 0L && pos >= dur - 1_500L) 0L else pos
        prefs.savePosition(guid, toSave)
    }

    @OptIn(UnstableApi::class)
    private inner class PodcastForwardingPlayer(player: Player) : ForwardingPlayer(player) {
        override fun play() {
            if (playbackState == STATE_ENDED) {
                val idx = currentMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: 0
                seekTo(idx, 0L)
            }
            super.play()
        }

        override fun seekTo(positionMs: Long) {
            val clean = positionMs.coerceAtLeast(0L)
            currentMediaItem?.mediaId?.let { prefs.savePosition(it, clean) }
            super.seekTo(clean)
        }

        override fun seekToNext() {
            jumpToAdjacent(nextMediaItemIndex)
        }

        override fun seekToNextMediaItem() {
            jumpToAdjacent(nextMediaItemIndex)
        }

        override fun seekToPrevious() {
            val prevIdx = previousMediaItemIndex
            if (prevIdx != C.INDEX_UNSET) {
                jumpToAdjacent(prevIdx)
            } else {
                seekTo(0L)
            }
        }

        override fun seekToPreviousMediaItem() {
            jumpToAdjacent(previousMediaItemIndex)
        }

        private fun jumpToAdjacent(targetIndex: Int) {
            if (targetIndex == C.INDEX_UNSET || targetIndex !in 0 until mediaItemCount) return
            saveCurrentPosition()
            val nextGuid = getMediaItemAt(targetIndex).mediaId
            val savedPos = prefs.getPosition(nextGuid)
            seekTo(targetIndex, savedPos)
        }
    }

    @OptIn(UnstableApi::class)
    private class FallbackBitmapLoader(context: Context) : BitmapLoader {
        private val appContext = context.applicationContext
        private val delegate = DataSourceBitmapLoader(appContext)
        private val fallbackBitmap: Bitmap by lazy {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeResource(appContext.resources, R.raw.cover, opts)
        }

        override fun supportsMimeType(mimeType: String): Boolean = delegate.supportsMimeType(mimeType)

        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = delegate.decodeBitmap(data)

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
            return Futures.catching(
                delegate.loadBitmap(uri),
                Throwable::class.java,
                { fallbackBitmap },
                MoreExecutors.directExecutor()
            )
        }
    }
}
