package com.biritbox.tv.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.biritbox.tv.HostPhase
import com.biritbox.tv.KaraokeRuntime
import com.biritbox.tv.R
import com.biritbox.tv.ScoreResult
import com.biritbox.tv.data.QueueItem
import com.biritbox.tv.data.RoomSnapshot
import com.biritbox.tv.media.PlaybackProgress
import com.biritbox.tv.media.PlaybackStatus
import com.biritbox.tv.media.PlaybackUiState
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF07050E)
private val Panel = Color(0xFF171022)
private val PanelLight = Color(0xFF21162F)
private val Pink = Color(0xFFFF4F9A)
private val PinkSoft = Color(0xFFFF8CC1)
private val Violet = Color(0xFF8B5CF6)
private val Lilac = Color(0xFFC9B8FF)
private val Muted = Color(0xFFC9BFD6)
private val Gold = Color(0xFFFFD479)
private val Danger = Color(0xFFFF6B6B)
private val Mint = Color(0xFF4DE1C1)

private val thumbnailCache = LruCache<String, Bitmap>(24)

private suspend fun loadThumbnail(url: String): Bitmap? {
    if (url.isBlank()) return null
    thumbnailCache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 4_000
            connection.readTimeout = 4_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "BiritBox/1.0")
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.also { thumbnailCache.put(url, it) }
    }
}

private data class ToastData(val item: QueueItem, val message: String)

private enum class TransportIcon {
    QUEUE,
    PLAY,
    PAUSE,
    NEXT,
    STOP,
}

private data class FloatingNote(
    val glyph: String,
    val x: Float,
    val phase: Float,
    val size: Int,
    val color: Color,
)

private data class ConfettiPiece(
    val x: Float,
    val phase: Float,
    val speed: Float,
    val size: Float,
    val color: Color,
    val spin: Float,
    val drift: Float,
)

@Composable
fun HostScreen(runtime: KaraokeRuntime) {
    val room by runtime.roomService.snapshot.collectAsState()
    val playback by runtime.playback.state.collectAsState()
    val progress by runtime.playback.progress.collectAsState()
    val hostUi by runtime.hostUi.collectAsState()
    val queueWake by runtime.queueWake.collectAsState()

    var joinUrl by remember { mutableStateOf(runtime.joinUrl()) }
    var hostUrl by remember { mutableStateOf(runtime.hostUrl()) }
    var queueOpen by remember { mutableStateOf(false) }
    var hudIdle by remember { mutableStateOf(true) }
    var manualUpNext by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var qrDialog by remember { mutableStateOf(false) }
    var hostDialog by remember { mutableStateOf(false) }
    var clearArmed by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<ToastData?>(null) }
    var previousQueueIds by remember { mutableStateOf<Set<String>?>(null) }

    val qr = remember(joinUrl) { runCatching { qrBitmap(joinUrl, 560) }.getOrNull() }
    val isIdle = hostUi.phase == HostPhase.PLAYBACK &&
        playback.status == PlaybackStatus.IDLE &&
        room.nowPlaying == null
    val current = room.nowPlaying
    val queue = room.queue
    val durationMs = progress.durationMs.takeIf { it > 0 }
        ?: (current?.durationSeconds?.toLong()?.times(1_000) ?: 0L)
    val remainingMs = (durationMs - progress.positionMs).coerceAtLeast(0L)
    val nearEnd = hostUi.phase == HostPhase.PLAYBACK &&
        queue.isNotEmpty() &&
        !queueOpen &&
        (playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.PAUSED) &&
        durationMs > 0 &&
        remainingMs <= 15_000
    val showUpNextPanel = (nearEnd || manualUpNext) &&
        hostUi.phase == HostPhase.PLAYBACK &&
        !queueOpen &&
        queue.isNotEmpty()

    val playFocus = remember { FocusRequester() }
    val hiddenHudFocus = remember { FocusRequester() }
    val queueButtonFocus = remember { FocusRequester() }
    val idlePlayFocus = remember { FocusRequester() }
    val idleQueueFocus = remember { FocusRequester() }
    val scoreContinueFocus = remember { FocusRequester() }
    val nextStartFocus = remember { FocusRequester() }
    val queueCloseFocus = remember { FocusRequester() }

    BackHandler(enabled = queueOpen) {
        queueOpen = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            joinUrl = runtime.joinUrl()
            hostUrl = runtime.hostUrl()
        }
    }

    LaunchedEffect(room.queue) {
        val ids = room.queue.map { it.id }.toSet()
        val previous = previousQueueIds
        if (previous != null) {
            val added = room.queue.firstOrNull { it.id !in previous }
            if (added != null) {
                toast = ToastData(added, "${added.addedBy} added ${added.title}")
            }
        }
        previousQueueIds = ids
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2_800)
            toast = null
        }
    }

    // The playback HUD starts hidden on every new song and only appears after a
    // tap or key press. It then hides itself again.
    LaunchedEffect(current?.id) {
        if (current != null) {
            hudIdle = true
            manualUpNext = false
            interaction = 0
        }
    }

    LaunchedEffect(interaction) {
        if (interaction == 0) return@LaunchedEffect
        hudIdle = false
        delay(4_000)
        hudIdle = true
    }

    LaunchedEffect(queueWake) {
        if (queueWake > 0 &&
            hostUi.phase == HostPhase.PLAYBACK &&
            !isIdle &&
            !queueOpen &&
            room.queue.isNotEmpty()
        ) {
            manualUpNext = true
            delay(8_000)
            manualUpNext = false
        }
    }

    LaunchedEffect(hostUi.phase, isIdle, queueOpen) {
        delay(80)
        when {
            queueOpen -> queueCloseFocus.requestFocus()
            hostUi.phase == HostPhase.SCORE -> scoreContinueFocus.requestFocus()
            hostUi.phase == HostPhase.NEXT -> nextStartFocus.requestFocus()
            isIdle -> if (room.queue.isNotEmpty()) idlePlayFocus.requestFocus()
            !hudIdle -> playFocus.requestFocus()
        }
    }

    LaunchedEffect(queueOpen) {
        runtime.setCountdownPaused(queueOpen)
        if (!queueOpen && hostUi.phase == HostPhase.PLAYBACK && !isIdle && !hudIdle) {
            delay(60)
            playFocus.requestFocus()
        }
    }

    LaunchedEffect(hudIdle, queueOpen, isIdle, hostUi.phase, playback.status) {
        delay(60)
        if (hostUi.phase != HostPhase.PLAYBACK || isIdle || queueOpen) return@LaunchedEffect
        if (hudIdle) {
            hiddenHudFocus.requestFocus()
        } else {
            playFocus.requestFocus()
        }
    }

    LaunchedEffect(clearArmed) {
        if (clearArmed) {
            delay(3_000)
            clearArmed = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    interaction += 1
                    if (hudIdle) {
                        hudIdle = false
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            },
    ) {
        val queueWidth = (maxWidth * 0.30f).coerceIn(360.dp, 560.dp)
        val upNextWidth = (maxWidth * 0.34f).coerceIn(380.dp, 520.dp)
        val videoWidth by animateDpAsState(
            targetValue = when {
                queueOpen -> maxWidth - queueWidth
                showUpNextPanel -> maxWidth - upNextWidth
                else -> maxWidth
            },
            animationSpec = tween(500),
            label = "video-width",
        )

        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .width(videoWidth)
                    .fillMaxHeight(),
            ) {
                VideoStage(
                    runtime = runtime,
                    room = room,
                    playback = playback,
                    progress = progress,
                    hostUi = hostUi,
                    isIdle = isIdle,
                    current = current,
                    queue = queue,
                    qr = qr,
                    joinUrl = joinUrl,
                    hostUrl = hostUrl,
                    hostPin = runtime.hostPin(),
                    hudIdle = hudIdle,
                    toast = toast,
                    queueOpen = queueOpen,
                    playFocus = playFocus,
                    queueButtonFocus = queueButtonFocus,
                    idlePlayFocus = idlePlayFocus,
                    idleQueueFocus = idleQueueFocus,
                    scoreContinueFocus = scoreContinueFocus,
                    nextStartFocus = nextStartFocus,
                    onQueue = { queueOpen = true },
                    onQr = { qrDialog = true },
                    onHost = { hostDialog = true },
                    onLock = { runtime.setJoinsLocked(!room.settings.joinsLocked) },
                    onShowQr = { runtime.setQrVisible(true) },
                )
            }

            if (hudIdle && hostUi.phase == HostPhase.PLAYBACK && !isIdle && !queueOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(hiddenHudFocus)
                        .focusable()
                        .pointerInput(Unit) {
                            detectTapGestures {
                                interaction += 1
                                hudIdle = false
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                interaction += 1
                                hudIdle = false
                                true
                            } else {
                                false
                            }
                        },
                )
            }

            AnimatedVisibility(
                visible = queueOpen,
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                QueuePanel(
                    room = room,
                    qr = qr,
                    joinUrl = joinUrl,
                    hostUrl = hostUrl,
                    hostPin = runtime.hostPin(),
                    clearArmed = clearArmed,
                    onClear = {
                        if (clearArmed) {
                            clearArmed = false
                            runtime.clearQueue()
                        } else {
                            clearArmed = true
                        }
                    },
                    onRemove = { runtime.removeQueueItem(it) },
                    onClose = { queueOpen = false },
                    closeFocus = queueCloseFocus,
                    modifier = Modifier
                        .width(queueWidth)
                        .fillMaxHeight(),
                )
            }

            AnimatedVisibility(
                visible = showUpNextPanel,
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                UpNextSidePanel(
                    room = room,
                    remainingMs = remainingMs,
                    paused = playback.status != PlaybackStatus.PLAYING,
                    modifier = Modifier
                        .width(upNextWidth)
                        .fillMaxHeight(),
                )
            }

            if (qrDialog) {
                QrDialog(
                    room = room,
                    qr = qr,
                    joinUrl = joinUrl,
                    onClose = { qrDialog = false },
                    onShowQr = {
                        runtime.setQrVisible(true)
                        qrDialog = false
                    },
                    onHostInfo = {
                        qrDialog = false
                        hostDialog = true
                    },
                )
            }

            if (hostDialog) {
                HostInfoDialog(
                    room = room,
                    hostUrl = hostUrl,
                    hostPin = runtime.hostPin(),
                    onClose = { hostDialog = false },
                )
            }
        }
    }
}

