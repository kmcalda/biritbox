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
    fun capsRoomAtTenGuests() {
        val service = service()
        repeat(10) { index ->
            service.joinGuest("Guest $index")
        }
        val error = assertThrows(BiritBoxException::class.java) {
            service.joinGuest("Guest 11")
        }
        assertEquals(409, error.code)
        assertEquals(10, service.snapshot.value.guestCount)
    }

    @Test
    fun capsGuestAtThreeQueuedSongs() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        service.search(guest, "test")
        repeat(3) { service.addSong(guest, candidate.videoId) }
        val error = assertThrows(BiritBoxException::class.java) {
            service.addSong(guest, candidate.videoId)
        }
        assertEquals(409, error.code)
        assertEquals(3, service.snapshot.value.queue.size)
    }

    @Test
    fun hostCanReorderAndRemoveSongs() = runBlocking {
        val service = service()
        val guest = service.joinGuest("Ana").token.let(service::requireGuest)
        service.search(guest, "test")
        service.addSong(guest, candidate.videoId)
        service.addSong(guest, candidate.videoId)
        val firstId = service.snapshot.value.queue.first().id
        service.hostMove(firstId, 1)
        assertEquals(2, service.snapshot.value.queue.size)
        service.hostRemove(firstId)
        assertEquals(1, service.snapshot.value.queue.size)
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
    fun hostPinPersistsAcrossRestart() {
        val store = FakeStore()
        val first = service(store)
        val pin = first.currentHostPin()
        val second = service(store)
        assertEquals(pin, second.currentHostPin())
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
        override suspend fun extract(videoId: String): ResolvedStream =
            throw UnsupportedOperationException("not used in this test")
        override fun close() = Unit
    }
}
