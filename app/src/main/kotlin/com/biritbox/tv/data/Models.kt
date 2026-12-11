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
    val maxGuests: Int = 10,
)

@Serializable
data class PersistedRoom(
    val code: String,
    val nowPlaying: Song? = null,
    val queue: List<Song> = emptyList(),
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
