package com.biritbox.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.biritbox.tv.KaraokeRuntime
import com.biritbox.tv.data.QueueItem
import com.biritbox.tv.data.RoomSnapshot
import com.biritbox.tv.media.PlaybackStatus
import kotlinx.coroutines.delay

@Composable
fun HostScreen(runtime: KaraokeRuntime) {
    val room by runtime.roomService.snapshot.collectAsState()
    val playback by runtime.playback.state.collectAsState()
    var joinUrl by remember { mutableStateOf(runtime.joinUrl()) }
    var hostUrl by remember { mutableStateOf(runtime.hostUrl()) }
    var showQrDialog by remember { mutableStateOf(false) }
    val qr = remember(joinUrl) {
        runCatching { qrBitmap(joinUrl, 560) }.getOrNull()
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            val latestJoin = runtime.joinUrl()
            if (latestJoin != joinUrl) joinUrl = latestJoin
            val latestHost = runtime.hostUrl()
            if (latestHost != hostUrl) hostUrl = latestHost
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Header(
            room = room,
            runtime = runtime,
            hostUrl = hostUrl,
            onShowQr = {
                runtime.setQrVisible(true)
                showQrDialog = true
            },
            onToggleLock = { runtime.setJoinsLocked(!room.settings.joinsLocked) },
        )
        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                PlayerPanel(
                    runtime = runtime,
                    room = room,
                    status = playback.status,
                    qr = qr,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
                Spacer(Modifier.height(14.dp))
                NowPlaying(room, playback.status, playback.error)
                Spacer(Modifier.height(14.dp))
                Controls(runtime, playback.status, room.queue.isNotEmpty())
            }

            Sidebar(
                runtime = runtime,
                room = room,
                modifier = Modifier
                    .width(370.dp)
                    .fillMaxHeight(),
            )
        }
    }

    if (showQrDialog) {
        QrDialog(
            room = room,
            joinUrl = joinUrl,
            qr = qr,
            onClose = { showQrDialog = false },
            onHide = {
                runtime.setQrVisible(false)
                showQrDialog = false
            },
            onToggleLock = { runtime.setJoinsLocked(!room.settings.joinsLocked) },
            onClearGuests = { runtime.clearGuests() },
        )
    }
}

