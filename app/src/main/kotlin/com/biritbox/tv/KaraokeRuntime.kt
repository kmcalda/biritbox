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
import com.biritbox.tv.media.PlaybackProgress
import com.biritbox.tv.media.PlaybackStatus
import com.biritbox.tv.media.ScoreSounds
import com.biritbox.tv.server.BiritBoxServer
import com.biritbox.tv.server.HostControls
import com.biritbox.tv.update.UpdateManager
import com.biritbox.tv.update.UpdateState
import com.biritbox.tv.util.NetworkAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal const val NEXT_TITLE_SECONDS = 3

class KaraokeRuntime(context: Context) : HostControls {
    private val appContext = context.applicationContext

    val repository = RoomRepository(appContext)
    val gateway = InnerTubeYouTubeGateway()
    val roomService = RoomService(repository, gateway)
    val playback = PlaybackController(appContext, gateway)
    val sounds = ScoreSounds(appContext)
    val updates = UpdateManager(appContext)
    val server = BiritBoxServer(appContext.assets, roomService, this)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackStatuses = playback.state
        .map { it.status }
        .stateIn(scope, SharingStarted.Eagerly, playback.state.value.status)
    private val _hostUi = MutableStateFlow(HostUiState())
    val hostUi: StateFlow<HostUiState> = _hostUi.asStateFlow()
    private val _queueWake = MutableStateFlow(0)
    val queueWake: StateFlow<Int> = _queueWake.asStateFlow()
    private var scoreJob: Job? = null

    @Volatile
    private var countdownPaused = false

