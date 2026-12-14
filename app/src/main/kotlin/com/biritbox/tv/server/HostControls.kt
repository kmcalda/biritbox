package com.biritbox.tv.server

import com.biritbox.tv.data.Guest
import com.biritbox.tv.media.PlaybackProgress
import com.biritbox.tv.media.PlaybackStatus
import com.biritbox.tv.update.UpdateState
import kotlinx.coroutines.flow.StateFlow

/**
 * Host actions the web dashboard can trigger. Implemented by [com.biritbox.tv.KaraokeRuntime]
 * so the browser host panel and the TV remote use the same playback and room service.
 */
interface HostControls {
    fun playPause()
    fun skip()
    fun stopCurrent()
    fun clearQueue()
    fun shuffleQueue()
    fun removeQueueItem(itemId: String)
    fun setQrVisible(visible: Boolean)
    fun setJoinsLocked(locked: Boolean)
    fun clearGuests()
    fun hostAddSong(videoId: String)
    fun addGuestSong(guest: Guest, videoId: String)
    fun autoPlayIfIdle()
    fun showQueuePanel()
    fun setCountdownPaused(paused: Boolean)
    fun currentPhase(): String
    fun countdownSeconds(): Int
    fun isCountdownPaused(): Boolean
    fun playbackStatus(): PlaybackStatus
    fun playbackStatusFlow(): StateFlow<PlaybackStatus>
    fun playbackProgress(): PlaybackProgress
    fun playbackProgressFlow(): StateFlow<PlaybackProgress>
    fun playbackError(): String?
    fun joinUrl(): String
    fun updateState(): UpdateState
    fun currentVersionCode(): Long
    fun currentVersionName(): String
    fun checkForUpdates()
    fun installUpdate()
}
