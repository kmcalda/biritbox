package com.biritbox.tv

import com.biritbox.tv.media.KaraokeFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeFilterTest {
    @Test
    fun acceptsKaraokeArrangement() {
        assertTrue(
            KaraokeFilter.isKaraoke(
                title = "Bohemian Rhapsody (Karaoke Version)",
                channel = "Sing King",
                durationSeconds = 355,
            ),
        )
    }

    @Test
    fun acceptsInstrumentalAndMinusOne() {
        assertTrue(KaraokeFilter.isKaraoke("Ikaw - Minus One", "OPM Karaoke", 240))
        assertTrue(KaraokeFilter.isKaraoke("Someone Like You (Instrumental)", "Backing Track Co", 285))
    }

    @Test
    fun rejectsReactionsAndTutorials() {
        assertFalse(KaraokeFilter.isKaraoke("Karaoke reaction!!!", "Random Channel", 300))
        assertFalse(KaraokeFilter.isKaraoke("How to sing karaoke - lesson", "Teacher", 300))
    }

    @Test
    fun rejectsNonKaraokeAndBadDurations() {
        assertFalse(KaraokeFilter.isKaraoke("Bohemian Rhapsody (Official Video)", "Queen", 355))
        assertFalse(KaraokeFilter.isKaraoke("Karaoke shorts", "Channel", 30))
        assertFalse(KaraokeFilter.isKaraoke("Karaoke marathon", "Channel", 1500))
    }
}
