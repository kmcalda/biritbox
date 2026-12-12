package com.biritbox.tv

import com.biritbox.tv.data.PersistedRoom
import com.biritbox.tv.data.RoomService
import com.biritbox.tv.data.RoomStore
import com.biritbox.tv.data.SongCandidate
import com.biritbox.tv.media.ResolvedStream
import com.biritbox.tv.media.YouTubeGateway
import com.biritbox.tv.util.BiritBoxException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomServiceTest {
    private val candidate = SongCandidate(
        videoId = "dQw4w9WgXcQ",
        title = "Test Karaoke",
        channel = "Karaoke Channel",
        thumbnailUrl = "https://example.test/thumb.jpg",
        durationSeconds = 200,
    )

    @Test
    fun capsRoomAtTwentyGuests() {
        val service = service()
        repeat(20) { index ->
            service.joinGuest("Guest $index")
        }
        val error = assertThrows(BiritBoxException::class.java) {
            service.joinGuest("Guest 21")
        }
        assertEquals(409, error.code)
        assertEquals(20, service.snapshot.value.guestCount)
    }

    @Test
    fun capsGuestAtFourQueuedSongs() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        service.search(guest, "test")
        repeat(4) { service.addSong(guest, candidate.videoId) }
        val error = assertThrows(BiritBoxException::class.java) {
            service.addSong(guest, candidate.videoId)
        }
        assertEquals(409, error.code)
        assertEquals(4, service.snapshot.value.queue.size)
    }

    @Test
    fun hostCanRemoveSongsFromRotation() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        service.search(guest, "test")
        service.addSong(guest, candidate.videoId)
        service.addSong(guest, candidate.videoId)
        val firstId = service.snapshot.value.queue.first().id
        assertEquals(2, service.snapshot.value.queue.size)
        service.hostRemove(firstId)
        assertEquals(1, service.snapshot.value.queue.size)
    }

    @Test
    fun rotatesTwoSongsPerGuest() = runBlocking {
        val service = service()
        val ana = service.joinGuest("Ana").token.let(service::requireGuest)
        val ben = service.joinGuest("Ben").token.let(service::requireGuest)
        service.search(ana, "test")
        repeat(3) { service.addSong(ana, candidate.videoId) }
        service.search(ben, "test")
        repeat(4) { service.addSong(ben, candidate.videoId) }

        val order = service.snapshot.value.queue.map { it.addedBy }
        assertEquals(listOf("Ana", "Ana", "Ben", "Ben", "Ana", "Ben", "Ben"), order)
    }

    @Test
    fun hostCanShuffleTheQueue() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        service.search(guest, "test")
        repeat(4) { service.addSong(guest, candidate.videoId) }
        val ids = service.snapshot.value.queue.map { it.id }.toSet()

        service.hostShuffle()

        val shuffled = service.snapshot.value.queue
        assertEquals(4, shuffled.size)
        assertEquals(ids, shuffled.map { it.id }.toSet())
    }

    @Test
    fun removingASongResequencesTheRotation() = runBlocking {
        val service = service()
        val ana = service.joinGuest("Ana").token.let(service::requireGuest)
        val ben = service.joinGuest("Ben").token.let(service::requireGuest)
        service.search(ana, "test")
        repeat(3) { service.addSong(ana, candidate.videoId) }
        service.search(ben, "test")
        repeat(4) { service.addSong(ben, candidate.videoId) }

        service.hostRemove(service.snapshot.value.queue.first().id)

        val order = service.snapshot.value.queue.map { it.addedBy }
        assertEquals(listOf("Ana", "Ana", "Ben", "Ben", "Ben", "Ben"), order)
    }

    @Test
    fun guestCanFetchSearchSuggestions() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        assertEquals(
            listOf("bohemian karaoke", "bohemian duet"),
            service.suggest(guest, "bohemian"),
        )
    }

    @Test
    fun guestCanSkipOnlyTheirCurrentSong() = runBlocking {
        val service = service()
        val ana = service.joinGuest("Ana").token.let(service::requireGuest)
        val ben = service.joinGuest("Ben").token.let(service::requireGuest)
        service.search(ana, "test")
        service.addSong(ana, candidate.videoId)
        service.search(ben, "test")
        service.addSong(ben, candidate.videoId)

        val current = service.startNext()
        assertEquals("Ana", current?.addedBy)
        assertTrue(service.canGuestSkip(ana))
        assertTrue(!service.canGuestSkip(ben))
    }

    @Test
    fun guestCanOnlyRemoveOwnSong() = runBlocking {
        val service = service()
        val ana = service.joinGuest("Ana").token.let(service::requireGuest)
        val ben = service.joinGuest("Ben").token.let(service::requireGuest)
        service.search(ana, "test")
        service.addSong(ana, candidate.videoId)
        val itemId = service.snapshot.value.queue.first().id
        val error = assertThrows(BiritBoxException::class.java) {
            service.removeOwnSong(ben, itemId)
        }
        assertEquals(403, error.code)
        service.removeOwnSong(ana, itemId)
        assertTrue(service.snapshot.value.queue.isEmpty())
    }

    @Test
    fun leavingFreesAGuestSlot() {
        val service = service()
        val guests = (0 until 10).map { service.joinGuest("Guest $it").token.let(service::requireGuest) }
        service.leaveGuest(guests.first())
        assertEquals(9, service.snapshot.value.guestCount)
        service.joinGuest("Replacement")
        assertEquals(10, service.snapshot.value.guestCount)
    }

    @Test
    fun hostCanClearGuestSessions() {
        val service = service()
        repeat(3) { service.joinGuest("Guest $it") }
        service.hostClearGuests()
        assertEquals(0, service.snapshot.value.guestCount)
    }

    @Test
    fun lockedRoomRejectsNewGuests() {
        val service = service()
        service.hostSetJoinsLocked(true)
        val error = assertThrows(BiritBoxException::class.java) {
            service.joinGuest("Ana")
        }
        assertEquals(403, error.code)
    }

    @Test
    fun hostPinIsSixDigitsAndGuardsHostActions() {
        val service = service()
        val pin = service.currentHostPin()
        assertEquals(6, pin.length)
        assertTrue(pin.all(Char::isDigit))
        val error = assertThrows(BiritBoxException::class.java) {
            service.requireHostPin("000000")
        }
        assertEquals(401, error.code)
        service.requireHostPin(pin)
    }

    @Test
    fun hostPinChangesOnRestart() {
        val store = FakeStore()
        val first = service(store)
        val second = service(store)
        assertTrue(first.currentHostPin() != second.currentHostPin())
    }

    @Test
    fun roomCodeChangesOnRestart() {
        val store = FakeStore()
        val first = service(store)
        val second = service(store)
        assertTrue(first.currentCode() != second.currentCode())
    }

    @Test
    fun songsResetWhenServiceRestarts() = runBlocking {
        val store = FakeStore()
        val first = service(store)
        val guest = first.joinGuest("Ana").token.let(first::requireGuest)
        first.search(guest, "test")
        first.addSong(guest, candidate.videoId)
        first.startNext()

        val second = service(store)
        assertEquals(null, second.snapshot.value.nowPlaying)
        assertTrue(second.snapshot.value.queue.isEmpty())
    }

    @Test
    fun hostCanAddSongsWithoutTheGuestLimit() = runBlocking {
        val service = service()
        service.hostSearch("test")
        repeat(4) { service.hostAddSong(candidate.videoId) }
        assertEquals(4, service.snapshot.value.queue.size)
        assertEquals("Host", service.snapshot.value.queue.first().addedBy)
    }

    private fun service(store: RoomStore = FakeStore()): RoomService {
        return RoomService(store, FakeGateway(candidate))
    }

    private class FakeStore : RoomStore {
        private var room: PersistedRoom? = null
        override fun load(): PersistedRoom? = room
        override fun save(room: PersistedRoom) {
            this.room = room
        }
    }

    private class FakeGateway(private val candidate: SongCandidate) : YouTubeGateway {
        override suspend fun search(query: String): List<SongCandidate> = listOf(candidate)
        override suspend fun suggest(query: String): List<String> =
            listOf("$query karaoke", "$query duet")
        override suspend fun extract(videoId: String): ResolvedStream =
            throw UnsupportedOperationException("not used in this test")
        override fun close() = Unit
    }
}
