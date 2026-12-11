package com.biritbox.tv

import android.content.Context
import com.biritbox.tv.data.RoomRepository
import com.biritbox.tv.data.RoomService
import com.biritbox.tv.data.Song
import com.biritbox.tv.media.InnerTubeYouTubeGateway
import com.biritbox.tv.media.PlaybackController
import com.biritbox.tv.media.PlaybackStatus
import com.biritbox.tv.server.BiritBoxServer
import com.biritbox.tv.util.NetworkAddress

class KaraokeRuntime(context: Context) {
    private val appContext = context.applicationContext

    val repository = RoomRepository(appContext)
    val gateway = InnerTubeYouTubeGateway()
    val roomService = RoomService(repository, gateway)
    val playback = PlaybackController(appContext, gateway)
    val server = BiritBoxServer(appContext.assets, roomService)

    @Volatile
    private var publicBaseUrlOverride: String? = null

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

    fun joinUrl(): String {
        val base = publicBaseUrlOverride ?: "http://${lanIp()}:${server.port}"
        return "$base/join/${roomService.currentCode()}"
    }

    fun playPause() {
        val current = roomService.currentSong()
        if (current != null && playback.currentVideoId() == current.videoId) {
            playback.togglePlayPause()
            return
        }

        val song = roomService.startNext() ?: roomService.currentSong() ?: return
        playback.load(song)
    }

    fun skip() {
        val next = roomService.finishCurrent()
        if (next != null) playback.load(next) else playback.stop()
    }

    fun stopCurrent() {
        roomService.stopCurrent()
        playback.stop()
    }

    fun removeNowPlaying() {
        roomService.removeNowPlaying()
        playback.stop()
    }

    fun removeQueueItem(itemId: String) {
        roomService.hostRemove(itemId)
    }

    fun moveQueueItem(itemId: String, delta: Int) {
        roomService.hostMove(itemId, delta)
    }

    fun clearQueue() {
        roomService.hostClearQueue()
        playback.stop()
    }

    fun setQrVisible(visible: Boolean) {
        roomService.hostSetQrVisible(visible)
    }

    fun setJoinsLocked(locked: Boolean) {
        roomService.hostSetJoinsLocked(locked)
    }

    fun clearGuests() {
        roomService.hostClearGuests()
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

    fun playbackStatus(): PlaybackStatus = playback.state.value.status

    fun currentSong(): Song? = roomService.currentSong()
}