    @Volatile
    private var publicBaseUrlOverride: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** ExoPlayer and RoomService mutations must happen on the Android main thread. */
    private fun onMainSync(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }
        var failure: Throwable? = null
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                block()
            } catch (error: Throwable) {
                failure = error
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(2, TimeUnit.SECONDS)) {
            throw IllegalStateException("Timed out waiting for the main thread")
        }
        failure?.let { throw it }
    }

    init {
        playback.onEnded = { beginScore() }
        playback.onError = { handleTrackError() }
    }

    fun start() {
        updates.start()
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

    /** Development-only override for the update manifest URL. */
    fun setUpdateManifestUrlOverride(value: String?) {
        updates.setManifestUrlOverride(value)
    }

    override fun updateState(): UpdateState = updates.state.value

    override fun currentVersionCode(): Long = updates.currentVersionCode

    override fun currentVersionName(): String = updates.currentVersionName

    override fun checkForUpdates() {
        updates.check(force = true)
    }

    override fun installUpdate() {
        updates.downloadAndInstall()
    }

    fun checkUpdatesOnForeground() {
        updates.checkOnForeground()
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
            when (_hostUi.value.phase) {
                HostPhase.SCORE -> {
                    leaveScore()
                }

                HostPhase.NEXT -> {
                    startNextFromIntermission()
                }

                HostPhase.PLAYBACK -> {
                    val current = roomService.currentSong()
                    if (current != null && playback.currentVideoId() == current.videoId) {
                        playback.togglePlayPause()
                        return@onMainSync
                    }

                    if (current == null && beginIntro()) return@onMainSync
                    val song = roomService.startNext() ?: roomService.currentSong() ?: return@onMainSync
                    playback.load(song)
                }
            }
        }
    }

    override fun skip() {
        onMainSync {
            when (_hostUi.value.phase) {
                HostPhase.SCORE -> {
                    leaveScore()
                }

                HostPhase.NEXT -> {
                    startNextFromIntermission()
                }

                HostPhase.PLAYBACK -> {
                    roomService.clearCurrent()
                    playback.stop()
                    if (!beginIntro()) {
                        _hostUi.value = HostUiState()
                    }
                }
            }
        }
    }

    override fun stopCurrent() {
        onMainSync {
            scoreJob?.cancel()
            scoreJob = null
            sounds.stopScore()
            _hostUi.value = HostUiState()
            roomService.stopCurrent()
            playback.stop()
        }
    }

    fun removeNowPlaying() {
        onMainSync {
            scoreJob?.cancel()
            scoreJob = null
            sounds.stopScore()
            _hostUi.value = HostUiState()
            roomService.removeNowPlaying()
            playback.stop()
        }
    }

    override fun shuffleQueue() {
        onMainSync { roomService.hostShuffle() }
    }

    override fun removeQueueItem(itemId: String) {
        onMainSync { roomService.hostRemove(itemId) }
    }

    override fun clearQueue() {
        onMainSync { roomService.hostClearQueue() }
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
            if (_hostUi.value.phase != HostPhase.PLAYBACK) return@onMainSync
            val room = roomService.snapshot.value
            if (room.nowPlaying == null &&
                room.queue.isNotEmpty() &&
                playback.state.value.status == PlaybackStatus.IDLE
            ) {
                beginIntro()
            }
        }
    }

    override fun showQueuePanel() {
        onMainSync { _queueWake.value += 1 }
    }

    override fun setCountdownPaused(paused: Boolean) {
        countdownPaused = paused
    }

    override fun currentPhase(): String = _hostUi.value.phase.name

    override fun countdownSeconds(): Int = _hostUi.value.seconds

    override fun isCountdownPaused(): Boolean = countdownPaused

    fun shutdown() {
        scoreJob?.cancel()
        scope.cancel()
        server.stop()
        gateway.close()
        sounds.release()
        playback.release()
    }

    private fun beginIntro(): Boolean {
        if (_hostUi.value.phase != HostPhase.PLAYBACK) return false
        val room = roomService.snapshot.value
        if (room.nowPlaying != null || room.queue.isEmpty()) return false
        countdownPaused = false
        _hostUi.value = HostUiState(
            phase = HostPhase.NEXT,
            seconds = NEXT_SECONDS,
            maxSeconds = NEXT_SECONDS,
        )
        startCountdown()
        return true
    }

    private fun beginScore() {
        val finished = roomService.currentSong()
        if (finished == null) {
            _hostUi.value = HostUiState()
            playback.stop()
            return
        }
        roomService.clearCurrent()
        // Mostly generous scores with the occasional flop, so a bad run is
        // still funny instead of demoralising.
        val value = when (Random.nextInt(100)) {
            in 0..4 -> Random.nextInt(1, 40)
            in 5..19 -> Random.nextInt(40, 70)
            in 20..59 -> Random.nextInt(70, 86)
            else -> Random.nextInt(86, 101)
        }
        val pitch = (value + Random.nextInt(-3, 4)).coerceIn(1, 100)
        val timing = (value + Random.nextInt(-2, 3)).coerceIn(1, 100)
        val power = (value + Random.nextInt(-5, 2)).coerceIn(1, 100)
        val bonus = when {
            value >= 95 -> 3_000
            value >= 85 -> 2_500
            value >= 70 -> 1_500
            else -> 750
        }
        _hostUi.value = HostUiState(
            phase = HostPhase.SCORE,
            score = ScoreResult(
                title = finished.title,
                channel = finished.channel,
                addedBy = finished.addedBy,
                value = value,
                points = value * 1_000 + Random.nextInt(0, 1_000),
                pitch = pitch,
                timing = timing,
                power = power,
                bonus = bonus,
            ),
            seconds = SCORE_SECONDS,
            maxSeconds = SCORE_SECONDS,
        )
        sounds.playScore()
        startCountdown()
    }

    fun leaveScore() {
        scoreJob?.cancel()
        scoreJob = null
        sounds.stopScore()
        countdownPaused = false
        if (roomService.snapshot.value.queue.isEmpty()) {
            _hostUi.value = HostUiState()
            roomService.clearCurrent()
            playback.stop()
            return
        }
        _hostUi.value = HostUiState(
            phase = HostPhase.NEXT,
            seconds = NEXT_SECONDS,
            maxSeconds = NEXT_SECONDS,
        )
        startCountdown()
    }

    fun startNextFromIntermission() {
        scoreJob?.cancel()
        scoreJob = null
        sounds.stopScore()
        countdownPaused = false
        val next = roomService.startNext()
        _hostUi.value = HostUiState()
        if (next != null) {
            sounds.playGo()
            playback.load(next)
        } else {
            playback.stop()
        }
    }

    private fun startCountdown() {
        scoreJob?.cancel()
        scoreJob = scope.launch {
            while (true) {
                delay(1_000)
                val ui = _hostUi.value
                if (ui.phase != HostPhase.SCORE && ui.phase != HostPhase.NEXT) return@launch
                if (countdownPaused) continue
                if (ui.seconds <= 1) {
                    if (ui.phase == HostPhase.SCORE) leaveScore() else startNextFromIntermission()
                    return@launch
                }
                if (ui.phase == HostPhase.NEXT) sounds.playTick()
                _hostUi.value = ui.copy(seconds = ui.seconds - 1)
            }
        }
    }

    private fun handleTrackError() {
        // A dead/blocked video should not stall the party.
        val next = roomService.finishCurrent()
        if (next != null) playback.load(next) else playback.stop()
    }

    override fun playbackStatus(): PlaybackStatus = playback.state.value.status

    override fun playbackStatusFlow(): StateFlow<PlaybackStatus> = playbackStatuses

    override fun playbackProgress(): PlaybackProgress = playback.progress.value

    override fun playbackProgressFlow(): StateFlow<PlaybackProgress> = playback.progress

    override fun playbackError(): String? = playback.state.value.error

    fun currentSong(): Song? = roomService.currentSong()

    private companion object {
        const val SCORE_SECONDS = 5
        // A 10-to-1 countdown, then the scrolling title stage.
        const val NEXT_SECONDS = 10 + NEXT_TITLE_SECONDS
    }
}
