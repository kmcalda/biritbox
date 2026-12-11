package com.biritbox.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.biritbox.tv.data.RoomRepository
import com.biritbox.tv.data.RoomService
import com.biritbox.tv.data.Song
import com.biritbox.tv.data.Guest
import com.biritbox.tv.media.InnerTubeYouTubeGateway
import com.biritbox.tv.media.PlaybackController
import com.biritbox.tv.media.PlaybackStatus
import com.biritbox.tv.server.BiritBoxServer
import com.biritbox.tv.server.HostControls
import com.biritbox.tv.util.NetworkAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KaraokeRuntime(context: Context) : HostControls {
    private val appContext = context.applicationContext

    val repository = RoomRepository(appContext)
    val gateway = InnerTubeYouTubeGateway()
    val roomService = RoomService(repository, gateway)
    val playback = PlaybackController(appContext, gateway)
    val server = BiritBoxServer(appContext.assets, roomService, this)

    @Volatile
    private var publicBaseUrlOverride: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** ExoPlayer and RoomService mutations must happen on the Android main thread. */
    private fun onMainSync(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
        latch.await(2, TimeUnit.SECONDS)
    }

    init {
        playback.onEnded = { handleTrackEnded() }
        playback.onError = { handleTrackError() }
    }

    fun start() {
        server.start()
    }

    fun lanIp(): String = NetworkAddress.lanIp()

    /**
     * Development-only override used when the APK runs in an emulator behind
     * NAT and a host-side proxy exposes the server to the LAN.
     */
    fun setPublicBaseUrlOverride(value: String?) {
        publicBaseUrlOverride = value
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    override fun joinUrl(): String {
        val base = publicBaseUrlOverride ?: "http://${lanIp()}:${server.port}"
        return "$base/join/${roomService.currentCode()}"
    }

    fun hostUrl(): String {
        val base = publicBaseUrlOverride ?: "http://${lanIp()}:${server.port}"
        return "$base/host"
    }

    fun hostPin(): String = roomService.currentHostPin()

    override fun playPause() {
        onMainSync {
            val current = roomService.currentSong()
            if (current != null && playback.currentVideoId() == current.videoId) {
                playback.togglePlayPause()
                return@onMainSync
            }

            val song = roomService.startNext() ?: roomService.currentSong() ?: return@onMainSync
            playback.load(song)
        }
    }

    override fun skip() {
        onMainSync {
            val next = roomService.finishCurrent()
            if (next != null) playback.load(next) else playback.stop()
        }
    }

    override fun stopCurrent() {
        onMainSync {
            roomService.stopCurrent()
            playback.stop()
        }
    }

    fun removeNowPlaying() {
        onMainSync {
            roomService.removeNowPlaying()
            playback.stop()
        }
    }

    override fun removeQueueItem(itemId: String) {
        onMainSync { roomService.hostRemove(itemId) }
    }

    override fun moveQueueItem(itemId: String, delta: Int) {
        onMainSync { roomService.hostMove(itemId, delta) }
    }

    override fun clearQueue() {
        onMainSync {
            roomService.hostClearQueue()
            playback.stop()
        }
    }

    override fun setQrVisible(visible: Boolean) {
        onMainSync { roomService.hostSetQrVisible(visible) }
    }

    override fun setJoinsLocked(locked: Boolean) {
        onMainSync { roomService.hostSetJoinsLocked(locked) }
    }

    override fun clearGuests() {
        onMainSync { roomService.hostClearGuests() }
    }

    override fun hostAddSong(videoId: String) {
        onMainSync { roomService.hostAddSong(videoId) }
    }

    override fun addGuestSong(guest: Guest, videoId: String) {
        onMainSync { roomService.addSong(guest, videoId) }
    }

    override fun autoPlayIfIdle() {
        onMainSync {
            val room = roomService.snapshot.value
            if (room.nowPlaying == null &&
                room.queue.isNotEmpty() &&
                playback.state.value.status == PlaybackStatus.IDLE
            ) {
                val song = roomService.startNext() ?: return@onMainSync
                playback.load(song)
            }
        }
    }

    fun shutdown() {
        server.stop()
        gateway.close()
        playback.release()
    }

    private fun handleTrackEnded() {
        val next = roomService.finishCurrent()
        if (next != null) playback.load(next) else playback.stop()
    }

    private fun handleTrackError() {
        // A dead/blocked video should not stall the party.
        val next = roomService.finishCurrent()
        if (next != null) playback.load(next) else playback.stop()
    }

    override fun playbackStatus(): PlaybackStatus = playback.state.value.status

    override fun playbackError(): String? = playback.state.value.error

    fun currentSong(): Song? = roomService.currentSong()
}
