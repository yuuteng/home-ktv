package homektv.core

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

@Serializable data class AddRequest(val song: Song, val by: String = "", val next: Boolean = false)
@Serializable data class MoveRequest(val to: Int)
@Serializable data class ValueRequest(val value: Int)
@Serializable data class SearchResponse(val query: String, val results: List<Song>)
@Serializable data class HistoryResponse(val recent: List<Song>)
@Serializable data class ErrorResponse(val error: String)

/** Looks up a file of the phone web page by path, e.g. "index.html" or "assets/app.js". */
typealias WebAssets = (String) -> ByteArray?

class ServerDeps(
    val engine: Engine,
    val search: SongSearch,
    val charts: Charts,
    val store: Store,
    val assets: WebAssets,
    /** Finds a song's small picture stream or its sound stream for the phone preview. Null turns previews off. */
    val preview: (suspend (videoId: String, video: Boolean, fresh: Boolean) -> StreamChoice)? = null,
    /** The song cache, for the "clear downloaded songs" button. */
    val media: MediaProvider? = null,
)

val KtvJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun startServer(deps: ServerDeps, port: Int = 8080, host: String = "0.0.0.0"): EmbeddedServer<*, *> =
    embeddedServer(CIO, port = port, host = host) { ktvModule(deps) }.start(wait = false)

