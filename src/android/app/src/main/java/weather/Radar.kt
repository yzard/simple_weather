package weather.sky

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.net.URL
import java.time.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*
import org.json.JSONObject

data class Scan(val time: Long, val path: String)

private var recentScans = emptyList<Scan>()
private var fetchedAt = 0L

@Synchronized
fun scans(): List<Scan> {
    val time = System.nanoTime()
    if (recentScans.isNotEmpty() && time - fetchedAt in 0L..90000000000L) return recentScans
    val past =
        JSONObject(fetch("https://api.rainviewer.com/public/weather-maps.json"))
            .getJSONObject("radar")
            .getJSONArray("past")
    return List(past.length()) { i ->
            val item = past.getJSONObject(i)
            Scan(
                item.getLong("time"),
                item.getString("path").also { require(it.matches(Regex("/v2/radar/[a-zA-Z0-9]+"))) },
            )
        }
        .sortedBy { it.time }
        .also {
            require(it.size >= 2)
            recentScans = it
            fetchedAt = time
        }
}

private val radarLocks = Array(16) { Any() }
private val radarCache by lazy { android.util.LruCache<String, Bitmap>(24) }

fun radarImage(city: City, scan: Scan?): Bitmap {
    val coords = String.format(Locale.US, "%.5f/%.5f", city.lat, city.lon)
    val path =
        if (scan == null) "/v2/coverage/0/512/6/$coords/0/0_0.png"
        else "${scan.path}/512/6/$coords/2/0_0.png"
    return synchronized(radarLocks[path.hashCode() and 15]) {
        radarCache.get(path) ?: downloadRadar(path)
    }
}

private fun downloadRadar(path: String): Bitmap {
    return URL("https://tilecache.rainviewer.com$path")
        .openConnection()
        .apply {
            connectTimeout = 6500
            readTimeout = 9000
        }
        .weatherStream()
        .use { requireNotNull(BitmapFactory.decodeStream(it)) }
        .also {
            require(it.width == 512 && it.height == 512)
            radarCache.put(path, it)
        }
}

data class Drift(val dx: Int, val dy: Int, val step: Long, val stamp: Long) {
    fun scale(now: Long, minute: Int) = (now - stamp + minute * 60) / step.toFloat()
}

// Match local reflectivity patterns between two consecutive scans.
fun displacement(a: IntArray, b: IntArray): Pair<Int, Int>? {
    var best = 0.0
    var offset: Pair<Int, Int>? = null
    for (y in -18..18) for (x in -18..18) {
        var cross = 0L
        var norm = 0L
        for (j in 188..324 step 3) for (i in 188..324 step 3) {
            val v = b[j * 512 + i]
            val w = a[(j - y) * 512 + i - x]
            cross += 2 * v * w
            norm += v * v + w * w
        }
        val similarity = cross.toDouble() / max(1L, norm)
        if (cross > 2000 && similarity > .5 && similarity > best) {
            best = similarity
            offset = x to y
        }
    }
    return offset
}

// Universal Blue, unsmoothed, with snow colouring disabled.
internal fun echoes(image: Bitmap): IntArray {
    val colors =
        "88ddee 6cd1eb 51c5e8 36bae5 1baee2 00a3e0 009ad5 0091ca 0088bf 007fb4 0077aa 0070a3 00699c 006295 005b8e 005588 005180 004e78 004a70 004768 ffee00 ffe000 ffd200 ffc500 ffb700 ffaa00 ff9f00 ff9500 ff8b00 ff8100 ff4400 f23600 e62800 d91b00 cd0d00 c10000 a80000 8f0000 760000 5d0000 ffaaff ff9fff ff95ff ff8bff ff81ff ff77ff ff6cff ff62ff ff58ff ff4eff ff44ff ff3dff ff36ff ff30ff ff29ff ff23ff"
            .split(" ")
            .map { it.toInt(16) }
    val pixels = IntArray(512 * 512)
    image.getPixels(pixels, 0, 512, 0, 0, 512, 512)
    for (i in pixels.indices) {
        val c = pixels[i]
        pixels[i] =
            if (c ushr 24 < 240) 0
            else (colors.indexOf(c and 0xffffff).takeIf { it >= 0 }?.plus(15) ?: 0)
    }
    return pixels
}

