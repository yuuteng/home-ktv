package homektv.core

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerTest {
    private val search = FakeSearch()
    private val store = MemoryStore()

    private fun withServer(block: suspend ApplicationTestBuilder.(Engine) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = Engine(scope, FakeProvider(), FakePlayer(), store)
        val charts = Charts(Files.createTempDirectory("ktv").toFile(), { store.history() }, { error("offline") })
        val pages = mapOf("index.html" to "<html>点歌</html>", "assets/app.js" to "js")
        application { ktvModule(ServerDeps(engine, search, charts, store, { pages[it]?.toByteArray() })) }
        try { block(engine) } finally { scope.cancel() }
    }

    private suspend fun Engine.await(condition: (AppState) -> Boolean): AppState {
        withTimeout(5000) { while (!condition(state.value)) delay(10) }
        return state.value
    }

    private fun addBody(id: String, next: Boolean = false) =
        """{"song":{"videoId":"$id","title":"歌 $id"},"by":"阿雯","next":$next}"""

    @Test fun `adding a song over http starts it and reports state`() = withServer { engine ->
        val res = client.post("/api/queue") { contentType(ContentType.Application.Json); setBody(addBody("aaaaaaaaaaa")) }
        assertEquals(HttpStatusCode.OK, res.status)
        engine.await { it.now?.phase == Phase.PLAYING }
        val state = KtvJson.parseToJsonElement(client.get("/api/state").bodyAsText()).jsonObject
        assertEquals("阿雯", state.getValue("now").jsonObject.getValue("item").jsonObject.getValue("by").jsonPrimitive.content)
    }

    @Test fun `queue endpoints reorder and delete`() = withServer { engine ->
        listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc").forEach {
            client.post("/api/queue") { contentType(ContentType.Application.Json); setBody(addBody(it)) }
        }
        val queue = engine.await { it.queue.size == 2 }.queue
        client.post("/api/queue/${queue[1].id}/top")
        assertEquals("ccccccccccc", engine.await { it.queue.first().id == queue[1].id }.queue.first().song.videoId)
        client.delete("/api/queue/${queue[1].id}")
        assertEquals(1, engine.await { it.queue.size == 1 }.queue.size)
        client.post("/api/player/pitch") { contentType(ContentType.Application.Json); setBody("""{"value":2}""") }
        assertEquals(2, engine.await { it.pitch == 2 }.pitch)
        client.post("/api/player/skip")
        assertEquals("bbbbbbbbbbb", engine.await { it.now?.item?.song?.videoId == "bbbbbbbbbbb" }.now!!.item.song.videoId)
    }

    @Test fun `a key change meant for an earlier song is ignored`() = withServer { engine ->
        client.post("/api/queue") { contentType(ContentType.Application.Json); setBody(addBody("aaaaaaaaaaa")) }
        val now = engine.await { it.now?.phase == Phase.PLAYING }.now!!.item.id
        client.post("/api/player/pitch") { contentType(ContentType.Application.Json); setBody("""{"value":3,"item":"$now"}""") }
        assertEquals(3, engine.await { it.pitch == 3 }.pitch)
        client.post("/api/player/pitch") { contentType(ContentType.Application.Json); setBody("""{"value":-2,"item":"some-earlier-song"}""") }
        assertEquals(3, engine.state.value.pitch)
    }

    @Test fun `bad input is rejected with 400`() = withServer {
        val bad = client.post("/api/queue") { contentType(ContentType.Application.Json); setBody(addBody("short")) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val garbage = client.post("/api/queue") { contentType(ContentType.Application.Json); setBody("{") }
        assertEquals(HttpStatusCode.BadRequest, garbage.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/nope").status)
    }

    @Test fun `search appends the mode keyword and returns tagged results`() = withServer {
        val body = KtvJson.parseToJsonElement(client.get("/api/search?q=晴天&mode=伴奏").bodyAsText()).jsonObject
        assertEquals("晴天 伴奏", body.getValue("query").jsonPrimitive.content)
        assertEquals(listOf("晴天 伴奏"), search.queries)
        assertEquals(1, body.getValue("results").jsonArray.size)
        assertEquals("[]", client.get("/api/search?q=").bodyAsText().let { KtvJson.parseToJsonElement(it).jsonObject.getValue("results").toString() })
    }

    @Test fun `charts and history are served`() = withServer {
        val list = KtvJson.parseToJsonElement(client.get("/api/charts").bodyAsText()).jsonArray
        assertTrue(list.any { it.jsonObject.getValue("id").jsonPrimitive.content == "classics" })
        val classics = KtvJson.parseToJsonElement(client.get("/api/charts/classics").bodyAsText()).jsonObject
        assertEquals(50, classics.getValue("entries").jsonArray.size)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/charts/nope").status)
        assertEquals(HttpStatusCode.OK, client.get("/api/history").status)
    }

    @Test fun `the page is served with a fallback for app routes`() = withServer {
        assertTrue("点歌" in client.get("/").bodyAsText())
        assertTrue("点歌" in client.get("/queue").bodyAsText())
        assertEquals("js", client.get("/assets/app.js").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.get("/assets/missing.js").status)
    }

    @Test fun `websocket pushes a snapshot on connect and after changes`() = withServer { engine ->
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/ws") {
            val first = (incoming.receive() as Frame.Text).readText()
            assertTrue("\"type\":\"state\"" in first)
            engine.add(song("z"), "老王")
            val seen = StringBuilder()
            withTimeout(5000) {
                while ("老王" !in seen) seen.append((incoming.receive() as Frame.Text).readText())
            }
            assertTrue("\"type\":\"notice\"" in seen || "老王" in seen)
        }
    }
}