@Composable
private fun VideoStage(
    runtime: KaraokeRuntime,
    room: RoomSnapshot,
    playback: PlaybackUiState,
    progress: PlaybackProgress,
    hostUi: com.biritbox.tv.HostUiState,
    isIdle: Boolean,
    current: QueueItem?,
    queue: List<QueueItem>,
    qr: Bitmap?,
    joinUrl: String,
    hostUrl: String,
    hostPin: String,
    hudIdle: Boolean,
    toast: ToastData?,
    queueOpen: Boolean,
    playFocus: FocusRequester,
    queueButtonFocus: FocusRequester,
    idlePlayFocus: FocusRequester,
    idleQueueFocus: FocusRequester,
    scoreContinueFocus: FocusRequester,
    nextStartFocus: FocusRequester,
    onQueue: () -> Unit,
    onQr: () -> Unit,
    onHost: () -> Unit,
    onLock: () -> Unit,
    onShowQr: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0B0712), Bg, Color(0xFF05030A)),
                ),
            ),
    ) {
        when {
            isIdle -> {
                IdleScreen(
                    room = room,
                    qr = qr,
                    joinUrl = joinUrl,
                    hostUrl = hostUrl,
                    hostPin = hostPin,
                    onPlayNext = { runtime.playPause() },
                    onQueue = onQueue,
                    onShowQr = onShowQr,
                    onHostInfo = onHost,
                    queueOpen = queueOpen,
                    playFocus = idlePlayFocus,
                    queueFocus = idleQueueFocus,
                )
            }

            hostUi.phase == HostPhase.SCORE -> {
                ScorePage(
                    score = hostUi.score,
                    room = room,
                    onContinue = { runtime.leaveScore() },
                    onQueue = onQueue,
                    continueFocus = scoreContinueFocus,
                )
            }

            hostUi.phase == HostPhase.NEXT -> {
                NextPage(
                    next = queue.firstOrNull(),
                    seconds = hostUi.seconds,
                    maxSeconds = hostUi.maxSeconds,
                    onStart = { runtime.startNextFromIntermission() },
                    onQueue = onQueue,
                    startFocus = nextStartFocus,
                )
            }

            else -> {
                if (current != null) {
                    AndroidView(
                        factory = { context ->
                            PlayerView(context).apply {
                                player = runtime.playback.player
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                setBackgroundColor(android.graphics.Color.BLACK)
                                isFocusable = false
                                isFocusableInTouchMode = false
                                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            }
                        },
                        update = { view -> view.player = runtime.playback.player },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                AnimatedVisibility(
                    visible = !hudIdle,
                    enter = fadeIn(tween(350)) + scaleIn(initialScale = 0.99f),
                    exit = fadeOut(tween(350)),
                ) {
                    PlayingHud(
                        room = room,
                        playback = playback,
                        progress = progress,
                        queueOpen = queueOpen,
                        onQueue = onQueue,
                        onPlayPause = { runtime.playPause() },
                        onSkip = { runtime.skip() },
                        onStop = { runtime.stopCurrent() },
                        onQr = onQr,
                        onLock = onLock,
                        onHost = onHost,
                        playFocus = playFocus,
                        queueFocus = queueButtonFocus,
                    )
                }

            }
        }

        if (!isIdle &&
            hostUi.phase != HostPhase.SCORE &&
            (hudIdle || hostUi.phase == HostPhase.NEXT)
        ) {
            BrandLogo(
                width = 150.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 64.dp, top = 28.dp),
            )
        }

        if (hostUi.phase == HostPhase.PLAYBACK) {
            toast?.let { data ->
                ToastCard(
                    data = data,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 32.dp, top = 18.dp),
                )
            }
        }
    }
}

@Composable
private fun BrandMark(modifier: Modifier = Modifier, size: Int = 26) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((size * 0.22f).dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher),
            contentDescription = null,
            modifier = Modifier
                .size((size * 1.05f).dp)
                .clip(RoundedCornerShape((size * 0.26f).dp)),
        )
        Text(
            text = "Birit",
            color = Color.White,
            fontSize = size.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1).sp,
        )
        Text(
            text = "Box",
            color = Pink,
            fontSize = size.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1).sp,
        )
    }
}