@Composable
private fun Header(
    room: RoomSnapshot,
    runtime: KaraokeRuntime,
    hostUrl: String,
    onShowQr: () -> Unit,
    onToggleLock: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = "BiritBox",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp,
            )
            Text(
                text = "Karaoke party · TV host",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.widthIn(max = 460.dp),
        ) {
            Text(
                text = "ROOM ${room.code}",
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
            Text(
                text = "Guests ${room.guestCount} / ${room.maxGuests}" +
                    if (room.settings.joinsLocked) " · joins locked" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Text(
                text = "Host $hostUrl",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "PIN ${runtime.hostPin()}",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onShowQr, modifier = Modifier.focusable()) {
                    Text("Show QR", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onToggleLock, modifier = Modifier.focusable()) {
                    Text(if (room.settings.joinsLocked) "Unlock" else "Lock joins", fontSize = 12.sp)
                }
            }
            runtime.server.startupError?.let {
                Text(
                    text = "Server error: $it",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PlayerPanel(
    runtime: KaraokeRuntime,
    room: RoomSnapshot,
    status: PlaybackStatus,
    qr: android.graphics.Bitmap?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (room.nowPlaying != null) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        player = runtime.playback.player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { view ->
                    view.player = runtime.playback.player
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF241335), Color(0xFF0F0A18), Color(0xFF180B2C)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val compact = maxHeight < 260.dp
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!compact) {
                        Text(
                            text = "♪",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 56.sp,
                        )
                    }
                    Text(
                        text = if (room.settings.qrVisible) "Scan to join the party" else "QR is hidden",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = if (compact) 16.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (room.settings.qrVisible && qr != null) {
                        Box(
                            modifier = Modifier
                                .size(if (compact) 104.dp else 190.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = "Scan to join BiritBox",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = "Room ${room.code}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (compact) 12.sp else 15.sp,
                        letterSpacing = 2.sp,
                    )
                    if (status == PlaybackStatus.LOADING) {
                        Spacer(Modifier.height(10.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlaying(
    room: RoomSnapshot,
    status: PlaybackStatus,
    error: String?,
) {
    val current = room.nowPlaying
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = current?.title ?: "Nothing playing",
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = current?.let { "${it.channel}  ·  added by ${it.addedBy}" }
                    ?: "Guests add karaoke songs from their phones.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            status == PlaybackStatus.LOADING -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }

            status == PlaybackStatus.ERROR -> {
                Text(
                    text = error ?: "Playback error",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Controls(runtime: KaraokeRuntime, status: PlaybackStatus, queueNotEmpty: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = { runtime.playPause() },
            modifier = Modifier.height(58.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(
                text = if (status == PlaybackStatus.PLAYING) "Pause" else "Play",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        OutlinedButton(
            onClick = { runtime.skip() },
            modifier = Modifier.height(58.dp),
        ) {
            Text("Skip", fontSize = 17.sp)
        }
        OutlinedButton(
            onClick = { runtime.stopCurrent() },
            modifier = Modifier.height(58.dp),
        ) {
            Text("Stop", fontSize = 17.sp)
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(
            onClick = { runtime.clearQueue() },
            enabled = queueNotEmpty,
            modifier = Modifier.height(58.dp),
        ) {
            Text("Clear queue", fontSize = 16.sp)
        }
    }
}

@Composable
private fun Sidebar(
    runtime: KaraokeRuntime,
    room: RoomSnapshot,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Up next",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${room.queue.size} song${if (room.queue.size == 1) "" else "s"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(Modifier.height(6.dp))
            if (room.queue.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No songs queued yet.\nPress Show QR and add one.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(room.queue, key = { it.id }) { item ->
                        QueueRow(
                            item = item,
                            onRemove = { runtime.removeQueueItem(item.id) },
                            onUp = { runtime.moveQueueItem(item.id, -1) },
                            onDown = { runtime.moveQueueItem(item.id, 1) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QrDialog(
    room: RoomSnapshot,
    joinUrl: String,
    qr: android.graphics.Bitmap?,
    onClose: () -> Unit,
    onHide: () -> Unit,
    onToggleLock: () -> Unit,
    onClearGuests: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (room.settings.joinsLocked) "Joins are locked" else "Scan to join",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Room ${room.code} · ${room.guestCount}/${room.maxGuests} guests",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(18.dp))
                if (qr != null) {
                    Box(
                        modifier = Modifier
                            .size(240.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = qr.asImageBitmap(),
                            contentDescription = "Scan to join BiritBox",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = joinUrl,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onHide, modifier = Modifier.focusable()) {
                        Text("Hide QR", fontSize = 14.sp)
                    }
                    OutlinedButton(onClick = onToggleLock, modifier = Modifier.focusable()) {
                        Text(if (room.settings.joinsLocked) "Unlock joins" else "Lock joins", fontSize = 14.sp)
                    }
                    Button(onClick = onClose, modifier = Modifier.focusable()) {
                        Text("Close", fontSize = 14.sp)
                    }
                }
                if (room.guestCount > 0) {
                    TextButton(onClick = onClearGuests, modifier = Modifier.focusable()) {
                        Text("Clear ${room.guestCount} guest session${if (room.guestCount == 1) "" else "s"}", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(
    item: QueueItem,
    onRemove: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = item.title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${item.addedBy} · ${formatDuration(item.durationSeconds)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onUp, modifier = Modifier.focusable()) {
                Text("↑", fontSize = 13.sp)
            }
            TextButton(onClick = onDown, modifier = Modifier.focusable()) {
                Text("↓", fontSize = 13.sp)
            }
            TextButton(onClick = onRemove, modifier = Modifier.focusable()) {
                Text("Remove", fontSize = 11.sp)
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val remaining = seconds % 60
    return "%d:%02d".format(minutes, remaining)
}
