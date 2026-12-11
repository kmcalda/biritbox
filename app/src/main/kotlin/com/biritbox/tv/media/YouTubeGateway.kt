package com.biritbox.tv.media

import com.biritbox.tv.data.SongCandidate
import com.biritbox.tv.util.BiritBoxException
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

interface YouTubeGateway {
    suspend fun search(query: String): List<SongCandidate>
    suspend fun extract(videoId: String): ResolvedStream
    fun close()
}

class InnerTubeYouTubeGateway : YouTubeGateway {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    private val innerTube = InnerTube(httpClient = httpClient)
    private val streamResolver = NewPipeStreamResolver()
    private val searchCache = ConcurrentHashMap<String, CachedSearch>()

    override suspend fun search(query: String): List<SongCandidate> {
        val key = query.trim().lowercase()
        searchCache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let {
            return it.results
        }

        val fullQuery = if (query.contains("karaoke", ignoreCase = true)) query else "$query karaoke"
        val responseText = innerTube.search(YouTubeClient.WEB, query = fullQuery).bodyAsText()
        val renderers = mutableListOf<JsonObject>()
        collectVideoRenderers(json.parseToJsonElement(responseText), renderers)

        val seen = HashSet<String>()
        val results = renderers.mapNotNull { renderer ->
            parseVideo(renderer)?.takeIf { seen.add(it.videoId) }
        }.take(MAX_RESULTS)

        searchCache[key] = CachedSearch(results, System.currentTimeMillis() + SEARCH_TTL_MS)
        return results
    }

    override suspend fun extract(videoId: String): ResolvedStream =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            streamResolver.resolve(videoId)
        }

    override fun close() {
        try {
            innerTube.close()
        } catch (_: Throwable) {
            // Best effort during process shutdown.
        }
        try {
            httpClient.close()
        } catch (_: Throwable) {
            // Best effort during process shutdown.
        }
    }

    private fun parseVideo(renderer: JsonObject): SongCandidate? {
        val videoId = renderer.string("videoId") ?: return null
        if (!VIDEO_ID.matches(videoId)) return null
        if (renderer["upcomingEventData"] != null) return null

        val title = renderer.text("title")?.trim().orEmpty()
        val channel = renderer.text("ownerText")?.trim().orEmpty()
        val durationText = renderer.text("lengthText")?.trim().orEmpty()
        val duration = parseDuration(durationText) ?: return null
        val thumbnail = renderer.thumbnails() ?: "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

        if (!KaraokeFilter.isKaraoke(title, channel, duration)) return null

        return SongCandidate(
            videoId = videoId,
            title = title,
            channel = channel,
            thumbnailUrl = thumbnail,
            durationSeconds = duration,
        )
    }

    private fun collectVideoRenderers(element: JsonElement, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                (element["videoRenderer"] as? JsonObject)?.let(out::add)
                (element["videoWithContextRenderer"] as? JsonObject)?.let(out::add)
                element.values.forEach { collectVideoRenderers(it, out) }
            }

            is JsonArray -> element.forEach { collectVideoRenderers(it, out) }
            else -> Unit
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.text(key: String): String? {
        val value = this[key] as? JsonObject ?: return null
        (value["simpleText"] as? JsonPrimitive)?.contentOrNull?.let { return it }
        val runs = value["runs"] as? JsonArray ?: return null
        return runs.joinToString("") { run ->
            ((run as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty()
        }.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.thumbnails(): String? {
        val thumbnails = (this["thumbnail"] as? JsonObject)?.get("thumbnails") as? JsonArray ?: return null
        return (thumbnails.lastOrNull() as? JsonObject)?.string("url")
    }

    private fun parseDuration(text: String): Int? {
        if (text.isBlank()) return null
        val parts = text.split(':')
        if (parts.size !in 2..3) return null
        val numbers = parts.map { it.trim().toIntOrNull() ?: return null }
        return when (numbers.size) {
            2 -> numbers[0] * 60 + numbers[1]
            3 -> numbers[0] * 3600 + numbers[1] * 60 + numbers[2]
            else -> null
        }
    }

    private data class CachedSearch(
        val results: List<SongCandidate>,
        val expiresAt: Long,
    )

    private companion object {
        const val MAX_RESULTS = 15
        const val SEARCH_TTL_MS = 10 * 60 * 1000L
        val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    }
}
