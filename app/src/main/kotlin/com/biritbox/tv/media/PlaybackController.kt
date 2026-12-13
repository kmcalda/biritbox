package com.biritbox.tv.media

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.biritbox.tv.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PlaybackStatus {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class PlaybackUiState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val title: String? = null,
    val error: String? = null,
    val retryAttempt: Int = 0,
    val retryMax: Int = 0,
)

data class PlaybackNotice(
    val message: String,
    val id: Long = System.nanoTime(),
)

data class PlaybackProgress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackController(
    context: Context,
    private val gateway: YouTubeGateway,
) {
    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true,
        )
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _notice = MutableStateFlow<PlaybackNotice?>(null)
    val notice: StateFlow<PlaybackNotice?> = _notice.asStateFlow()

    var onEnded: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private var currentVideoId: String? = null
    private var loadGeneration = 0
    private var lastSong: Song? = null
    private var retryCount = 0
    private var retryScheduled = false

    init {
        scope.launch {
            while (true) {
                delay(500)
                val duration = player.duration.takeIf { it > 0 } ?: 0L
                _progress.value = PlaybackProgress(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = duration,
                )
            }
        }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_IDLE -> Unit

                    Player.STATE_ENDED -> {
                        _state.value = _state.value.copy(status = PlaybackStatus.IDLE)
                        onEnded?.invoke()
                    }

                    Player.STATE_READY -> {
                        _state.value = _state.value.copy(
                            status = if (player.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED,
                            error = null,
                        )
                    }

                    Player.STATE_BUFFERING -> {
                        if (_state.value.status == PlaybackStatus.IDLE) {
                            _state.value = _state.value.copy(status = PlaybackStatus.LOADING)
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val current = _state.value.status
                if (current == PlaybackStatus.LOADING || current == PlaybackStatus.ERROR) return
                _state.value = _state.value.copy(
                    status = if (isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED,
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                val message = error.message ?: "Playback failed"
                val song = lastSong ?: return
                if (retryScheduled) return
                retryOrFail(song, loadGeneration, message)
            }
        })
    }

    fun load(song: Song) {
        val generation = ++loadGeneration
        currentVideoId = song.videoId
        lastSong = song
        retryCount = 0
        retryScheduled = false
        _state.value = PlaybackUiState(
            status = PlaybackStatus.LOADING,
            title = song.title,
        )
        resolveAndPlay(song, generation)
    }

    private fun resolveAndPlay(song: Song, generation: Int) {
        scope.launch {
            val stream = runCatching {
                withContext(Dispatchers.IO) { gateway.extract(song.videoId) }
            }.getOrElse { error ->
                if (generation == loadGeneration) {
                    retryOrFail(song, generation, error.message ?: "Could not resolve video")
                }
                return@launch
            }

            if (generation != loadGeneration) return@launch

            runCatching {
                val mediaSource = buildMediaSource(stream)
                player.stop()
                player.setMediaSource(mediaSource)
                player.prepare()
                player.playWhenReady = true
            }.onFailure { error ->
                if (generation == loadGeneration) {
                    retryOrFail(song, generation, error.message ?: "Could not start playback")
                }
            }
        }
    }

    /**
     * Re-resolves and retries the same song a few times before giving up. A
     * failed URL is often transient, and a fresh extraction usually fixes it.
     */
    private fun retryOrFail(song: Song, generation: Int, message: String) {
        if (generation != loadGeneration) return

        if (retryCount < MAX_RETRIES) {
            retryCount++
            retryScheduled = true
            android.util.Log.w(
                "BiritBox",
                "Playback failed for ${song.videoId} (retry $retryCount/$MAX_RETRIES): $message",
            )
            _state.value = _state.value.copy(
                status = PlaybackStatus.LOADING,
                title = song.title,
                error = message,
                retryAttempt = retryCount,
                retryMax = MAX_RETRIES,
            )
            scope.launch {
                delay(RETRY_DELAY_MS)
                if (generation != loadGeneration) return@launch
                retryScheduled = false
                resolveAndPlay(song, generation)
            }
        } else {
            retryScheduled = false
            android.util.Log.w(
                "BiritBox",
                "Playback failed for ${song.videoId} after $MAX_RETRIES retries, skipping: $message",
            )
            _state.value = PlaybackUiState(
                status = PlaybackStatus.ERROR,
                title = song.title,
                error = message,
                retryAttempt = MAX_RETRIES,
                retryMax = MAX_RETRIES,
            )
            val shortTitle = song.title.take(60)
            _notice.value = PlaybackNotice(
                "Skipped “$shortTitle” — playback failed $MAX_RETRIES times.",
            )
            onError?.invoke(message)
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
            _state.value = _state.value.copy(status = PlaybackStatus.PAUSED)
        } else {
            if (player.playbackState == Player.STATE_IDLE) return
            player.play()
            _state.value = _state.value.copy(status = PlaybackStatus.PLAYING)
        }
    }

    fun pause() {
        player.pause()
        if (_state.value.status == PlaybackStatus.PLAYING) {
            _state.value = _state.value.copy(status = PlaybackStatus.PAUSED)
        }
    }

    fun stop() {
        loadGeneration++
        currentVideoId = null
        lastSong = null
        retryCount = 0
        retryScheduled = false
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackUiState()
    }

    fun isLoaded(videoId: String): Boolean = currentVideoId == videoId && player.mediaItemCount > 0

    fun currentVideoId(): String? = currentVideoId

    fun release() {
        scope.cancel()
        player.release()
    }

    private fun buildMediaSource(stream: ResolvedStream): MediaSource {
        val videoUrl = stream.videoUrl.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("No video stream was extracted")
        val audioUrl = stream.audioUrl?.takeIf { it.isNotBlank() }

        val headers = stream.headers
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)

        val videoSource = createSource(
            url = videoUrl,
            mimeType = stream.videoMimeType,
            factory = dataSourceFactory,
        )

        if (audioUrl == null || audioUrl == videoUrl) return videoSource

        val audioSource = createSource(
            url = audioUrl,
            mimeType = stream.audioMimeType,
            factory = dataSourceFactory,
        )

        return MergingMediaSource(videoSource, audioSource)
    }

    private fun createSource(
        url: String,
        mimeType: String?,
        factory: DefaultHttpDataSource.Factory,
    ): MediaSource {
        val mediaItem = MediaItem.fromUri(url)
        return if (isHls(url, mimeType)) {
            HlsMediaSource.Factory(factory).createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem)
        }
    }

    private fun isHls(url: String, mimeType: String?): Boolean =
        url.contains(".m3u8", ignoreCase = true) ||
            mimeType?.contains("mpegurl", ignoreCase = true) == true

    private companion object {
        const val MAX_RETRIES = 3
        const val RETRY_DELAY_MS = 1_000L
    }
}
