package homektv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * YouTube search through NewPipeExtractor. Search is used far more often than downloading, and
 * this runs in-process on the JVM, so it is much quicker than starting yt-dlp for every query.
 */
class NewPipeSearch : SongSearch {

    init { ensureNewPipe() }

    override suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("videos"), "")
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { item ->
            val id = videoId(item.url) ?: return@mapNotNull null
            // Live streams report no duration and cannot be downloaded as a song.
            if (item.duration <= 0) return@mapNotNull null
            Song(
                videoId = id,
                title = item.name.orEmpty(),
                channel = item.uploaderName.orEmpty(),
                durationSec = item.duration.toInt(),
                thumbnail = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                tag = Tagger.tag(item.name.orEmpty()),
            )
        }
    }

    override suspend fun suggest(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) emptyList() else ServiceList.YouTube.suggestionExtractor.suggestionList(query).take(8)
    }

    private fun videoId(url: String): String? =
        Regex("[?&]v=([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

}

@Volatile private var newPipeReady = false

/** NewPipeExtractor is set up once per process, whichever part of the app needs it first. */
@Synchronized
internal fun ensureNewPipe() {
    if (newPipeReady) return
    NewPipe.init(HttpDownloader, Localization("zh", "CN"), ContentCountry("TW"))
    newPipeReady = true
}

/** The HTTP client NewPipeExtractor asks its host to provide. */
private object HttpDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val body = request.dataToSend()
        val method = request.httpMethod()
        val call = okhttp3.Request.Builder().url(request.url())
            .method(method, body?.toRequestBody() ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody() else null)
            .header("User-Agent", Http.USER_AGENT)
        request.headers().forEach { (name, values) ->
            values.forEachIndexed { i, value -> if (i == 0) call.header(name, value) else call.addHeader(name, value) }
        }
        Http.client.newCall(call.build()).execute().use { reply ->
            return Response(reply.code, reply.message, reply.headers.toMultimap(), reply.body?.string().orEmpty(), reply.request.url.toString())
        }
    }
}