@Composable
private fun BrandLogo(width: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.brand_logo),
        contentDescription = "BiritBox",
        modifier = modifier
            .width(width)
            .aspectRatio(16f / 9f),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun IdleScreen(
    room: RoomSnapshot,
    qr: Bitmap?,
    joinUrl: String,
    hostUrl: String,
    hostPin: String,
    onPlayNext: () -> Unit,
    onQueue: () -> Unit,
    onShowQr: () -> Unit,
    onHostInfo: () -> Unit,
    queueOpen: Boolean,
    playFocus: FocusRequester,
    queueFocus: FocusRequester,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        IdleBackground()
        val compact = maxWidth < 900.dp
        val landscape = maxWidth > maxHeight
        val headline = when {
            room.settings.joinsLocked -> "Joins are locked"
            room.queue.isEmpty() -> "Waiting for the first singer"
            else -> "Waiting for the next singer"
        }
        if (landscape) {
            val short = maxHeight < 520.dp
            val qrSize = (maxHeight * 0.52f).coerceIn(170.dp, 300.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 48.dp, vertical = if (short) 14.dp else 20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (short) 20.dp else 28.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        BrandLogo(width = if (short) 170.dp else 210.dp)
                        Spacer(Modifier.height(if (short) 8.dp else 12.dp))
                        Text(
                            text = headline,
                            color = Color.White,
                            fontSize = if (short) 30.sp else 34.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "ROOM CODE",
                            color = Muted,
                            fontSize = if (short) 9.sp else 10.sp,
                            letterSpacing = 2.sp,
                        )
                        Text(
                            text = room.code,
                            color = PinkSoft,
                            fontSize = if (short) 46.sp else 58.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = if (short) 6.sp else 8.sp,
                        )
                        if (room.queue.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("UP NEXT", color = Pink, fontSize = if (short) 9.sp else 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                room.queue.take(if (short) 2 else 3).forEach { item ->
                                    SingerChip(item.addedBy)
                                }
                                if (room.queue.size > if (short) 2 else 3) {
                                    Text(
                                        "+${room.queue.size - if (short) 2 else 3}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = when {
                                room.settings.joinsLocked -> "Ask the host to unlock the room."
                                room.queue.isEmpty() -> "Add a song from your phone to get started."
                                else -> "The queue is ready. Press Play next when you want to start."
                            },
                            color = Muted,
                            fontSize = if (short) 12.sp else 13.sp,
                        )
                        Spacer(Modifier.height(if (short) 8.dp else 12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (room.queue.isNotEmpty()) {
                                TvPill(
                                    text = "Play next",
                                    primary = true,
                                    focusRequester = playFocus,
                                    onClick = onPlayNext,
                                )
                                TvPill(
                                    text = "Queue",
                                    focusRequester = queueFocus,
                                    onClick = onQueue,
                                )
                            }
                            if (!room.settings.qrVisible) {
                                TvPill(text = "Show QR", onClick = onShowQr)
                            }
                        }
                    }

                    if (!queueOpen) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            IdleQr(
                                qr = qr,
                                visible = room.settings.qrVisible,
                                size = qrSize,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (room.settings.qrVisible) "SCAN TO JOIN" else "QR HIDDEN",
                                color = Muted,
                                fontSize = 10.sp,
                                letterSpacing = 3.sp,
                            )
                        }
                    }
                }

                if (!queueOpen) {
                    IdleFooter(
                        room = room,
                        hostUrl = hostUrl,
                        hostPin = hostPin,
                        onHostInfo = onHostInfo,
                        centered = false,
                    )
                }
            }
        } else {
            val qrSize = if (compact) 210.dp else 300.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compact) 28.dp else 64.dp, vertical = if (compact) 24.dp else 38.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    BrandLogo(width = if (compact) 200.dp else 260.dp)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Equalizer()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = headline,
                        color = Color.White,
                        fontSize = if (compact) 30.sp else 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                    if (!queueOpen) {
                        Spacer(Modifier.height(12.dp))
                        IdleQr(
                            qr = qr,
                            visible = room.settings.qrVisible,
                            size = qrSize,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "OR ENTER THE ROOM CODE",
                        color = Muted,
                        fontSize = 12.sp,
                        letterSpacing = 2.sp,
                    )
                    Text(
                        text = room.code,
                        color = PinkSoft,
                        fontSize = if (compact) 48.sp else 74.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 10.sp,
                    )

                    if (room.queue.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("UP NEXT", color = Pink, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            room.queue.take(4).forEach { item ->
                                SingerChip(item.addedBy)
                            }
                            if (room.queue.size > 4) {
                                Text("+${room.queue.size - 4}", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            room.settings.joinsLocked -> "Ask the host to unlock the room."
                            room.queue.isEmpty() -> "Add a song from your phone to get started."
                            else -> "The queue is ready. Press Play next when you want to start."
                        },
                        color = Muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (room.queue.isNotEmpty()) {
                            TvPill(
                                text = "Play next",
                                primary = true,
                                focusRequester = playFocus,
                                onClick = onPlayNext,
                            )
                            TvPill(
                                text = "Queue",
                                focusRequester = queueFocus,
                                onClick = onQueue,
                            )
                        }
                        if (!room.settings.qrVisible) {
                            TvPill(text = "Show QR", onClick = onShowQr)
                        }
                    }
                }

                if (!queueOpen) {
                    IdleFooter(
                        room = room,
                        hostUrl = hostUrl,
                        hostPin = hostPin,
                        onHostInfo = onHostInfo,
                        centered = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun IdleQr(
    qr: Bitmap?,
    visible: Boolean,
    size: Dp,
) {
    if (visible && qr != null) {
        val pulse = rememberInfiniteTransition(label = "qr-pulse")
        val alpha by pulse.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.7f,
            animationSpec = infiniteRepeatable(
                tween(1_800, easing = FastOutSlowInEasing),
                RepeatMode.Reverse,
            ),
            label = "qr-alpha",
        )
        Box(
            modifier = Modifier
                .size(size + 20.dp)
                .border(2.dp, Pink.copy(alpha = alpha), RoundedCornerShape(30.dp))
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White)
                    .padding(12.dp),
            ) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = "Scan to join",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("QR hidden", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Show it from the host panel or the button below.",
                    color = Muted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun IdleFooter(
    room: RoomSnapshot,
    hostUrl: String,
    hostPin: String,
    onHostInfo: () -> Unit,
    centered: Boolean,
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("HOST PANEL", color = Pink, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(hostUrl, color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp)
            Text("PIN $hostPin", color = PinkSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                "${room.guestCount} / ${room.maxGuests} guests",
                color = Muted,
                fontSize = 12.sp,
            )
            TvPill(text = "Details", onClick = onHostInfo)
        }
        Text(
            text = "Pick a karaoke track · 4 songs each · 2 per turn",
            color = Color.White.copy(alpha = 0.35f),
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun IdleBackground() {
    val transition = rememberInfiniteTransition(label = "idle-background")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(15_000, easing = LinearEasing),
            RepeatMode.Reverse,
        ),
        label = "drift",
    )
    val driftTwo by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(21_000, easing = LinearEasing),
            RepeatMode.Reverse,
        ),
        label = "drift-two",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(4_500, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val rise by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(18_000, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "rise",
    )

    val notes = listOf(
        FloatingNote("♪", 0.12f, 0.04f, 30, PinkSoft),
        FloatingNote("♫", 0.34f, 0.3f, 26, Lilac),
        FloatingNote("♩", 0.58f, 0.56f, 24, PinkSoft),
        FloatingNote("♬", 0.78f, 0.14f, 32, Lilac),
        FloatingNote("♪", 0.9f, 0.72f, 22, Pink),
        FloatingNote("♫", 0.47f, 0.86f, 20, PinkSoft),
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF0C0716), Bg, Color(0xFF05030A)),
            ),
        )

        val width = size.width
        val height = size.height
        val shortest = size.minDimension

        val pinkCenter = Offset(
            width * (0.08f + 0.14f * drift),
            height * (0.86f - 0.16f * driftTwo),
        )
        val pinkRadius = shortest * 0.62f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Pink.copy(alpha = 0.30f * breathe),
                    Pink.copy(alpha = 0.08f),
                    Color.Transparent,
                ),
                center = pinkCenter,
                radius = pinkRadius,
            ),
            radius = pinkRadius,
            center = pinkCenter,
        )

        val violetCenter = Offset(
            width * (0.92f - 0.16f * driftTwo),
            height * (0.1f + 0.18f * drift),
        )
        val violetRadius = shortest * 0.68f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Violet.copy(alpha = 0.24f * breathe),
                    Violet.copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = violetCenter,
                radius = violetRadius,
            ),
            radius = violetRadius,
            center = violetCenter,
        )

        val lilacCenter = Offset(
            width * (0.66f + 0.1f * drift),
            height * (0.52f + 0.1f * driftTwo),
        )
        val lilacRadius = shortest * 0.42f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Lilac.copy(alpha = 0.1f * breathe),
                    Color.Transparent,
                ),
                center = lilacCenter,
                radius = lilacRadius,
            ),
            radius = lilacRadius,
            center = lilacCenter,
        )

        repeat(18) { index ->
            val x = (((index * 37) % 100) / 100f) * width
            val phase = ((index * 17) % 100) / 100f
            val progress = (rise + phase) % 1f
            val y = height * (1.04f - progress * 1.08f)
            val fade = (1f - abs(progress - 0.5f) * 2f).coerceAtLeast(0f)
            drawCircle(
                color = (if (index % 3 == 0) Lilac else PinkSoft).copy(alpha = 0.05f + 0.13f * fade),
                radius = (1.2f + (index % 3) * 0.55f) * density,
                center = Offset(x, y),
            )
        }
        }

        notes.forEachIndexed { index, note ->
            val progress = (rise + note.phase) % 1f
            val fade = (1f - abs(progress - 0.5f) * 2f).coerceAtLeast(0f)
            val sway = sin(progress * 2f * PI + index).toFloat() * 10f
            Text(
                text = note.glyph,
                color = note.color.copy(alpha = 0.08f + 0.22f * fade),
                fontSize = note.size.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .offset(
                        x = maxWidth * note.x + sway.dp,
                        y = maxHeight * (1.06f - progress * 1.2f),
                    )
                    .graphicsLayer {
                        rotationZ = -12f + progress * 24f
                    },
            )
        }
    }
}

