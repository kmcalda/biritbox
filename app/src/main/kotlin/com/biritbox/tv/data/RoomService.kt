package com.biritbox.tv.data

import com.biritbox.tv.media.YouTubeGateway
import com.biritbox.tv.util.BiritBoxException
import com.biritbox.tv.util.RoomCodeMismatchException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Server-side room state. The host UI talks to this object directly; guests use
 * the Ktor REST/WebSocket routes.
 */
class RoomService(
    private val repository: RoomStore,
    private val gateway: YouTubeGateway,
) {
    private val guestsByToken = ConcurrentHashMap<String, Guest>()
    private val knownVideos = ConcurrentHashMap<String, CachedVideo>()
    private val searchTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val suggestTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val searchCursors = ConcurrentHashMap<String, SearchCursor>()

    private val persisted = repository.load() ?: PersistedRoom()
    private var code: String = newRoomCode()
    private var settings: RoomSettings = persisted.settings
    private var nowPlaying: Song? = null
    private val queue: MutableList<Song> = mutableListOf()
    private var hostPin: String = newHostPin()

    private val _snapshot = MutableStateFlow(buildSnapshot())
    val snapshot: StateFlow<RoomSnapshot> = _snapshot.asStateFlow()

    init {
        // The room is session-only: reopening the app starts with a new room
        // code and an empty queue. Settings and the host PIN still persist.
        repository.save(
            PersistedRoom(
                settings = settings,
            ),
        )
    }

    fun currentCode(): String = code

    fun currentHostPin(): String = hostPin

    fun requireHostPin(candidate: String?) {
        if (candidate != hostPin) throw BiritBoxException("Host PIN required", 401)
    }

    fun guest(token: String): Guest? = guestsByToken[token]

    fun requireGuest(token: String): Guest =
        guestsByToken[token] ?: throw BiritBoxException("Join the room first", 401)

    fun requireCode(candidate: String) {
        if (candidate.uppercase() != code) throw RoomCodeMismatchException()
    }

    fun joinGuest(requestedName: String): JoinResponse {
        if (settings.joinsLocked) throw BiritBoxException("This room is locked", 403)
        if (guestsByToken.size >= MAX_GUESTS) throw BiritBoxException("Room is full ($MAX_GUESTS guests)", 409)

        val name = requestedName.trim().take(24)
        if (name.length < 1) throw BiritBoxException("Enter a display name", 400)

        val token = UUID.randomUUID().toString()
        val guest = Guest(id = UUID.randomUUID().toString(), token = token, name = name)
        guestsByToken[token] = guest
        emit()
        return JoinResponse(token = token, room = snapshot.value)
    }

    suspend fun search(guest: Guest, query: String): List<SearchResult> {
        checkSearchRate(guest)
        return searchCandidates(query).map { it.toSearchResult() }
    }

    suspend fun searchPage(
        guest: Guest,
        query: String,
        cursor: String? = null,
    ): SearchPageResponse {
        checkSearchRate(guest)
        cleanupSearchCursors()

        if (cursor != null) {
            val saved = searchCursors.remove(cursor)
                ?.takeIf { it.guestId == guest.id && it.expiresAt > System.currentTimeMillis() }
                ?: throw BiritBoxException("Search results expired. Search again.", 410)
            val page = gateway.searchPage(saved.query, saved.continuation)
            cacheCandidates(page.results)
            return buildSearchPage(guest, saved.query, page)
        }

        val cleaned = query.trim()
        if (cleaned.length < 2) throw BiritBoxException("Type at least 2 characters", 400)
        val page = gateway.searchPage(cleaned)
        cacheCandidates(page.results)
        return buildSearchPage(guest, cleaned, page)
    }

    suspend fun hostSearch(query: String): List<SearchResult> =
        searchCandidates(query).map { it.toSearchResult() }

    suspend fun suggest(guest: Guest, query: String): List<String> {
        val cleaned = query.trim()
        if (cleaned.length < 2) return emptyList()
        checkSuggestRate(guest)
        return gateway.suggest(cleaned.take(60))
    }

    private suspend fun searchCandidates(query: String): List<SongCandidate> {
        val cleaned = query.trim()
        if (cleaned.length < 2) throw BiritBoxException("Type at least 2 characters", 400)

        val candidates = gateway.search(cleaned)
        cacheCandidates(candidates)
        return candidates
    }

    private fun cacheCandidates(candidates: List<SongCandidate>) {
        val now = System.currentTimeMillis()
        candidates.forEach { candidate ->
            knownVideos[candidate.videoId] = CachedVideo(candidate, now + VIDEO_TTL_MS)
        }
    }

    private fun buildSearchPage(
        guest: Guest,
        query: String,
        page: com.biritbox.tv.media.SearchPage,
    ): SearchPageResponse {
        val nextCursor = page.nextToken?.let { token ->
            val id = UUID.randomUUID().toString()
            searchCursors[id] = SearchCursor(
                guestId = guest.id,
                query = query,
                continuation = token,
                expiresAt = System.currentTimeMillis() + SEARCH_CURSOR_TTL_MS,
            )
            id
        }
        return SearchPageResponse(
            results = page.results.map { it.toSearchResult() },
            nextCursor = nextCursor,
        )
    }

    private fun cleanupSearchCursors() {
        val now = System.currentTimeMillis()
        searchCursors.entries.removeIf { it.value.expiresAt <= now }
    }

    fun addSong(guest: Guest, videoId: String) {
        if (!VIDEO_ID.matches(videoId)) throw BiritBoxException("Invalid video", 400)
        if (queue.count { it.ownerGuestId == guest.id } >= MAX_SONGS_PER_GUEST) {
            throw BiritBoxException("You already have $MAX_SONGS_PER_GUEST songs in the queue", 409)
        }
        addSongFor(guest.id, guest.name, videoId)
    }

    fun hostAddSong(videoId: String) {
        addSongFor(HOST_OWNER_ID, "Host", videoId)
    }

    private fun addSongFor(ownerGuestId: String, ownerName: String, videoId: String) {
        if (!VIDEO_ID.matches(videoId)) throw BiritBoxException("Invalid video", 400)
        if (queue.size >= MAX_QUEUE) throw BiritBoxException("Queue is full", 409)

        val candidate = knownVideos[videoId]
            ?.takeIf { it.expiresAt > System.currentTimeMillis() }
            ?.candidate
            ?: throw BiritBoxException("Search for that song again before adding it", 400)

        queue += Song(
            id = UUID.randomUUID().toString(),
            videoId = candidate.videoId,
            title = candidate.title,
            channel = candidate.channel,
            thumbnailUrl = candidate.thumbnailUrl,
            durationSeconds = candidate.durationSeconds,
            addedBy = ownerName,
            ownerGuestId = ownerGuestId,
        )
        resequenceQueue()
        emit()
    }

    fun leaveGuest(guest: Guest) {
        guestsByToken.remove(guest.token)
        emit()
    }

    fun hostClearGuests() {
        guestsByToken.clear()
        emit()
    }

    fun removeOwnSong(guest: Guest, itemId: String) {
        val index = queue.indexOfFirst { it.id == itemId }
        if (index < 0) throw BiritBoxException("Song not found", 404)
        if (queue[index].ownerGuestId != guest.id) {
            throw BiritBoxException("You can only remove your own songs", 403)
        }
        queue.removeAt(index)
        resequenceQueue()
        emit()
    }

    fun hostRemove(itemId: String) {
        if (nowPlaying?.id == itemId) {
            nowPlaying = null
        } else {
            queue.removeAll { it.id == itemId }
            resequenceQueue()
        }
        emit()
    }

    fun hostClearQueue() {
        queue.clear()
        resequenceQueue()
        emit()
    }

    /** One-time host shuffle; the next add/remove re-applies rotation. */
    fun hostShuffle() {
        if (queue.size < 2) return
        queue.shuffle()
        emit()
    }

    fun hostSetQrVisible(visible: Boolean) {
        settings = settings.copy(qrVisible = visible)
        emit()
    }

    fun hostSetJoinsLocked(locked: Boolean) {
        settings = settings.copy(joinsLocked = locked)
        emit()
    }

    /**
     * Moves the first queued song into nowPlaying. If something is already
     * current, returns it so the caller can load it into the player.
     */
    fun startNext(): Song? {
        nowPlaying?.let { return it }
        val next = queue.removeFirstOrNull() ?: return null
        nowPlaying = next
        emit()
        return next
    }

    /** Called when the current video ends or fails. */
    fun finishCurrent(): Song? {
        nowPlaying = null
        val next = queue.removeFirstOrNull()
        nowPlaying = next
        emit()
        return next
    }

    fun stopCurrent(): Song? {
        nowPlaying = null
        emit()
        return null
    }

    fun removeNowPlaying(): Song? {
        nowPlaying = null
        emit()
        return null
    }

    fun currentSong(): Song? = nowPlaying

    /** Clears the finished song without pulling the next queue item. */
    fun clearCurrent() {
        nowPlaying = null
        emit()
    }

    fun canGuestSkip(guest: Guest): Boolean = nowPlaying?.ownerGuestId == guest.id

    /** Number of queued songs before this guest's first turn, or null if not queued. */
    fun songsAhead(guest: Guest): Int? {
        val index = queue.indexOfFirst { it.ownerGuestId == guest.id }
        return if (index >= 0) index else null
    }

    fun publicInfo(candidateCode: String): RoomSnapshot {
        requireCode(candidateCode)
        return snapshot.value
    }

    /**
     * Rotation: guests are taken in the order their first queued song appears.
     * Each guest contributes up to two songs per turn. If only one guest has
     * songs, the loop simply gives them all of theirs. The host is treated as
     * another group so host-added songs also get a two-song turn.
     */
    private fun resequenceQueue() {
        if (queue.size < 2) return
        val groups = LinkedHashMap<String, MutableList<Song>>()
        queue.forEach { song ->
            groups.getOrPut(song.ownerGuestId) { mutableListOf() }.add(song)
        }

        val ordered = mutableListOf<Song>()
        var hasMore = true
        while (hasMore) {
            hasMore = false
            groups.values.forEach { songs ->
                repeat(2) {
                    if (songs.isNotEmpty()) ordered += songs.removeAt(0)
                }
                if (songs.isNotEmpty()) hasMore = true
            }
        }
        queue.clear()
        queue.addAll(ordered)
    }

    private fun checkSearchRate(guest: Guest) {
        val now = System.currentTimeMillis()
        val times = searchTimes.computeIfAbsent(guest.id) { ArrayDeque() }
        synchronized(times) {
            while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst()
            if (times.size >= MAX_SEARCHES_PER_MINUTE) {
                throw BiritBoxException("Slow down — search again in a moment", 429)
            }
            times.addLast(now)
        }
    }

    private fun checkSuggestRate(guest: Guest) {
        val now = System.currentTimeMillis()
        val times = suggestTimes.computeIfAbsent(guest.id) { ArrayDeque() }
        synchronized(times) {
            while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst()
            if (times.size >= MAX_SUGGESTIONS_PER_MINUTE) {
                throw BiritBoxException("Slow down — suggestions will return shortly", 429)
            }
            times.addLast(now)
        }
    }

    private fun buildSnapshot(): RoomSnapshot = RoomSnapshot(
        code = code,
        nowPlaying = nowPlaying?.toDto(),
        queue = queue.map { it.toDto() },
        settings = settings,
        guestCount = guestsByToken.size,
        maxGuests = MAX_GUESTS,
    )

    private fun emit() {
        repository.save(
            PersistedRoom(
                settings = settings,
            ),
        )
        _snapshot.value = buildSnapshot()
    }

    private fun newHostPin(): String = (100_000..999_999).random().toString()

    private fun newRoomCode(): String = buildString {
        repeat(ROOM_CODE_LENGTH) {
            append(ROOM_CODE_ALPHABET.random())
        }
    }

    private data class CachedVideo(
        val candidate: SongCandidate,
        val expiresAt: Long,
    )

    private data class SearchCursor(
        val guestId: String,
        val query: String,
        val continuation: String,
        val expiresAt: Long,
    )

    companion object {
        const val MAX_GUESTS = 20
        const val MAX_SONGS_PER_GUEST = 4
        const val MAX_QUEUE = 50
        const val MAX_SEARCHES_PER_MINUTE = 10
        const val MAX_SUGGESTIONS_PER_MINUTE = 60
        private const val HOST_OWNER_ID = "host"
        private const val VIDEO_TTL_MS = 60 * 60 * 1000L
        private const val SEARCH_CURSOR_TTL_MS = 10 * 60 * 1000L
        private const val ROOM_CODE_LENGTH = 6
        private const val ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    }
}
