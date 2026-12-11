package com.biritbox.tv

import com.biritbox.tv.media.InnerTubeYouTubeGateway
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in network smoke test. Run with BIRITBOX_LIVE_TEST=1 when checking whether
 * YouTube's private API still works. It is skipped in normal CI/offline runs.
 */
class LiveYouTubeSmokeTest {
    @Test
    fun searchReturnsKaraokeResults() = runBlocking {
        assumeTrue(System.getenv("BIRITBOX_LIVE_TEST") == "1")
        val gateway = InnerTubeYouTubeGateway()
        try {
            val results = gateway.search("Bohemian Rhapsody")
            println("Live search results: ${results.size}")
            results.take(3).forEach { println(" - ${it.videoId} ${it.title}") }
            assertTrue(results.isNotEmpty())
        } finally {
            gateway.close()
        }
    }

    @Test
    fun extractsPlayableStream() = runBlocking {
        assumeTrue(System.getenv("BIRITBOX_LIVE_TEST") == "1")
        val gateway = InnerTubeYouTubeGateway()
        try {
            val stream = gateway.extract("9Lxm0iSnKNc")
            println(
                "Stream: video=${stream.videoUrl.isNotBlank()} " +
                    "audio=${!stream.audioUrl.isNullOrBlank()} " +
                    "videoMime=${stream.videoMimeType} audioMime=${stream.audioMimeType}",
            )
            assertTrue(stream.videoUrl.isNotBlank())
        } finally {
            gateway.close()
        }
    }
}