@Composable
private fun Equalizer() {
    Row(
        modifier = Modifier.height(38.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(7) { index ->
            val transition = rememberInfiniteTransition(label = "eq-$index")
            val height by transition.animateFloat(
                initialValue = 0.28f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(650 + index * 110, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                ),
                label = "eq-height-$index",
            )
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height((38 * height).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.verticalGradient(listOf(PinkSoft, Violet))),
            )
        }
    }
}

@Composable
private fun SingerChip(name: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("MIC", color = Pink, fontSize = 8.sp, fontWeight = FontWeight.Black)
        Text(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlayingHud(
    room: RoomSnapshot,
    playback: PlaybackUiState,
    progress: PlaybackProgress,
    queueOpen: Boolean,
    onQueue: () -> Unit,
    onPlayPause: () -> Unit,
    onSkip: () -> Unit,
    onStop: () -> Unit,
    onQr: () -> Unit,
    onLock: () -> Unit,
    onHost: () -> Unit,
    playFocus: FocusRequester,
    queueFocus: FocusRequester,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f)),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.9f),
                        0.55f to Color.Black.copy(alpha = 0.62f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(330.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.4f to Color.Black.copy(alpha = 0.66f),
                        1f to Color.Black.copy(alpha = 0.94f),
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 64.dp, vertical = 42.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BrandLogo(width = 150.dp)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = room.nowPlaying?.title ?: "Nothing playing",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(),
                )
                Text(
                    text = room.nowPlaying?.let { "${it.channel} · added by ${it.addedBy}" } ?: "",
                    color = Muted,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!queueOpen) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.3f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Mint))
                        Spacer(Modifier.width(6.dp))
                        Text("ROOM ${room.code}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(" · ${room.guestCount}/${room.maxGuests}", color = Muted, fontSize = 11.sp)
                    }
                }
                StatusPill(playback)
                TvCircle(label = "QR", onClick = onQr, size = 50.dp)
                TvCircle(
                    label = "LOCK",
                    onClick = onLock,
                    size = 50.dp,
                    active = room.settings.joinsLocked,
                )
                TvCircle(label = "HOST", onClick = onHost, size = 50.dp)
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 64.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            ProgressRow(progress, room.nowPlaying)
            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvCircle(
                    label = "Queue",
                    icon = TransportIcon.QUEUE,
                    onClick = onQueue,
                    size = 50.dp,
                    badge = room.queue.size,
                    focusRequester = queueFocus,
                )
                TvCircle(
                    label = if (playback.status == PlaybackStatus.PLAYING) "Pause" else "Play",
                    icon = if (playback.status == PlaybackStatus.PLAYING) TransportIcon.PAUSE else TransportIcon.PLAY,
                    onClick = onPlayPause,
                    size = 64.dp,
                    big = true,
                    focusRequester = playFocus,
                )
                TvCircle(label = "Skip", icon = TransportIcon.NEXT, onClick = onSkip, size = 50.dp)
                TvCircle(label = "Stop", icon = TransportIcon.STOP, onClick = onStop, size = 50.dp)
            }
        }
    }
}

