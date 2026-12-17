package weather.sky

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

// Only stable detail responses use this short-lived cache. Alerts and live radar
// must keep their own freshness rules. Never put search queries in logs or on disk.
internal class DetailRequests {
    private data class Response(val at: Long, val body: String)
    private val responses = ConcurrentHashMap<String, Response>()
    private val locks = Array(16) { Any() }

    fun read(url: String, now: Long, lifetime: Long, download: (String) -> String): String =
        synchronized(locks[url.hashCode() and 15]) {
            val previous = responses[url]
            if (previous != null && now - previous.at in 0 until lifetime)
                return@synchronized previous.body
            val body = download(url)
            val result = JSONObject(body)
            if (!result.optBoolean("error")) {
                if (responses.size >= 32) responses.minByOrNull { it.value.at }?.let {
                    responses.remove(it.key, it.value)
                }
                responses[url] = Response(now, body)
            }
            body
        }
}

private val details = DetailRequests()

internal fun fetchDetail(url: String, lifetime: Long): String =
    details.read(url, System.currentTimeMillis(), lifetime, ::fetch)
