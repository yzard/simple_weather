package weather.sky

import android.app.Application
import android.content.SharedPreferences
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLConnection
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

class WeatherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ProviderLimits.prefs = getSharedPreferences("weather.usage", MODE_PRIVATE)
    }
}

internal data class Window(val millis: Long, val maximum: Int)

internal data class Usage(val at: Long, val units: Int)

internal enum class Provider(val windows: List<Window>) {
    OpenMeteo(listOf(Window(60_000, 600), Window(HOUR_MS, 5000), Window(24 * HOUR_MS, 10000))),
    // Local sub-budget leaves room for city and precipitation forecasts.
    Details(listOf(Window(60_000, 500), Window(HOUR_MS, 2000), Window(24 * HOUR_MS, 6000))),
    Relay(listOf(Window(1000, 4), Window(60_000, 60))),
    Geocoder(listOf(Window(1000, 2))),
    Norway(listOf(Window(1000, 19))),
    // OpenFreeMap publishes no fixed quota. Its tile semaphore still caps concurrency.
    VectorTiles(emptyList()),
    RasterTiles(listOf(Window(1000, 4))),
    Radar(listOf(Window(60000, 100))),
    National(listOf(Window(1000, 2))),
    Warnings(listOf(Window(1000, 8))),
    US(listOf(Window(1000, 2))),
}

internal fun providerFor(host: String): Provider? =
    when {
        host.endsWith(".open-meteo.com") -> Provider.OpenMeteo
        host == "tiles.openfreemap.org" -> Provider.VectorTiles
        host == "tile.openstreetmap.org" -> Provider.RasterTiles
        host == "api.met.no" -> Provider.Norway
        host.endsWith(".rainviewer.com") -> Provider.Radar
        host == "worldweather.wmo.int" -> Provider.National
        host == "severeweather.wmo.int" -> Provider.Warnings
        host == "api.weather.gov" -> Provider.US
        else -> null
    }

// Conservative upper estimate for our API requests. Never persist locations or URLs.
internal fun weatherUnits(query: String): Int {
    val args = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val points = (args["latitude"]?.count { it == ',' } ?: 0) + 1
    val fields =
        listOf("current", "hourly", "daily", "minutely_15").sumOf { name ->
            args[name]?.split(',')?.size ?: 0
        }
    val days =
        if ("start_date" in args && "end_date" in args)
            ChronoUnit.DAYS.between(
                LocalDate.parse(args["start_date"]),
                LocalDate.parse(args["end_date"]),
            ) + 1
        else
            (args["past_days"]?.toLongOrNull() ?: 0L) +
                (args["forecast_days"]?.toLongOrNull() ?: 7L)
    return ceil(points * maxOf(1.0, fields / 10.0) * maxOf(1.0, days / 14.0)).toInt()
}

internal fun delayForUsage(
    history: List<Usage>,
    windows: List<Window>,
    now: Long,
    cost: Int,
): Long {
    var wait = 0L
    for (window in windows) {
        if (cost > window.maximum) return Long.MAX_VALUE
        var total = cost
        for (entry in history.asReversed()) {
            if (entry.at <= now - window.millis) break
            total += entry.units
            if (total > window.maximum) {
                wait = maxOf(wait, entry.at + window.millis - now)
                break
            }
        }
    }
    return wait
}

private object ProviderLimits {
    lateinit var prefs: SharedPreferences

    @Synchronized
    fun reserve(source: Provider, cost: Int, detail: Boolean): Long {
        val key = source.name
        val now = System.currentTimeMillis()
        val blocked = prefs.getLong("$key.until", 0)
        if (blocked > now) return blocked - now
        if (source.windows.isEmpty()) return 0L
        val cutoff = now - source.windows.maxOf { it.millis }
        val recent =
            prefs.getString(key, "").orEmpty().split(',').mapNotNull {
                val at = it.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                if (at <= cutoff) return@mapNotNull null
                Usage(at, it.substringAfter(':').toInt())
            }
        val wait = delayForUsage(recent, source.windows, now, cost)
        if (wait > 0) return wait
        val editor = prefs.edit()
        if (source == Provider.OpenMeteo) {
            val month = YearMonth.now(ZoneOffset.UTC)
            val used =
                if (prefs.getString("month", null) == month.toString()) prefs.getInt("monthly", 0)
                else 0
            if (used + cost > 300000) return Long.MAX_VALUE
            if (detail) {
                val detailWait = reserve(Provider.Details, cost, false)
                if (detailWait > 0) return detailWait
            }
            editor.putString("month", month.toString()).putInt("monthly", used + cost)
        }
        val ledger = (recent + Usage(now, cost)).joinToString(",") { "${it.at}:${it.units}" }
        if (!editor.putString(key, ledger).commit())
            throw IOException("Cannot reserve $source quota")
        return 0
    }

    @Synchronized
    fun pause(source: Provider, retry: String?) {
        val now = System.currentTimeMillis()
        val fallback = if (source == Provider.OpenMeteo) HOUR_MS else 60_000L
        val until =
            retry?.toLongOrNull()?.let { now + it.coerceIn(1, 86400) * 1000 }
                ?: retry?.let {
                    runCatching {
                            ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME)
                                .toInstant()
                                .toEpochMilli()
                        }
                        .getOrNull()
                }
                ?: (now + fallback)
        val key = "${source.name}.until"
        prefs.edit().putLong(key, maxOf(prefs.getLong(key, 0), until)).commit()
    }
}

internal fun reserveRequest(provider: Provider, cost: Int, detail: Boolean) {
    while (true) {
        val wait = ProviderLimits.reserve(provider, cost, detail)
        if (wait == 0L) break
        if (wait > 1000L) throw ForecastLimited(wait)
        Thread.sleep(wait)
    }
    android.util.Log.i("WeatherQuota", "$provider request, $cost estimated units")
}

internal fun URLConnection.checkThrottle(provider: Provider) {
    if (this is HttpURLConnection &&
        (responseCode == 429 || (responseCode == 503 && getHeaderField("Retry-After") != null))
    ) {
        ProviderLimits.pause(provider, getHeaderField("Retry-After"))
        disconnect()
        throw ForecastLimited(Long.MAX_VALUE)
    }
}

internal fun URLConnection.weatherStream(): java.io.InputStream {
    val provider = providerFor(url.host) ?: throw IOException("Unregistered weather provider")
    val cost = if (provider == Provider.OpenMeteo) weatherUnits(url.query.orEmpty()) else 1
    reserveRequest(provider, cost, provider == Provider.OpenMeteo && cost >= 81)
    checkThrottle(provider)
    return getInputStream()
}