@Composable
private fun StatusPill(playback: PlaybackUiState) {
    val text = when (playback.status) {
        PlaybackStatus.PAUSED -> "PAUSED"
        PlaybackStatus.LOADING -> "LOADING"
        PlaybackStatus.ERROR -> "PLAYBACK ERROR"
        else -> null
    } ?: return
    val color = when (playback.status) {
        PlaybackStatus.PAUSED -> Gold
        PlaybackStatus.LOADING -> Lilac
        else -> Danger
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.1f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (playback.status == PlaybackStatus.LOADING) {
            val transition = rememberInfiniteTransition(label = "loading")
            val alpha by transition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
                label = "loading-alpha",
            )
            Box(Modifier.size(8.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

@Composable
private fun ProgressRow(progress: PlaybackProgress, current: QueueItem?) {
    val duration = progress.durationMs.takeIf { it > 0 }
        ?: (current?.durationSeconds?.toLong()?.times(1_000) ?: 0L)
    val position = progress.positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 1180.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = formatMs(position),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(Pink, Lilac))),
            )
        }
        Text(
            text = "-${formatMs((duration - position).coerceAtLeast(0L))}",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun UpNextSidePanel(
    room: RoomSnapshot,
    remainingMs: Long,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF1A1128).copy(alpha = 0.985f),
                        Color(0xFF0B0814).copy(alpha = 0.985f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.12f))
            .padding(20.dp),
    ) {
        Text("UP NEXT", color = Pink, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${room.queue.size} song${if (room.queue.size == 1) "" else "s"}",
                color = Muted,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (paused) "paused · ${formatMs(remainingMs)}" else "in ${formatMs(remainingMs)}",
                color = PinkSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            )
        }
        Text(
            text = "rotation order · 2 per singer",
            color = Color.White.copy(alpha = 0.4f),
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(room.queue, key = { _, item -> item.id }) { index, item ->
                QueuePreviewRow(item = item, index = index)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Room ${room.code} · ${room.guestCount}/${room.maxGuests} guests",
            color = Color.White.copy(alpha = 0.36f),
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun QueuePreviewRow(item: QueueItem, index: Int) {
    val onDeck = index == 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (onDeck) Pink.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
            .border(
                1.dp,
                if (onDeck) Pink.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.06f),
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VideoThumbnail(
            item = item,
            size = 52.dp,
            corner = 11.dp,
            index = index + 1,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("MIC", color = Pink, fontSize = 8.sp, fontWeight = FontWeight.Black)
                Text(
                    text = item.addedBy,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = item.title,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 13.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(),
            )
        }
        Text(
            text = formatDuration(item.durationSeconds),
            color = Muted,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun ToastCard(data: ToastData, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.96f),
        exit = fadeOut(tween(200)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF181026).copy(alpha = 0.97f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(start = 8.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VideoThumbnail(
                item = data.item,
                size = 36.dp,
                corner = 9.dp,
                wide = true,
            )
            Text(data.message, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QueuePanel(
    room: RoomSnapshot,
    qr: Bitmap?,
    joinUrl: String,
    hostUrl: String,
    hostPin: String,
    clearArmed: Boolean,
    onClear: () -> Unit,
    onRemove: (String) -> Unit,
    onClose: () -> Unit,
    closeFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val short = maxHeight < 620.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF1F1533).copy(alpha = 0.99f), Color(0xFF0B0814).copy(alpha = 0.99f)),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.12f))
                .padding(if (short) 14.dp else 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("UP NEXT", color = Pink, fontSize = if (short) 10.sp else 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text(
                        text = if (room.queue.isEmpty()) "No songs yet" else "${room.queue.size} song${if (room.queue.size == 1) "" else "s"}",
                        color = Muted,
                        fontSize = if (short) 17.sp else 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("2 per singer · rotation locked", color = Color.White.copy(alpha = 0.4f), fontSize = 9.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvPill(
                        text = if (clearArmed) "Confirm" else "Clear",
                        primary = clearArmed,
                        onClick = onClear,
                        enabled = room.queue.isNotEmpty(),
                    )
                    TvCircle(
                        label = "×",
                        onClick = onClose,
                        size = 40.dp,
                        focusRequester = closeFocus,
                    )
                }
            }

            Spacer(Modifier.height(if (short) 8.dp else 12.dp))

            if (room.queue.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (room.settings.qrVisible && qr != null) {
                        Box(
                            modifier = Modifier
                                .size(if (short) 140.dp else 190.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White)
                                .padding(10.dp),
                        ) {
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = "Scan to join",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Spacer(Modifier.height(if (short) 6.dp else 10.dp))
                    }
                    Text(
                        text = "Scan to sing",
                        color = Color.White,
                        fontSize = if (short) 18.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = room.code,
                        color = PinkSoft,
                        fontSize = if (short) 24.sp else 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = if (short) 4.sp else 6.sp,
                    )
                    Text(
                        text = if (room.settings.qrVisible) "or enter the room code" else "Show the QR when guests are ready",
                        color = Muted,
                        fontSize = if (short) 10.sp else 12.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(room.queue, key = { _, item -> item.id }) { index, item ->
                        QueueRow(
                            item = item,
                            index = index,
                            onRemove = { onRemove(item.id) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (short) 6.dp else 10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .padding(if (short) 8.dp else 10.dp),
            ) {
                Text("Room ${room.code} · ${room.guestCount}/${room.maxGuests} guests", color = Muted, fontSize = 11.sp)
                Text(
                    text = "Host $hostUrl · PIN $hostPin",
                    color = Color.White.copy(alpha = 0.36f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    item: QueueItem,
    index: Int,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VideoThumbnail(
            item = item,
            size = 52.dp,
            corner = 14.dp,
            index = index + 1,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("MIC", color = Pink, fontSize = 8.sp, fontWeight = FontWeight.Black)
                Text(item.addedBy, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "${item.title} · ${item.channel} · ${formatDuration(item.durationSeconds)}",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(),
            )
            Text(
                text = if (index == 0) "Up next" else "In about ${maxOf(1, item.durationSeconds / 60)} min",
                color = PinkSoft,
                fontSize = 10.sp,
            )
        }
        TvPill(text = "Remove", onClick = onRemove)
    }
}

private val ScorePink = Color(0xFFFF5FB0)
private val ScoreViolet = Color(0xFF9B6BFF)
private val ScoreGold = Color(0xFFFFD25A)
private val ScoreMuted = Color(0xFFA79BB8)
private val ScoreLine = Color.White.copy(alpha = 0.14f)

private enum class ScoreStatIcon {
    PITCH,
    TIMING,
    POWER,
    MIC,
}

@Composable
private fun ScorePage(
    score: ScoreResult?,
    room: RoomSnapshot,
    onContinue: () -> Unit,
    onQueue: () -> Unit,
    continueFocus: FocusRequester,
) {
    if (score == null) return
    val points = remember(score) { Animatable(0f) }
    var revealStats by remember(score) { mutableStateOf(false) }
    var revealBadge by remember(score) { mutableStateOf(false) }

    LaunchedEffect(score) {
        points.snapTo(0f)
        delay(800)
        points.animateTo(score.points.toFloat(), tween(1_500, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(score) {
        delay(1_200)
        revealStats = true
    }
    LaunchedEffect(score) {
        delay(2_400)
        revealBadge = true
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 620.dp
        Box(Modifier.fillMaxSize().background(Color(0xFF0D0A14))) {
            ScoreBackdrop(Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize()) {
                ScoreTopBar(room = room)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = if (compact) 28.dp else 40.dp,
                            vertical = if (compact) 6.dp else 16.dp,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ScoreMain(
                        score = score,
                        points = points.value,
                        showBadge = revealBadge,
                        compact = compact,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 760.dp),
                    )
                    Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
                    ScoreStats(
                        score = score,
                        reveal = revealStats,
                        compact = compact,
                        onContinue = onContinue,
                        onQueue = onQueue,
                        continueFocus = continueFocus,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 760.dp),
                    )
                }
            }
            ConfettiOverlay(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ScoreBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF1A0D24), Color(0xFF0D0A14)),
            ),
        )
        val radius = size.minDimension * 0.95f
        val topRight = Offset(size.width * 0.82f, 0f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF4A1F63).copy(alpha = 0.8f), Color.Transparent),
                center = topRight,
                radius = radius,
            ),
            radius = radius,
            center = topRight,
        )
        val bottomLeft = Offset(size.width * 0.05f, size.height)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF4A1236).copy(alpha = 0.75f), Color.Transparent),
                center = bottomLeft,
                radius = radius,
            ),
            radius = radius,
            center = bottomLeft,
        )
    }
}

@Composable
private fun ScoreTopBar(room: RoomSnapshot) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 700.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 24.dp else 48.dp, vertical = 10.dp),
        ) {
            BrandMark(
                modifier = Modifier.align(Alignment.CenterStart),
                size = 18,
            )
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(ScoreLine))
                Text(
                    text = "SONG COMPLETED",
                    color = Color(0xFFCFC5DD),
                    fontSize = if (compact) 10.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.5.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(ScoreLine))
            }
            if (!compact) {
                Text(
                    text = "ROOM ${room.code} · ${room.guestCount}/${room.maxGuests}",
                    color = ScoreMuted,
                    fontSize = 9.sp,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

@Composable
private fun ScoreMain(
    score: ScoreResult,
    points: Float,
    showBadge: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text("MIC", color = ScorePink, fontSize = if (compact) 8.sp else 10.sp, fontWeight = FontWeight.Black)
            Text(
                text = score.addedBy,
                color = Color.White,
                fontSize = if (compact) 14.sp else 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Text(
            text = score.title,
            color = Color.White,
            fontSize = if (compact) 22.sp else 34.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .basicMarquee(),
        )
        Text(
            text = score.channel,
            color = ScoreMuted,
            fontSize = if (compact) 10.sp else 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(if (compact) 1.dp else 4.dp))
        ScoreStars(
            value = score.value,
            starSize = if (compact) 34.dp else 72.dp,
        )
        Text(
            text = formatPoints(points.roundToInt()),
            fontSize = if (compact) 44.sp else 72.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-2).sp,
            textAlign = TextAlign.Center,
            style = TextStyle(
                brush = Brush.linearGradient(
                    listOf(
                        Color(0xFF8D8AA0),
                        Color.White,
                        Color.White,
                        Color(0xFFC9C4DC),
                        Color(0xFF8D8AA0),
                    ),
                ),
                shadow = Shadow(ScorePink.copy(alpha = 0.58f), blurRadius = 22f),
            ),
        )
        AnimatedVisibility(
            visible = showBadge,
            enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.6f),
        ) {
            ScoreBadge(score.value, compact)
        }
    }
}

@Composable
private fun ScoreBadge(value: Int, compact: Boolean = false) {
    val label = when {
        value >= 95 -> "PERFECT BIRIT!"
        value >= 90 -> "SUPERSTAR!"
        value >= 85 -> "GREAT JOB!"
        else -> "NICE ONE!"
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ScoreViolet.copy(alpha = 0.18f))
            .border(if (compact) 1.5.dp else 2.dp, ScoreViolet, RoundedCornerShape(50))
            .padding(
                horizontal = if (compact) 14.dp else 22.dp,
                vertical = if (compact) 4.dp else 7.dp,
            ),
    ) {
        Text(
            text = label,
            color = Color(0xFFE6D9FF),
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp,
        )
    }
}

