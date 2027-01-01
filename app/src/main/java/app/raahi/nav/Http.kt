package app.raahi.nav

import app.raahi.core.Services
import java.net.HttpURLConnection
import java.net.URL

/** All the free map services are run by volunteers: say who is asking and never ask more than once a second. */
object Http {
    private const val GAP_MS = 1100L
    private val next = HashMap<String, Long>()

    class Failed(val code: Int) : java.io.IOException("HTTP $code")

    fun get(url: String, body: String? = null, type: String = "application/json", timeout: Int = 12_000): String {
        val u = URL(url)
        val wait = synchronized(next) {
            val now = System.currentTimeMillis(); val at = maxOf(now, next[u.host] ?: 0L); next[u.host] = at + GAP_MS; at - now
        }
        if (wait > 0) Thread.sleep(wait)
        val c = u.openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", Services.AGENT)
        c.setRequestProperty("X-Client-Id", Services.CLIENT)
        c.connectTimeout = timeout; c.readTimeout = timeout
        return try {
            if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", type); c.outputStream.use { it.write(body.toByteArray()) } }
            if (c.responseCode !in 200..299) throw Failed(c.responseCode)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