fun Application.ktvModule(deps: ServerDeps) {
    val engine = deps.engine

    install(ContentNegotiation) { json(KtvJson) }
    install(WebSockets)
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            val bad = cause is io.ktor.server.plugins.BadRequestException || cause is IllegalArgumentException
            call.respond(
                if (bad) HttpStatusCode.BadRequest else HttpStatusCode.InternalServerError,
                ErrorResponse(cause.message ?: cause::class.simpleName.orEmpty()),
            )
        }
    }

    routing {
        route("/api") {
            get("/state") { call.respond(engine.state.value) }

            get("/search") {
                val input = call.request.queryParameters["q"].orEmpty()
                val query = Tagger.buildQuery(input, call.request.queryParameters["mode"].orEmpty())
                if (query.isBlank()) call.respond(SearchResponse("", emptyList()))
                else call.respond(SearchResponse(query, deps.search.search(query)))
            }
            get("/suggest") {
                val q = call.request.queryParameters["q"].orEmpty()
                call.respond(runCatching { deps.search.suggest(q) }.getOrDefault(emptyList()))
            }

            get("/charts") { call.respond(deps.charts.list()) }
            get("/charts/{id}") {
                val detail = deps.charts.detail(call.parameters["id"].orEmpty())
                if (detail == null) call.respond(HttpStatusCode.NotFound, ErrorResponse("no such chart")) else call.respond(detail)
            }
            get("/history") { call.respond(HistoryResponse(deps.store.history().recent(20))) }

            post("/queue") {
                val req = call.receive<AddRequest>()
                require(Regex("[A-Za-z0-9_-]{11}").matches(req.song.videoId)) { "bad videoId" }
                call.respond(engine.add(req.song, req.by.trim().take(20), req.next))
            }
            delete("/queue/{id}") { engine.remove(call.parameters["id"].orEmpty()); call.respond(engine.state.value) }
            post("/queue/{id}/move") { engine.move(call.parameters["id"].orEmpty(), call.receive<MoveRequest>().to); call.respond(engine.state.value) }
            post("/queue/{id}/top") { engine.top(call.parameters["id"].orEmpty()); call.respond(engine.state.value) }
            post("/queue/shuffle") { engine.shuffle(); call.respond(engine.state.value) }
            post("/queue/clear") { engine.clear(); call.respond(engine.state.value) }

            post("/player/skip") { engine.skip(); call.respond(engine.state.value) }
            post("/player/pause") { engine.pause(); call.respond(engine.state.value) }
            post("/player/resume") { engine.resume(); call.respond(engine.state.value) }
            post("/player/restart") { engine.restart(); call.respond(engine.state.value) }
            post("/player/seek") { engine.seek(call.receive<ValueRequest>().value.toLong()); call.respond(engine.state.value) }
            post("/player/pitch") { engine.setPitch(call.receive<ValueRequest>().value); call.respond(engine.state.value) }
            post("/player/volume") { engine.setVolume(call.receive<ValueRequest>().value); call.respond(engine.state.value) }

            get("/cache") { call.respond(deps.media?.cacheInfo() ?: CacheInfo(0, 0)) }
            post("/cache/clear") { call.respond(deps.media?.clearCache() ?: CacheInfo(0, 0)) }

            // The phone cannot fetch YouTube's stream itself: the address only works from the
            // device that asked for it. So the TV passes the bytes along, range requests included
            // (iPhones refuse to play media from a server that ignores ranges). Picture and sound are
            // two requests, ?kind=video and ?kind=audio, because YouTube has no small file with both.
            get("/preview/{id}") {
                val id = call.parameters["id"].orEmpty()
                require(Regex("[A-Za-z0-9_-]{11}").matches(id)) { "bad videoId" }
                val resolve = deps.preview ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("preview is off"))
                val video = call.request.queryParameters["kind"] == "video"
                val asked = Regex("bytes=(\\d+)-(\\d*)").find(call.request.headers[HttpHeaders.Range].orEmpty())
                val from = asked?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val askedEnd = asked?.groupValues?.get(2)?.toLongOrNull()

                // YouTube answers a request for a whole file with an occasional 403 or a stalled
                // connection, but serves 1 MB pieces reliably. So whatever range the phone asks
                // for is fetched from YouTube piece by piece.
                fun pieceEnd(start: Long, last: Long?, size: Long = PREVIEW_PIECE) = minOf(start + size - 1, last ?: Long.MAX_VALUE)
                // The first piece is small so the phone gets its first bytes, and a picture, sooner.
                val firstEnd = pieceEnd(from, askedEnd, PREVIEW_FIRST_PIECE)
                var stream = resolve(id, video, false)
                var first = runCatching { fetchPiece(stream.url, from, firstEnd) }.getOrNull()
                if (first == null) {
                    // An address can be bad from the start; a new lookup usually gives a good one.
                    stream = resolve(id, video, true)
                    first = fetchPiece(stream.url, from, firstEnd)
                }
                val total = first.total
                val end = minOf(askedEnd ?: (total - 1), total - 1)
                var url = stream.url
                val head = first.bytes
                call.response.header(HttpHeaders.ContentRange, "bytes $from-$end/$total")
                call.response.header(HttpHeaders.AcceptRanges, "bytes")
                call.response.header(HttpHeaders.CacheControl, "no-store")
                val family = if (video) "video" else "audio"
                val type = ContentType.parse(if (stream.ext == "webm") "$family/webm" else "$family/mp4")
                call.respondOutputStream(type, HttpStatusCode.PartialContent, end - from + 1) {
                    write(head)
                    var next = from + head.size
                    while (next <= end) {
                        val piece = try {
                            fetchPiece(url, next, pieceEnd(next, end))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Mid-song the address stopped answering: carry on from a new one.
                            url = resolve(id, video, true).url
                            fetchPiece(url, next, pieceEnd(next, end))
                        }
                        write(piece.bytes)
                        next += piece.bytes.size
                    }
                }
            }

            // Unknown API paths must not fall through to the page fallback below.
            route("{...}") { handle { call.respond(HttpStatusCode.NotFound, ErrorResponse("not found")) } }
        }

        // Every phone gets whole snapshots: the state is small, so clients never have to cope
        // with missed or reordered deltas.
        webSocket("/ws") {
            val states = launch {
                engine.state.collect { s ->
                    send(Frame.Text(buildJsonObject { put("type", "state"); put("state", KtvJson.encodeToJsonElement(s)) }.toString()))
                }
            }
            val notices = launch {
                engine.notices.collect { n ->
                    send(Frame.Text(buildJsonObject { put("type", "notice"); put("notice", KtvJson.encodeToJsonElement(n)) }.toString()))
                }
            }
            try {
                for (frame in incoming) { /* phones only listen */ }
            } finally {
                states.cancel()
                notices.cancel()
            }
        }

        get("{path...}") {
            val path = call.parameters.getAll("path").orEmpty().joinToString("/").ifEmpty { "index.html" }
            if (".." in path) return@get call.respond(HttpStatusCode.BadRequest)
            val bytes = deps.assets(path)
            when {
                bytes != null -> {
                    // Vite puts a content hash in asset file names, so they can be cached for good.
                    if (path.startsWith("assets/")) call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
                    else call.response.header(HttpHeaders.CacheControl, "no-cache")
                    call.respondBytes(bytes, contentTypeOf(path))
                }
                // Any other path is a page inside the single-page app.
                '.' !in path.substringAfterLast('/') -> {
                    val index = deps.assets("index.html")
                    if (index != null) call.respondBytes(index, ContentType.Text.Html) else call.respondText("点歌页还没有构建", status = HttpStatusCode.NotFound)
                }
                else -> call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}

private const val PREVIEW_PIECE = 1024L * 1024
private const val PREVIEW_FIRST_PIECE = 256L * 1024

private class Piece(val bytes: ByteArray, val total: Long)

/** Fetches bytes [from]..[to] of a YouTube stream, trying a few times, and learns the full size. */
private suspend fun fetchPiece(url: String, from: Long, to: Long): Piece = withContext(Dispatchers.IO) {
    var failure: Exception? = null
    repeat(4) { attempt ->
        if (attempt > 0) kotlinx.coroutines.delay(300)
        val conn = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
        try {
            // Short timeouts: a piece that stalls is quicker to ask for again than to wait out.
            conn.connectTimeout = 4_000
            conn.readTimeout = 4_000
            conn.setRequestProperty("Range", "bytes=$from-$to")
            val code = conn.responseCode
            if (code != 206) error("YouTube answered $code")
            val total = conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: error("no size in the reply")
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) error("empty reply")
            return@withContext Piece(bytes, total)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        } finally {
            conn.disconnect()
        }
    }
    throw failure ?: IllegalStateException("preview failed")
}

private fun contentTypeOf(path: String): ContentType = when (path.substringAfterLast('.').lowercase()) {
    "html" -> ContentType.Text.Html
    "js", "mjs" -> ContentType.Text.JavaScript
    "css" -> ContentType.Text.CSS
    "json", "webmanifest" -> ContentType.Application.Json
    "svg" -> ContentType.Image.SVG
    "png" -> ContentType.Image.PNG
    "jpg", "jpeg" -> ContentType.Image.JPEG
    "ico" -> ContentType.parse("image/x-icon")
    "woff2" -> ContentType.parse("font/woff2")
    else -> ContentType.Application.OctetStream
}