@Composable
private fun ScoreStats(
    score: ScoreResult,
    reveal: Boolean,
    compact: Boolean,
    onContinue: () -> Unit,
    onQueue: () -> Unit,
    continueFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val cardAlpha by animateFloatAsState(
        targetValue = if (reveal) 1f else 0f,
        animationSpec = tween(550),
        label = "stats-alpha",
    )
    val cardOffset by animateDpAsState(
        targetValue = if (reveal) 0.dp else 16.dp,
        animationSpec = tween(550),
        label = "stats-offset",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = cardAlpha
                translationY = cardOffset.toPx()
            }
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, ScoreLine, RoundedCornerShape(18.dp))
            .padding(if (compact) 10.dp else 16.dp),
    ) {
        if (compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("PERFORMANCE", color = ScorePink, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                TvPill(
                    text = "Continue",
                    primary = true,
                    onClick = onContinue,
                    focusRequester = continueFocus,
                    compact = true,
                )
                Spacer(Modifier.width(8.dp))
                TvPill(text = "Queue", onClick = onQueue, compact = true)
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    ScoreStatRow("Pitch Accuracy", score.pitch, Lilac, ScoreStatIcon.PITCH, reveal, 0, true)
                    ScoreStatRow("Vocal Power", score.power, Color(0xFFFF5F7A), ScoreStatIcon.POWER, reveal, 2, true)
                }
                Column(modifier = Modifier.weight(1f)) {
                    ScoreStatRow("Timing / Rhythm", score.timing, ScoreViolet, ScoreStatIcon.TIMING, reveal, 1, true)
                    ScoreStatRow("High Note (Birit) Bonus", score.bonus, ScoreGold, ScoreStatIcon.MIC, reveal, 3, true, bonus = true)
                }
            }
        } else {
            Text("PERFORMANCE", color = ScorePink, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(8.dp))
            ScoreStatRow("Pitch Accuracy", score.pitch, Lilac, ScoreStatIcon.PITCH, reveal, 0, false)
            ScoreStatRow("Timing / Rhythm", score.timing, ScoreViolet, ScoreStatIcon.TIMING, reveal, 1, false)
            ScoreStatRow("Vocal Power", score.power, Color(0xFFFF5F7A), ScoreStatIcon.POWER, reveal, 2, false)
            ScoreStatRow("High Note (Birit) Bonus", score.bonus, ScoreGold, ScoreStatIcon.MIC, reveal, 3, false, bonus = true)
            Spacer(Modifier.height(2.dp))
            ScoreSparkline(
                score = score,
                reveal = reveal,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvPill(
                    text = "Continue",
                    primary = true,
                    onClick = onContinue,
                    focusRequester = continueFocus,
                )
                TvPill(text = "Queue", onClick = onQueue)
            }
        }
    }
}

@Composable
private fun ScoreStatRow(
    label: String,
    value: Int,
    color: Color,
    icon: ScoreStatIcon,
    reveal: Boolean,
    index: Int,
    wide: Boolean,
    bonus: Boolean = false,
) {
    val progress by animateFloatAsState(
        targetValue = if (reveal) (if (bonus) 1f else value / 100f) else 0f,
        animationSpec = tween(900, delayMillis = index * 120),
        label = "stat-$label",
    )
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreStatGlyph(icon = icon, color = color, modifier = Modifier.size(if (wide) 15.dp else 19.dp))
            Spacer(Modifier.width(if (wide) 6.dp else 8.dp))
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = if (wide) 11.sp else 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(if (wide) 6.dp else 8.dp))
            Text(
                text = if (bonus) "+${formatPoints(value)}" else "$value%",
                color = if (bonus) ScoreGold else Color.White,
                fontSize = if (wide) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (!bonus) {
            Spacer(Modifier.height(if (wide) 3.dp else 4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (wide) 3.dp else 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.1f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .background(Brush.horizontalGradient(listOf(ScoreViolet, ScorePink))),
                )
            }
        }
        Spacer(Modifier.height(if (wide) 6.dp else 8.dp))
    }
}

@Composable
private fun ScoreStatGlyph(
    icon: ScoreStatIcon,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        when (icon) {
            ScoreStatIcon.PITCH -> {
                val xs = listOf(0.12f, 0.31f, 0.5f, 0.69f, 0.88f)
                val heights = listOf(0.30f, 0.58f, 0.86f, 0.5f, 0.72f)
                xs.forEachIndexed { index, x ->
                    val bar = h * heights[index]
                    drawLine(
                        color = color,
                        start = Offset(w * x, (h - bar) / 2f),
                        end = Offset(w * x, (h + bar) / 2f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }

            ScoreStatIcon.TIMING -> {
                drawCircle(color = color, radius = w * 0.13f, center = Offset(w * 0.3f, h * 0.76f))
                drawLine(
                    color = color,
                    start = Offset(w * 0.42f, h * 0.76f),
                    end = Offset(w * 0.42f, h * 0.18f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.42f, h * 0.18f),
                    end = Offset(w * 0.72f, h * 0.27f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            ScoreStatIcon.POWER -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.05f)
                    cubicTo(w * 0.64f, h * 0.24f, w * 0.8f, h * 0.36f, w * 0.74f, h * 0.56f)
                    cubicTo(w * 0.7f, h * 0.75f, w * 0.56f, h * 0.88f, w * 0.5f, h * 0.94f)
                    cubicTo(w * 0.4f, h * 0.88f, w * 0.27f, h * 0.74f, w * 0.26f, h * 0.54f)
                    cubicTo(w * 0.23f, h * 0.35f, w * 0.38f, h * 0.24f, w * 0.5f, h * 0.05f)
                    close()
                }
                drawPath(path, color)
            }

            ScoreStatIcon.MIC -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.38f, h * 0.08f),
                    size = Size(w * 0.24f, h * 0.44f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                )
                drawArc(
                    color = color,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.24f, h * 0.34f),
                    size = Size(w * 0.52f, h * 0.32f),
                    style = Stroke(width = stroke),
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.5f, h * 0.66f),
                    end = Offset(w * 0.5f, h * 0.9f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun ScoreSparkline(
    score: ScoreResult,
    reveal: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (reveal) 1f else 0f,
        animationSpec = tween(700, delayMillis = 400),
        label = "sparkline",
    )
    Canvas(modifier) {
        val values = listOf(
            0.2f,
            score.pitch / 100f * 0.55f,
            0.35f,
            score.timing / 100f * 0.8f,
            0.5f,
            score.power / 100f * 0.95f,
        ).map { it.coerceIn(0.1f, 0.95f) }
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        val points = values.mapIndexed { index, value ->
            Offset(index * step, size.height * (0.9f - value * 0.7f))
        }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(points.last().x, size.height)
            lineTo(points.first().x, size.height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                listOf(ScorePink.copy(alpha = 0.45f * alpha), Color.Transparent),
            ),
        )
        drawPath(
            path = line,
            color = Color(0xFFC070FF).copy(alpha = alpha),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        points.forEach { point ->
            drawCircle(color = ScorePink.copy(alpha = alpha), radius = 3.dp.toPx(), center = point)
        }
    }
}

@Composable
private fun ConfettiOverlay(modifier: Modifier = Modifier) {
    val colors = listOf(ScorePink, ScoreGold, ScoreViolet, Color(0xFF6FD8FF), Color.White)
    val pieces = remember {
        List(64) {
            ConfettiPiece(
                x = Random.nextFloat(),
                phase = Random.nextFloat(),
                speed = 0.7f + Random.nextFloat() * 0.8f,
                size = 4f + Random.nextFloat() * 6f,
                color = colors[Random.nextInt(colors.size)],
                spin = -180f + Random.nextFloat() * 360f,
                drift = -0.06f + Random.nextFloat() * 0.12f,
            )
        }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(2_300)
        progress.animateTo(1f, tween(2_500, easing = LinearEasing))
    }
    Canvas(modifier) {
        val t = progress.value
        if (t <= 0f) return@Canvas
        pieces.forEach { piece ->
            val y = size.height * (((t * piece.speed + piece.phase) % 1f) * 1.1f - 0.05f)
            val x = size.width * (
                piece.x + piece.drift * sin(t * 2f * PI + piece.phase).toFloat()
                )
            val fade = (0.35f + 0.65f * (1f - y / size.height)).coerceIn(0f, 1f)
            rotate(degrees = piece.spin * t, pivot = Offset(x, y)) {
                drawRect(
                    color = piece.color.copy(alpha = fade),
                    topLeft = Offset(x - piece.size / 2f, y - piece.size / 4f),
                    size = Size(piece.size, piece.size * 0.55f),
                )
            }
        }
    }
}

@Composable
private fun ScoreStars(value: Int, starSize: Dp = 62.dp) {
    val filled = starCount(value)
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(3) { index ->
            var shown by remember(value, index) { mutableStateOf(false) }
            LaunchedEffect(value, index) {
                delay(200L + index * 300L)
                shown = true
            }
            val scale by animateFloatAsState(
                targetValue = if (shown) 1f else 0.2f,
                animationSpec = spring(dampingRatio = 0.45f, stiffness = 300f),
                label = "star-scale-$index",
            )
            val glow = rememberInfiniteTransition(label = "star-glow-$index")
            val glowAlpha by glow.animateFloat(
                initialValue = 0.3f,
                targetValue = 0.9f,
                animationSpec = infiniteRepeatable(
                    tween(1_100, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                ),
                label = "star-glow-alpha-$index",
            )
            val size = if (index == 1) starSize * 1.18f else starSize
            Canvas(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                val w = this.size.width
                val h = this.size.height
                val glowCenter = Offset(w / 2f, h / 2f)
                if (index < filled) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(ScoreGold.copy(alpha = 0.26f * glowAlpha), Color.Transparent),
                            center = glowCenter,
                            radius = w * 0.65f,
                        ),
                        radius = w * 0.65f,
                        center = glowCenter,
                    )
                }
                fun p(x: Float, y: Float): Offset = Offset(w * x / 100f, h * y / 100f)
                val star = Path().apply {
                    moveTo(p(50f, 4f).x, p(50f, 4f).y)
                    lineTo(p(62f, 36f).x, p(62f, 36f).y)
                    lineTo(p(96f, 38f).x, p(96f, 38f).y)
                    lineTo(p(69f, 59f).x, p(69f, 59f).y)
                    lineTo(p(79f, 93f).x, p(79f, 93f).y)
                    lineTo(p(50f, 74f).x, p(50f, 74f).y)
                    lineTo(p(21f, 93f).x, p(21f, 93f).y)
                    lineTo(p(31f, 59f).x, p(31f, 59f).y)
                    lineTo(p(4f, 38f).x, p(4f, 38f).y)
                    lineTo(p(38f, 36f).x, p(38f, 36f).y)
                    close()
                }
                if (index < filled) {
                    drawPath(
                        path = star,
                        brush = Brush.linearGradient(listOf(Color(0xFFFFE27A), Color(0xFFF0A030))),
                    )
                    val topFacet = Path().apply {
                        moveTo(p(50f, 16f).x, p(50f, 16f).y)
                        lineTo(p(58f, 38f).x, p(58f, 38f).y)
                        lineTo(p(50f, 52f).x, p(50f, 52f).y)
                        lineTo(p(42f, 38f).x, p(42f, 38f).y)
                        close()
                    }
                    val rightFacet = Path().apply {
                        moveTo(p(50f, 52f).x, p(50f, 52f).y)
                        lineTo(p(69f, 59f).x, p(69f, 59f).y)
                        lineTo(p(79f, 85f).x, p(79f, 85f).y)
                        lineTo(p(50f, 70f).x, p(50f, 70f).y)
                        close()
                    }
                    val leftFacet = Path().apply {
                        moveTo(p(50f, 52f).x, p(50f, 52f).y)
                        lineTo(p(31f, 59f).x, p(31f, 59f).y)
                        lineTo(p(21f, 85f).x, p(21f, 85f).y)
                        lineTo(p(50f, 70f).x, p(50f, 70f).y)
                        close()
                    }
                    drawPath(topFacet, Color(0xFFFF7FC0).copy(alpha = 0.85f))
                    drawPath(rightFacet, Color(0xFFE0489A).copy(alpha = 0.6f))
                    drawPath(leftFacet, Color(0xFFFF8ED0).copy(alpha = 0.7f))
                    drawPath(
                        path = star,
                        color = Color(0xFFF7B84A),
                        style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round),
                    )
                } else {
                    drawPath(star, Color.White.copy(alpha = 0.14f))
                }
            }
        }
    }
}