data class RadarMotion(val frame: Bitmap, val drift: Drift, val rates: List<Double>)

fun motion(city: City, frames: List<Scan>, now: Long): RadarMotion {
    val last = frames.last()
    val prev = frames[frames.lastIndex - 1]
    require(now - last.time in 0..1500 && last.time - prev.time in 300..1200)
    val mask = radarImage(city, null)
    require(mask.getPixel(256, 256) ushr 24 == 0)
    val image = radarImage(city, last)
    val echoes = echoes(image)
    val (dx, dy) = requireNotNull(displacement(echoes(radarImage(city, prev)), echoes))
    val drift = Drift(dx, dy, last.time - prev.time, last.time)
    val rates =
        List(60) { m ->
            val x = (256 - dx * drift.scale(now, m)).roundToInt()
            val y = (256 - dy * drift.scale(now, m)).roundToInt()
            require(x in 1..510 && y in 1..510 && mask.getPixel(x, y) ushr 24 == 0)
            var rate = 0.0
            for (i in -1..1) for (j in -1..1) {
                val db = echoes[(y + i) * 512 + x + j]
                if (db >= 15) rate += (10.0.pow(db / 10.0) / 200).pow(.625)
            }
            rate / 9
        }
    return RadarMotion(image, drift, rates)
}

data class Outlook(val start: Long, val rates: List<Double>, val radar: Boolean) {
    val wet
        get() = rates.first() >= .1

    val change
        get() = (1..rates.size - 3).firstOrNull { i -> (i..i + 2).all { (rates[it] >= .1) != wet } }

    fun caption(): String {
        val n = change
        return when {
            n != null ->
                (if (usesChinese) "约 ${n} 分钟后" else "In about ${n} min, precipitation ") +
                    if (wet) localText("降水结束", "will end") else localText("开始降水", "will start")
            wet -> localText("预计未来一小时持续降水", "Precipitation throughout the next hour")
            else -> localText("未来一小时暂无明显降水", "No significant precipitation in the next hour")
        }
    }
}

fun modelOutlook(raw: String, now: Long): Outlook {
    val block = JSONObject(raw).getJSONObject("minutely_15")
    val t = block.getJSONArray("time")
    val rain = block.getJSONArray("precipitation")
    val rates =
        List(60) { m ->
            val target = now + 60 * m
            val i = (0 until t.length()).first { t.getLong(it) > target }
            require(t.getLong(i) - target <= 900 && !rain.isNull(i))
            rain.getDouble(i) * 4
        }
    return Outlook(now, rates, false)
}

private val outlookLocks = Array(16) { Any() }

internal fun android.content.Context.requestOutlook(city: City): Outlook =
    synchronized(outlookLocks[city.key.hashCode() and 15]) {
        val now = Instant.now().epochSecond
        recentOutlook(city, now)?.let { return@synchronized it }
        val key = "precipitation.attempt:" + city.key
        val elapsed = now - store().getLong(key, 0)
        if (elapsed in 0 until 60L) throw ForecastLimited((60 - elapsed) * 1000)
        store().edit().putLong(key, now).apply()
        outlook(city).also { updateWidgetOutlook(city, it) }
    }

private fun outlook(city: City): Outlook {
    val now = Instant.now().epochSecond
    runCatching { motion(city, scans(), now) }
        .getOrNull()
        ?.let {
            return Outlook(now, it.rates, true)
        }
    val url =
        "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}&minutely_15=precipitation&forecast_minutely_15=8&past_minutely_15=1&timeformat=unixtime"
    return modelOutlook(fetch(url), now)
}
