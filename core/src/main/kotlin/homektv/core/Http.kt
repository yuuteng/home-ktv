package homektv.core

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * The one HTTP client for everything this app fetches from the internet.
 *
 * It connects over IPv4 only (when the host has an IPv4 address at all). YouTube ties a stream
 * address to the IP that asked for it, so the lookup and every later download must leave from
 * the same address. A device with both IPv4 and IPv6, like the TV, otherwise mixes the two:
 * that showed as sporadic "403" replies in the middle of a download. It also matters that the
 * home's IPv4 and IPv6 addresses are judged separately by YouTube's bot check; sticking to one
 * keeps the app on a single reputation.
 */
internal object Http {
    private object Ipv4Only : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            return all.filterIsInstance<Inet4Address>().ifEmpty { all }
        }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(Ipv4Only)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** Starts a GET. The caller must close the response, e.g. with `use`. */
    fun get(url: String, range: String? = null): Response {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        if (range != null) request.header("Range", range)
        return client.newCall(request.build()).execute()
    }

    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
}
