package com.biritbox.tv.server

import android.content.res.AssetManager
import com.biritbox.tv.data.AddSongRequest
import com.biritbox.tv.data.ApiError
import com.biritbox.tv.data.Guest
import com.biritbox.tv.data.HostCommand
import com.biritbox.tv.data.HostSnapshot
import com.biritbox.tv.data.JoinRequest
import com.biritbox.tv.data.JoinResponse
import com.biritbox.tv.data.RoomService
import com.biritbox.tv.data.RoomSnapshot
import com.biritbox.tv.data.WsEvent
import com.biritbox.tv.ui.qrPngBytes
import com.biritbox.tv.update.UpdateState
import com.biritbox.tv.util.BiritBoxException
import com.biritbox.tv.util.RoomCodeMismatchException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.send
import java.io.IOException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BiritBoxServer(
    private val assets: AssetManager,
    private val roomService: RoomService,
    private val hostControls: HostControls,
    val port: Int = 8080,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var engine: EmbeddedServer<*, *>? = null
    var startupError: String? = null
        private set

    fun start() {
        if (engine != null) return
        try {
            engine = embeddedServer(CIO, host = "0.0.0.0", port = port) {
                module()
            }.start(wait = false)
        } catch (error: Throwable) {
            startupError = error.message ?: error.javaClass.simpleName
        }
    }

    fun stop() {
        try {
            engine?.stop(500, 1_000)
        } catch (_: Throwable) {
            // Best effort during process shutdown.
        }
        engine = null
    }

    private fun Application.module() {
        install(ContentNegotiation) {
            json(json)
        }
        install(WebSockets)
        install(StatusPages) {
            exception<BiritBoxException> { call, cause ->
                call.respond(HttpStatusCode.fromValue(cause.code), ApiError(cause.message))
            }
            exception<RoomCodeMismatchException> { call, _ ->
                call.respond(HttpStatusCode.NotFound, ApiError("Room not found"))
            }
            exception<IOException> { call, cause ->
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError(cause.message ?: "Network error"),
                )
            }
            exception<Throwable> { call, cause ->
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiError(cause.message ?: "Something went wrong"),
                )
            }
        }

        routing {
            get("/") { call.respondText(indexHtml(), ContentType.Text.Html) }
            get("/join/{code}") { call.respondText(indexHtml(), ContentType.Text.Html) }
            get("/room/{code}") { call.respondText(indexHtml(), ContentType.Text.Html) }

            get("/app.js") {
                call.respondBytes(assetBytes("web/app.js"), ContentType.Text.JavaScript)
            }
            get("/style.css") {
                call.respondBytes(assetBytes("web/style.css"), ContentType("text", "css"))
            }
            get("/icon.png") {
                call.respondBytes(assetBytes("web/icon.png"), ContentType.Image.PNG)
            }
            get("/logo.png") {
                call.respondBytes(assetBytes("web/logo.png"), ContentType.Image.PNG)
            }
            get("/host") {
                call.noCache()
                call.respondText(hostHtml(), ContentType.Text.Html)
            }
            get("/host/") {
                call.noCache()
                call.respondText(hostHtml(), ContentType.Text.Html)
            }
            get("/host.js") {
                call.noCache()
                call.respondBytes(assetBytes("web/host.js"), ContentType.Text.JavaScript)
            }
            get("/host.css") {
                call.noCache()
                call.respondBytes(assetBytes("web/host.css"), ContentType("text", "css"))
            }
            get("/health") { call.respondText("ok") }

            get("/api/rooms/{code}") {
                val code = call.roomCode()
                call.respond(roomResponse(code, call.optionalGuest()))
            }

            post("/api/rooms/{code}/join") {
                val code = call.roomCode()
                roomService.requireCode(code)
                val request = call.receive<JoinRequest>()
                val joined = roomService.joinGuest(request.name)
                val guest = roomService.requireGuest(joined.token)
                call.respond(joined.copy(room = roomResponse(code, guest)))
            }

            get("/api/rooms/{code}/search") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                val query = call.request.queryParameters["q"].orEmpty()
                val cursor = call.request.queryParameters["cursor"]
                call.respond(roomService.searchPage(guest, query, cursor))
            }

            get("/api/rooms/{code}/suggest") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                val query = call.request.queryParameters["q"].orEmpty()
                call.respond(roomService.suggest(guest, query))
            }

            post("/api/rooms/{code}/queue") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                val request = call.receive<AddSongRequest>()
                hostControls.addGuestSong(guest, request.videoId)
                hostControls.autoPlayIfIdle()
                call.respond(roomResponse(code, guest))
            }

            delete("/api/rooms/{code}/queue/{itemId}") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                val itemId = call.parameters["itemId"].orEmpty()
                roomService.removeOwnSong(guest, itemId)
                call.respond(roomResponse(code, guest))
            }

            delete("/api/rooms/{code}/guest") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                roomService.leaveGuest(guest)
                call.respond(roomResponse(code, null))
            }

            post("/api/rooms/{code}/skip") {
                val code = call.roomCode()
                val guest = call.requireGuest(code)
                if (!roomService.canGuestSkip(guest)) {
                    throw BiritBoxException("Only the singer can skip", 403)
                }
                hostControls.skip()
                call.respond(roomResponse(code, guest))
            }

            get("/api/rooms/{code}/qr.png") {
                call.roomCode()
                call.respondBytes(
                    qrPngBytes(hostControls.joinUrl(), 640),
                    ContentType.Image.PNG,
                )
            }

            get("/api/host/state") {
                call.requireHost()
                call.respond(hostSnapshot())
            }

            get("/api/host/search") {
                call.requireHost()
                val query = call.request.queryParameters["q"].orEmpty()
                call.respond(roomService.hostSearch(query))
            }

            post("/api/host/command") {
                call.requireHost()
                val command = call.receive<HostCommand>()
                handleHostCommand(command)
                call.respond(hostSnapshot())
            }

            get("/api/host/qr.png") {
                call.requireHost()
                call.respondBytes(
                    qrPngBytes(hostControls.joinUrl(), 640),
                    ContentType.Image.PNG,
                )
            }

            webSocket("/ws/{code}") {
                val code = call.roomCode()
                roomService.requireCode(code)
                val token = call.request.queryParameters["token"].orEmpty()
                val guest = roomService.requireGuest(token)
                try {
                    combine(
                        roomService.snapshot,
                        hostControls.playbackStatusFlow(),
                        hostControls.playbackProgressFlow(),
                    ) { snapshot, status, progress ->
                        Triple(snapshot, status, progress)
                    }.collect { (snapshot, status, progress) ->
                        val event = WsEvent(
                            type = "snapshot",
                            room = snapshot.copy(
                                canSkip = roomService.canGuestSkip(guest),
                                playback = status.name,
                                playbackPositionMs = progress.positionMs,
                                playbackDurationMs = progress.durationMs,
                                guestIsSinging = roomService.canGuestSkip(guest),
                                guestSongsAhead = roomService.songsAhead(guest),
                                appVersion = hostControls.currentVersionName(),
                            ),
                        )
                        send(Frame.Text(json.encodeToString(event)))
                    }
                } catch (error: Throwable) {
                    android.util.Log.w("BiritBoxServer", "WebSocket closed", error)
                }
            }
        }
    }

    private fun handleHostCommand(command: HostCommand) {
        when (command.command) {
            "play_pause" -> hostControls.playPause()
            "skip" -> hostControls.skip()
            "stop" -> hostControls.stopCurrent()
            "clear_queue" -> hostControls.clearQueue()
            "shuffle_queue" -> hostControls.shuffleQueue()
            "remove" -> hostControls.removeQueueItem(requireItemId(command))
            "set_qr" -> hostControls.setQrVisible(
                command.visible ?: throw BiritBoxException("visible is required", 400),
            )
            "set_lock" -> hostControls.setJoinsLocked(
                command.locked ?: throw BiritBoxException("locked is required", 400),
            )
            "clear_guests" -> hostControls.clearGuests()
            "show_queue" -> hostControls.showQueuePanel()
            "check_updates" -> hostControls.checkForUpdates()
            "install_update" -> hostControls.installUpdate()
            "set_countdown_paused" -> hostControls.setCountdownPaused(
                command.paused ?: throw BiritBoxException("paused is required", 400),
            )
            "add_song" -> {
                hostControls.hostAddSong(
                    command.videoId ?: throw BiritBoxException("videoId is required", 400),
                )
                hostControls.autoPlayIfIdle()
            }
            else -> throw BiritBoxException("Unknown host command", 400)
        }
    }

    private fun requireItemId(command: HostCommand): String =
        command.itemId?.takeIf { it.isNotBlank() }
            ?: throw BiritBoxException("itemId is required", 400)

    private fun hostSnapshot(): HostSnapshot {
        val progress = hostControls.playbackProgress()
        val update = hostControls.updateState()
        val manifest = when (update) {
            is UpdateState.Available -> update.manifest
            is UpdateState.Downloading -> update.manifest
            is UpdateState.Ready -> update.manifest
            is UpdateState.NeedsPermission -> update.manifest
            is UpdateState.Installing -> update.manifest
            is UpdateState.Failed -> update.manifest
            else -> null
        }
        return HostSnapshot(
            room = roomService.snapshot.value,
            playback = hostControls.playbackStatus().name,
            playbackError = hostControls.playbackError(),
            playbackPositionMs = progress.positionMs,
            playbackDurationMs = progress.durationMs,
            phase = hostControls.currentPhase(),
            countdownSeconds = hostControls.countdownSeconds(),
            countdownPaused = hostControls.isCountdownPaused(),
            joinUrl = hostControls.joinUrl(),
            hostPin = roomService.currentHostPin(),
            currentVersionCode = hostControls.currentVersionCode(),
            currentVersionName = hostControls.currentVersionName(),
            updateState = when (update) {
                is UpdateState.Idle -> "IDLE"
                is UpdateState.Checking -> "CHECKING"
                is UpdateState.UpToDate -> "UP_TO_DATE"
                is UpdateState.Available -> "AVAILABLE"
                is UpdateState.Downloading -> "DOWNLOADING"
                is UpdateState.Ready -> "READY"
                is UpdateState.NeedsPermission -> "NEEDS_PERMISSION"
                is UpdateState.Installing -> "INSTALLING"
                is UpdateState.Failed -> "FAILED"
            },
            updateVersionCode = manifest?.versionCode ?: 0,
            updateVersionName = manifest?.versionName,
            updateNotes = manifest?.notes,
            updateProgress = (update as? UpdateState.Downloading)?.progress ?: 0,
            updateError = (update as? UpdateState.Failed)?.message,
        )
    }

    private fun ApplicationCall.roomCode(): String =
        parameters["code"]?.uppercase()?.also(roomService::requireCode)
            ?: throw BiritBoxException("Room code missing", 400)

    private fun ApplicationCall.requireGuest(code: String): Guest {
        roomService.requireCode(code)
        val token = request.headers["Authorization"]
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: request.queryParameters["token"]
            ?: throw BiritBoxException("Join the room first", 401)
        return roomService.requireGuest(token)
    }

    private fun ApplicationCall.requireHost() {
        val pin = request.headers["X-Host-Pin"]
            ?: request.queryParameters["pin"]
        roomService.requireHostPin(pin)
    }

    /** Optional guest auth for public room reads and guest command responses. */
    private fun ApplicationCall.optionalGuest(): Guest? {
        val token = request.headers["Authorization"]
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: request.queryParameters["token"]
            ?: return null
        return runCatching { roomService.requireGuest(token) }.getOrNull()
    }

    private fun roomResponse(code: String, guest: Guest?): RoomSnapshot {
        val progress = hostControls.playbackProgress()
        return roomService.publicInfo(code).copy(
            canSkip = guest != null && roomService.canGuestSkip(guest),
            playback = hostControls.playbackStatus().name,
            playbackPositionMs = progress.positionMs,
            playbackDurationMs = progress.durationMs,
            guestIsSinging = guest != null && roomService.canGuestSkip(guest),
            guestSongsAhead = guest?.let { roomService.songsAhead(it) },
            appVersion = hostControls.currentVersionName(),
        )
    }

    private fun indexHtml(): String = assetText("web/index.html")

    private fun hostHtml(): String = assetText("web/host.html")

    private fun ApplicationCall.noCache() {
        response.headers.append(HttpHeaders.CacheControl, "no-cache")
    }

    private fun assetText(path: String): String =
        assets.open(path).bufferedReader().use { it.readText() }

    private fun assetBytes(path: String): ByteArray =
        assets.open(path).use { it.readBytes() }
}
