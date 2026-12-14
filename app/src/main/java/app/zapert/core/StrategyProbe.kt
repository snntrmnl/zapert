package app.zapert.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTPS checks for the strategy picker, made by the app itself: its traffic goes through the same
 * iptables rules as any other app. Like Flowseal's `test zapret.ps1`, with the same endpoints.
 *
 * A check passes when the server answers AND the body keeps coming: DPI here often lets a connection
 * start and freezes it after ~16-20 KB, so up to [READ_LIMIT] bytes are read (or the whole response).
 */
object StrategyProbe {
    val DEFAULT_TARGETS = listOf(
        "https://discord.com",
        "https://gateway.discord.gg",
        "https://cdn.discordapp.com",
        "https://updates.discord.com",
        "https://www.youtube.com",
        "https://youtu.be",
        "https://i.ytimg.com",
        "https://redirector.googlevideo.com",
        "https://www.google.com",
        "https://www.gstatic.com",
        "https://www.cloudflare.com",
        "https://cdnjs.cloudflare.com",
    )
    private const val READ_LIMIT = 128 * 1024
    /** One whole check, connect to the last byte read. */
    private const val TOTAL_MS = 8_000L
    /** Connect and a single read. */
    private const val STEP_MS = 4_000

    data class Hit(val ok: Boolean, val ms: Long)

    /** Our checks would go into the VPN tunnel, which zapert leaves alone: results would mean nothing. */
    fun vpnActive(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }.getOrDefault(false)

    suspend fun probeAll(urls: Collection<String>): Map<String, Hit> = coroutineScope {
        urls.map { u -> async { u to probe(u) } }.awaitAll().toMap()
    }

    /**
     * One check, at most [TOTAL_MS] in all. DPI often throttles instead of blocking: bytes keep
     * trickling, so a per-read timeout never fires. A watchdog disconnects at the deadline (this also
     * aborts a stalled TLS handshake), and a connection that could not deliver in time counts as blocked.
     */
    suspend fun probe(url: String): Hit = coroutineScope {
        val t0 = System.nanoTime()
        val deadline = t0 + TOTAL_MS * 1_000_000L
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = STEP_MS
            readTimeout = STEP_MS
            instanceFollowRedirects = false
            useCaches = false
            // a new TCP+TLS connection every time: a pooled one would skip the part DPI looks at
            setRequestProperty("Connection", "close")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) zapert-probe")
        }
        // disconnects at the deadline, and also at once when the picker is stopped (cancellation)
        val guard = launch {
            try { delay(TOTAL_MS) } finally { runCatching { c.disconnect() } }
        }
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val code = c.responseCode
                val stream = if (code >= 400) c.errorStream else c.inputStream
                var read = 0
                var complete = stream == null
                stream?.use { st ->
                    val buf = ByteArray(16 * 1024)
                    while (read < READ_LIMIT && System.nanoTime() < deadline) {
                        val n = st.read(buf)
                        if (n < 0) break
                        read += n
                    }
                    complete = read >= READ_LIMIT || System.nanoTime() < deadline
                }
                code > 0 && complete && System.nanoTime() < deadline
            }.getOrDefault(false)
        }
        guard.cancel()
        runCatching { c.disconnect() }
        Hit(ok, (System.nanoTime() - t0) / 1_000_000)
    }
}
