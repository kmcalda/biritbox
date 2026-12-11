package com.biritbox.tv.media

import com.biritbox.tv.util.BiritBoxException
import java.net.HttpURLConnection
import java.net.URL
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * NewPipeExtractor is used only for playback resolution. It returns progressive
 * or HLS URLs, unlike InnerTubeX's SABR bootstrap URLs which Media3 cannot
 * consume without a custom SABR data source.
 */
class NewPipeStreamResolver {
    private val downloader = JavaHttpDownloader()

    init {
        synchronized(NewPipe::class.java) {
            NewPipe.init(downloader)
        }
    }

    fun resolve(videoId: String): ResolvedStream {
        val info = try {
            StreamInfo.getInfo(
                ServiceList.YouTube,
                "https://www.youtube.com/watch?v=$videoId",
            )
        } catch (error: Exception) {
            throw BiritBoxException(
                error.message ?: "Could not resolve the video stream",
                422,
            )
        }

        val progressive = info.videoStreams
            .filter { !it.isVideoOnly() && it.content.isNotBlank() }
            .maxByOrNull { resolutionHeight(it) }

        if (progressive != null) {
            return ResolvedStream(
                videoUrl = progressive.content,
                videoMimeType = progressive.format?.mimeType,
                headers = playbackHeaders(),
            )
        }

        val hlsUrl = info.hlsUrl
        if (!hlsUrl.isBlank()) {
            return ResolvedStream(
                videoUrl = hlsUrl,
                videoMimeType = "application/vnd.apple.mpegurl",
                headers = playbackHeaders(),
            )
        }

        val video = info.videoOnlyStreams
            .filter { it.content.isNotBlank() }
            .maxByOrNull { resolutionHeight(it) }
        val audio = info.audioStreams
            .filter { it.content.isNotBlank() }
            .maxByOrNull { it.averageBitrate }

        if (video != null && audio != null) {
            return ResolvedStream(
                videoUrl = video.content,
                audioUrl = audio.content,
                videoMimeType = video.format?.mimeType,
                audioMimeType = audio.format?.mimeType,
                headers = playbackHeaders(),
            )
        }

        if (video != null) {
            return ResolvedStream(
                videoUrl = video.content,
                videoMimeType = video.format?.mimeType,
                headers = playbackHeaders(),
            )
        }

        throw BiritBoxException("No playable video stream was found", 422)
    }

    private fun resolutionHeight(stream: VideoStream): Int =
        stream.getResolution().substringBefore('p').toIntOrNull() ?: stream.height

    private fun playbackHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
        "Referer" to "https://www.youtube.com/",
        "Origin" to "https://www.youtube.com",
    )

    private class JavaHttpDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val connection = (URL(request.url()).openConnection() as HttpURLConnection).apply {
                requestMethod = request.httpMethod()
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 30_000
                useCaches = false
            }

            request.headers().forEach { (name, values) ->
                values.forEach { value -> connection.addRequestProperty(name, value) }
            }

            request.dataToSend()?.let { data ->
                connection.doOutput = true
                connection.outputStream.use { it.write(data) }
            }

            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val headers = connection.headerFields
                .filterKeys { it != null }
                .mapValues { it.value.orEmpty() }
            val latestUrl = connection.url?.toString()

            connection.disconnect()
            return Response(code, connection.responseMessage.orEmpty(), headers, body, latestUrl)
        }
    }
}
