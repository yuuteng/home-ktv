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
import java.net.HttpURLConnection
import java.net.URI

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
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

    override fun execute(request: Request): Response {
        val conn = URI(request.url()).toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.requestMethod = request.httpMethod()
        conn.setRequestProperty("User-Agent", USER_AGENT)
        request.headers().forEach { (name, values) ->
            values.forEachIndexed { i, value -> if (i == 0) conn.setRequestProperty(name, value) else conn.addRequestProperty(name, value) }
        }
        val body = request.dataToSend()
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body) }
        }
        try {
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { it.readBytes().decodeToString() }.orEmpty()
            val headers = conn.headerFields.filterKeys { it != null }
            return Response(code, conn.responseMessage.orEmpty(), headers, text, conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }
}
