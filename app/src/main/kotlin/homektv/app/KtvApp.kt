package homektv.app

import android.app.Application
import android.util.Log
import homektv.core.Charts
import homektv.core.Engine
import homektv.core.JsonStore
import homektv.core.NewPipeSearch
import homektv.core.NewPipeStreams
import homektv.core.ServerDeps
import homektv.core.startServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

const val SERVER_PORT = 8080

/**
 * Owns everything that must outlive the activity: the queue engine, the player, the downloader
 * and the web server that phones connect to.
 */
class KtvApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var engine: Engine private set
    lateinit var player: ExoPlayerAdapter private set
    lateinit var store: JsonStore private set

    override fun onCreate() {
        super.onCreate()
        val data = File(filesDir, "data")
        store = JsonStore(data)
        player = ExoPlayerAdapter(this)
        val streams = NewPipeStreams()
        val provider = YtDlpProvider(this, scope, File(filesDir, "songs"), streams)
        engine = Engine(scope, provider, player, store)

        val charts = Charts(File(data, "charts"), { store.history() })
        val assets = { path: String -> runCatching { assets.open("web/$path").use { it.readBytes() } }.getOrNull() }
        runCatching { startServer(ServerDeps(engine, NewPipeSearch(), charts, store, assets, streams::preview, streams::hlsManifest, provider), SERVER_PORT) }
            .onFailure { Log.e("KtvApp", "could not start the web server on port $SERVER_PORT", it) }
    }
}

/** The TV's address on the home network, e.g. "192.168.1.159", or null when it is offline. */
fun lanAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.asSequence() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
}.getOrNull()