private fun formatPoints(value: Int): String = String.format(Locale.US, "%,d", value)

@Composable
private fun NextPage(
    next: QueueItem?,
    seconds: Int,
    maxSeconds: Int,
    onStart: () -> Unit,
    onQueue: () -> Unit,
    startFocus: FocusRequester,
) {
    val half = maxSeconds / 2
    val countdownStage = next != null && maxSeconds > 0 && seconds > half
    val countdownValue = if (countdownStage) (seconds - half).coerceAtLeast(1) else seconds

    if (!countdownStage) {
        NextTitleStage(
            next = next,
            onStart = onStart,
            onQueue = onQueue,
            startFocus = startFocus,
        )
        return
    }

    val upcoming = next

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 620.dp
        if (short) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0B0712), Color(0xFF1B0E2A), Bg),
                        ),
                    )
                    .padding(horizontal = 48.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("UP NEXT", color = Pink, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        VideoThumbnail(
                            item = upcoming,
                            size = 76.dp,
                            corner = 20.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("MIC", color = Pink, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                Text(
                                    text = upcoming.addedBy,
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            Text(
                                text = "GET READY",
                                color = PinkSoft,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = next.channel,
                                color = Muted,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvPill(
                            text = "Start now",
                            primary = true,
                            onClick = onStart,
                            focusRequester = startFocus,
                        )
                        TvPill(text = "Queue", onClick = onQueue)
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "STARTING IN",
                        color = Muted,
                        fontSize = 10.sp,
                        letterSpacing = 2.sp,
                    )
                    AnimatedContent(
                        targetState = countdownValue,
                        transitionSpec = {
                            (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f)) togetherWith fadeOut(tween(120))
                        },
                        label = "countdown",
                    ) { value ->
                        Text(
                            text = value.toString(),
                            fontSize = 92.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(
                                brush = Brush.linearGradient(listOf(Color.White, PinkSoft)),
                            ),
                        )
                    }
                    Text("SECONDS", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0B0712), Color(0xFF1B0E2A), Bg),
                        ),
                    )
                    .padding(horizontal = 40.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("UP NEXT", color = Pink, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                Spacer(Modifier.height(8.dp))
                VideoThumbnail(
                    item = upcoming,
                    size = 110.dp,
                    corner = 28.dp,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("MIC", color = Pink, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    Text(
                        text = upcoming.addedBy,
                        color = Color.White,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    text = "GET READY",
                    color = PinkSoft,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = next.channel,
                    color = Muted,
                    fontSize = 20.sp,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "STARTING IN",
                    color = Muted,
                    fontSize = 12.sp,
                    letterSpacing = 3.sp,
                )
                AnimatedContent(
                    targetState = countdownValue,
                    transitionSpec = {
                        (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f)) togetherWith fadeOut(tween(120))
                    },
                    label = "countdown",
                ) { value ->
                    Text(
                        text = value.toString(),
                        fontSize = 128.sp,
                        fontWeight = FontWeight.ExtraBold,
                        style = TextStyle(
                            brush = Brush.linearGradient(listOf(Color.White, PinkSoft)),
                        ),
                    )
                }
                Text("SECONDS", color = Muted, fontSize = 11.sp, letterSpacing = 3.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvPill(
                        text = "Start now",
                        primary = true,
                        onClick = onStart,
                        focusRequester = startFocus,
                    )
                    TvPill(text = "Queue", onClick = onQueue)
                }
            }
        }
    }
}

