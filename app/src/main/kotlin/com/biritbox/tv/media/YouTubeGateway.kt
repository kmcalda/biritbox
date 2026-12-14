package com.biritbox.tv.media

import com.biritbox.tv.data.SongCandidate
import com.biritbox.tv.util.BiritBoxException
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

data class SearchPage(
    val results: List<SongCandidate>,
    val nextToken: String? = null,
)

interface YouTubeGateway {
    suspend fun search(query: String): List<SongCandidate>

    suspend fun searchPage(query: String, continuation: String? = null): SearchPage =
        SearchPage(search(query), nextToken = null)

    suspend fun suggest(query: String): List<String>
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
    private val suggestionCache = ConcurrentHashMap<String, CachedSuggestions>()

    override suspend fun search(query: String): List<SongCandidate> =
        searchPage(query).results

    override suspend fun searchPage(query: String, continuation: String?): SearchPage {
        val key = query.trim().lowercase()
        if (continuation == null) {
            searchCache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let {
                return it.page
            }
        }

        val fullQuery = if (query.contains("karaoke", ignoreCase = true)) query else "$query karaoke"
        val responseText = if (continuation == null) {
            innerTube.search(YouTubeClient.WEB, query = fullQuery).bodyAsText()
        } else {
            innerTube.search(
                YouTubeClient.WEB,
                query = fullQuery,
                continuation = continuation,
            ).bodyAsText()
        }
        val root = json.parseToJsonElement(responseText)
        val renderers = mutableListOf<JsonObject>()
        collectVideoRenderers(root, renderers)

        val seen = HashSet<String>()
        val results = renderers.mapNotNull { renderer ->
            parseVideo(renderer)?.takeIf { seen.add(it.videoId) }
        }.take(PAGE_SIZE)
        val nextToken = findContinuation(root)
        val page = SearchPage(results, nextToken = nextToken)

        if (continuation == null) {
            searchCache[key] = CachedSearch(page, System.currentTimeMillis() + SEARCH_TTL_MS)
        }
        return page
    }

    override suspend fun suggest(query: String): List<String> {
        val key = query.trim().lowercase()
        if (key.length < 2) return emptyList()
        suggestionCache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let {
            return it.items
        }

        val encoded = URLEncoder.encode(key, "UTF-8")
        val responseText = runCatching {
            httpClient.get("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=$encoded")
                .bodyAsText()
        }.getOrNull() ?: return emptyList()

        val suggestions = runCatching {
            json.parseToJsonElement(responseText)
                .jsonArray
                .getOrNull(1)
                ?.jsonArray
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.map { it.trim() }
                ?.filter { it.length in 2..80 }
                ?.distinct()
                ?.take(MAX_SUGGESTIONS)
                .orEmpty()
        }.getOrElse { emptyList() }

        suggestionCache[key] = CachedSuggestions(
            suggestions,
            System.currentTimeMillis() + SUGGESTION_TTL_MS,
        )
        return suggestions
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

    private fun findContinuation(root: JsonElement): String? {
        val preferred = mutableListOf<String>()
        val fallback = mutableListOf<String>()
        collectContinuationTokens(root, preferred, fallback, "root")
        return preferred.firstOrNull() ?: fallback.maxByOrNull { it.length }
    }

    private fun collectContinuationTokens(
        element: JsonElement,
        preferred: MutableList<String>,
        fallback: MutableList<String>,
        path: String,
    ) {
        when (element) {
            is JsonObject -> {
                (element["continuationCommand"] as? JsonObject)
                    ?.string("token")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        if (path.contains("continuationItemRenderer") && !path.contains("chipCloud")) {
                            preferred.add(it)
                        } else if (!path.contains("chipCloud") && !path.contains("searchHeaderRenderer")) {
                            fallback.add(it)
                        }
                    }
                (element["nextContinuationData"] as? JsonObject)
                    ?.string("continuation")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        if (path.contains("continuationItemRenderer") && !path.contains("chipCloud")) {
                            preferred.add(it)
                        } else if (!path.contains("chipCloud") && !path.contains("searchHeaderRenderer")) {
                            fallback.add(it)
                        }
                    }
                element.entries.forEach { (key, value) ->
                    collectContinuationTokens(value, preferred, fallback, "$path.$key")
                }
            }

            is JsonArray -> element.forEachIndexed { index, value ->
                collectContinuationTokens(value, preferred, fallback, "$path[$index]")
            }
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
        val page: SearchPage,
        val expiresAt: Long,
    )

    private data class CachedSuggestions(
        val items: List<String>,
        val expiresAt: Long,
    )

    private companion object {
        const val PAGE_SIZE = 15
        const val SEARCH_TTL_MS = 10 * 60 * 1000L
        const val MAX_SUGGESTIONS = 8
        const val SUGGESTION_TTL_MS = 60 * 1000L
        val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    }
}
