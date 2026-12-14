package com.biritbox.tv.data

import kotlinx.serialization.Serializable

@Serializable
data class RoomSettings(
    val qrVisible: Boolean = true,
    val joinsLocked: Boolean = false,
)

/**
 * Internal queue item. [ownerGuestId] is never sent to the guest web UI.
 * [videoId] is a YouTube video ID validated through the search gateway.
 */
@Serializable
data class Song(
    val id: String,
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val addedBy: String,
    val ownerGuestId: String,
) {
    fun toDto(): QueueItem = QueueItem(
        id = id,
        videoId = videoId,
        title = title,
        channel = channel,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        addedBy = addedBy,
    )
}

@Serializable
data class QueueItem(
    val id: String,
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val addedBy: String,
)

@Serializable
data class RoomSnapshot(
    val code: String,
    val nowPlaying: QueueItem? = null,
    val queue: List<QueueItem> = emptyList(),
    val settings: RoomSettings = RoomSettings(),
    val guestCount: Int = 0,
    val maxGuests: Int = 20,
    val canSkip: Boolean = false,
    val playback: String? = null,
    val playbackPositionMs: Long = 0,
    val playbackDurationMs: Long = 0,
    val guestIsSinging: Boolean = false,
    val guestSongsAhead: Int? = null,
    val appVersion: String = "",
)

@Serializable
data class PersistedRoom(
    val settings: RoomSettings = RoomSettings(),
)

@Serializable
data class JoinRequest(
    val name: String,
)

@Serializable
data class JoinResponse(
    val token: String,
    val room: RoomSnapshot,
)

@Serializable
data class SearchResult(
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
)

@Serializable
data class SearchPageResponse(
    val results: List<SearchResult>,
    val nextCursor: String? = null,
)

@Serializable
data class AddSongRequest(
    val videoId: String,
)

@Serializable
data class WsEvent(
    val type: String,
    val room: RoomSnapshot? = null,
    val message: String? = null,
)

@Serializable
data class ApiError(
    val error: String,
)

@Serializable
data class HostCommand(
    val command: String,
    val itemId: String? = null,
    val videoId: String? = null,
    val visible: Boolean? = null,
    val locked: Boolean? = null,
    val paused: Boolean? = null,
)

@Serializable
data class HostSnapshot(
    val room: RoomSnapshot,
    val playback: String,
    val playbackError: String? = null,
    val playbackPositionMs: Long = 0,
    val playbackDurationMs: Long = 0,
    val phase: String = "PLAYBACK",
    val countdownSeconds: Int = 0,
    val countdownPaused: Boolean = false,
    val joinUrl: String,
    val hostPin: String,
    val currentVersionCode: Long = 0,
    val currentVersionName: String = "",
    val updateState: String = "IDLE",
    val updateVersionCode: Int = 0,
    val updateVersionName: String? = null,
    val updateNotes: String? = null,
    val updateProgress: Int = 0,
    val updateError: String? = null,
)

data class Guest(
    val id: String,
    val token: String,
    val name: String,
    val joinedAt: Long = System.currentTimeMillis(),
)

data class SongCandidate(
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
) {
    fun toSearchResult(): SearchResult = SearchResult(
        videoId = videoId,
        title = title,
        channel = channel,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
    )
}