@Composable
private fun NextTitleStage(
    next: QueueItem?,
    onStart: () -> Unit,
    onQueue: () -> Unit,
    startFocus: FocusRequester,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0B0712), Color(0xFF1B0E2A), Bg),
                ),
            ),
    ) {
        val short = maxHeight < 620.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (short) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(
                    horizontal = if (short) 48.dp else 40.dp,
                    vertical = if (short) 16.dp else 28.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("UP NEXT", color = Pink, fontSize = if (short) 11.sp else 12.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Spacer(Modifier.height(if (short) 6.dp else 10.dp))
            if (next != null) {
                VideoThumbnail(
                    item = next,
                    size = if (short) 84.dp else 110.dp,
                    corner = if (short) 20.dp else 28.dp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(if (short) 84.dp else 110.dp)
                        .clip(RoundedCornerShape(if (short) 20.dp else 28.dp))
                        .background(SolidColor(Color(0xFF30204A))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "?",
                        color = Color.White,
                        fontSize = if (short) 38.sp else 50.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            Spacer(Modifier.height(if (short) 8.dp else 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MIC", color = Pink, fontSize = if (short) 9.sp else 11.sp, fontWeight = FontWeight.Black)
                Text(
                    text = next?.addedBy ?: "No one",
                    color = Color.White,
                    fontSize = if (short) 26.sp else 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = next?.title ?: "No one is up next",
                color = PinkSoft,
                fontSize = if (short) 34.sp else 44.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(),
            )
            Text(
                text = next?.channel ?: "Scan to sing",
                color = Muted,
                fontSize = if (short) 14.sp else 20.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (short) 8.dp else 12.dp))
            Text(
                text = if (next != null) "STARTING SOON" else "BACK TO JOIN",
                color = Muted,
                fontSize = if (short) 10.sp else 12.sp,
                letterSpacing = if (short) 2.sp else 3.sp,
            )
            Spacer(Modifier.height(if (short) 12.dp else 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvPill(
                    text = if (next != null) "Start now" else "Back to join",
                    primary = true,
                    onClick = onStart,
                    focusRequester = startFocus,
                )
                TvPill(text = "Queue", onClick = onQueue)
            }
        }
    }
}

@Composable
private fun TvPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "pill-scale")
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) Brush.linearGradient(listOf(Pink, Color(0xFFFF7C5C)))
                else SolidColor(Color.White.copy(alpha = 0.08f)),
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.2f),
                RoundedCornerShape(50),
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(
                horizontal = if (compact) 13.dp else 18.dp,
                vertical = if (compact) 6.dp else 11.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (primary) Color(0xFF250014) else Color.White,
            fontSize = if (compact) 11.sp else 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun TvCircle(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    big: Boolean = false,
    badge: Int = 0,
    active: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    icon: TransportIcon? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "circle-scale")
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    when {
                        big -> Brush.linearGradient(listOf(Pink, Violet))
                        active -> SolidColor(Gold.copy(alpha = 0.2f))
                        else -> SolidColor(Color.White.copy(alpha = 0.12f))
                    },
                )
                .border(
                    if (focused) 3.dp else 1.dp,
                    when {
                        focused -> Color.White
                        active -> Gold.copy(alpha = 0.6f)
                        else -> Color.White.copy(alpha = 0.22f)
                    },
                    CircleShape,
                )
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label }
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                TransportGlyph(
                    icon = icon,
                    color = if (big) Color.White else if (active) Gold else Color.White,
                    modifier = Modifier.size(if (big) 26.dp else 18.dp),
                )
            } else {
                Text(
                    text = label,
                    color = if (big) Color.White else if (active) Gold else Color.White,
                    fontSize = if (big) 20.sp else if (label.length > 3) 8.sp else 13.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Pink)
                    .border(2.dp, Color(0xFF171022), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("$badge", color = Color(0xFF250014), fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun TransportGlyph(
    icon: TransportIcon,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (icon) {
            TransportIcon.QUEUE -> {
                val barHeight = h * 0.13f
                val widths = listOf(0.68f, 0.5f, 0.5f)
                widths.forEachIndexed { index, fraction ->
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(w * 0.16f, h * (0.2f + index * 0.24f)),
                        size = Size(w * fraction, barHeight),
                        cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f),
                    )
                }
            }

            TransportIcon.PLAY -> {
                val path = Path().apply {
                    moveTo(w * 0.3f, h * 0.15f)
                    lineTo(w * 0.84f, h * 0.5f)
                    lineTo(w * 0.3f, h * 0.85f)
                    close()
                }
                drawPath(path, color)
            }

            TransportIcon.PAUSE -> {
                val barWidth = w * 0.22f
                val barHeight = h * 0.68f
                val top = h * 0.16f
                val radius = CornerRadius(barWidth * 0.34f, barWidth * 0.34f)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.22f, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.56f, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius,
                )
            }

            TransportIcon.NEXT -> {
                val path = Path().apply {
                    moveTo(w * 0.16f, h * 0.15f)
                    lineTo(w * 0.64f, h * 0.5f)
                    lineTo(w * 0.16f, h * 0.85f)
                    close()
                }
                drawPath(path, color)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.72f, h * 0.15f),
                    size = Size(w * 0.12f, h * 0.7f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                )
            }

            TransportIcon.STOP -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.2f, h * 0.2f),
                    size = Size(w * 0.6f, h * 0.6f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                )
            }
        }
    }
}

@Composable
private fun QrDialog(
    room: RoomSnapshot,
    qr: Bitmap?,
    joinUrl: String,
    onClose: () -> Unit,
    onShowQr: () -> Unit,
    onHostInfo: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF171022))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (room.settings.qrVisible) "Scan to join" else "QR is hidden",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(room.code, color = PinkSoft, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 6.sp)
            Spacer(Modifier.height(14.dp))
            if (room.settings.qrVisible && qr != null) {
                Box(
                    modifier = Modifier
                        .size(300.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .padding(12.dp),
                ) {
                    Image(
                        bitmap = qr.asImageBitmap(),
                        contentDescription = "Scan to join",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(300.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("QR hidden", color = Muted, fontSize = 20.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(joinUrl, color = Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!room.settings.qrVisible) {
                    TvPill(text = "Show QR", primary = true, onClick = onShowQr)
                }
                TvPill(text = "Host info", onClick = onHostInfo)
                TvPill(text = "Close", onClick = onClose)
            }
        }
    }
}

@Composable
private fun HostInfoDialog(
    room: RoomSnapshot,
    hostUrl: String,
    hostPin: String,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF171022))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
                .padding(28.dp),
        ) {
            Text("HOST PANEL", color = Pink, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text(
                text = "Control BiritBox from your laptop",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(14.dp))
            Text(hostUrl, color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
            Text("PIN $hostPin", color = PinkSoft, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("Room ${room.code} · ${room.guestCount}/${room.maxGuests} guests", color = Muted, fontSize = 13.sp)
            Text(
                text = if (room.settings.joinsLocked) "Joins are locked" else "Joins are open",
                color = if (room.settings.joinsLocked) Gold else Mint,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvPill(text = "Close", primary = true, onClick = onClose)
            }
        }
    }
}

private fun starCount(value: Int): Int = when {
    value >= 90 -> 3
    value >= 85 -> 2
    else -> 1
}

private fun thumbnailBrush(title: String): Brush {
    val hue = (abs(title.hashCode()) % 360).toFloat()
    return Brush.linearGradient(
        listOf(
            Color.hsv(hue, 0.82f, 0.72f),
            Color.hsv((hue + 60f) % 360f, 0.78f, 0.5f),
        ),
    )
}

@Composable
private fun VideoThumbnail(
    item: QueueItem,
    size: Dp,
    corner: Dp = 10.dp,
    index: Int? = null,
    wide: Boolean = false,
) {
    var bitmap by remember(item.thumbnailUrl) {
        mutableStateOf(thumbnailCache.get(item.thumbnailUrl))
    }
    LaunchedEffect(item.thumbnailUrl) {
        if (bitmap == null) bitmap = loadThumbnail(item.thumbnailUrl)
    }
    Box(
        modifier = Modifier
            .width(if (wide) size * 1.6f else size)
            .height(size)
            .clip(RoundedCornerShape(corner))
            .background(thumbnailBrush(item.title)),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = item.title.take(1).uppercase(),
                color = Color.White,
                fontSize = (size.value * 0.38f).sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        if (index != null) {
            val badgeSize = if (size >= 48.dp) 20.dp else 17.dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(3.dp)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(Pink)
                    .border(1.dp, Color(0xFF171022), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = index.toString(),
                    color = Color(0xFF250014),
                    fontSize = if (size >= 48.dp) 10.sp else 9.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

private fun formatMs(milliseconds: Long): String {
    val total = (milliseconds / 1_000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private fun formatDuration(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
