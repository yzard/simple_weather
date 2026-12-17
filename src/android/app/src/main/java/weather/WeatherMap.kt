package weather.sky

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import java.net.URL
import java.time.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*
import org.json.JSONArray

enum class Layer(
    private val chinese: String,
    private val english: String,
    val field: String,
    val unit: String,
) {
    Rain("降水", "Precipitation", "precipitation", "mm"),
    Wind("风", "Wind", "wind_speed_10m", "km/h"),
    Heat("气温", "Temperature", "temperature_2m", "°C"),
    Air("空气质量", "Air Quality", "us_aqi", "AQI"),
    Dust("PM2.5", "PM2.5", "pm2_5", "µg/m³");

    val title
        get() = localText(chinese, english)

    val pollution
        get() = this == Air || this == Dust

    val timeline
        get() =
            when (this) {
                Wind -> 24
                Rain -> 12
                else -> 0
            }

    fun colors() =
        when (this) {
            Rain ->
                listOf(
                    0x0033c9ffL,
                    0xaa31cfff,
                    0xd72868d4,
                    0xd74227a6,
                    0xdb942f91,
                    0xe7e6d33b,
                    0xeffff98a,
                    0xffffffff,
                )
            Wind -> listOf(0xd324659c, 0xd41c75ac, 0xd81880bc, 0xd42e9ab8, 0xdb6771ae, 0xec963978)
            Heat ->
                listOf(
                    0xdf652096,
                    0xdf3321a3,
                    0xe01f48b5,
                    0xdf268fc3,
                    0xdf34b8aa,
                    0xe494bd39,
                    0xe5ffbf3c,
                    0xe9ef4b25,
                    0xf4901439,
                )
            else ->
                listOf(
                    0xde2bc850,
                    0xe62fca46,
                    0xe4d5ce1f,
                    0xe6ff8124,
                    0xe7eb324a,
                    0xe58e308e,
                    0xee792037,
                )
        }.map { Color(it) }
}

internal fun showAirQuality(aqi: Int) = aqi > 100

fun preferredLayer(rain: Boolean, wind: Int, aqi: Int) =
    when {
        rain -> Layer.Rain
        wind >= 30 -> Layer.Wind
        showAirQuality(aqi) -> Layer.Air
        else -> Layer.Heat
    }

private const val world = 128.0

private fun mapX(lon: Double) = (lon + 180) * world / 360

private fun mapY(lat: Double) =
    (1 - asinh(tan(Math.toRadians(lat.coerceIn(-85.0, 85.0)))) / PI) * world / 2

private fun longitude(x: Double) = ((x + world) % world) * 360 / world - 180

private fun latitude(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / world))))

private data class Region(val x: Double, val y: Double) {
    fun sample(index: Int, axis: Boolean, factor: Int): String {
        val value =
            if (axis) latitude(y + (index / side * 2.0 / (side - 1) - 1) / factor)
            else longitude(x + (index % side * 2.0 / (side - 1) - 1) / factor)
        return String.format(Locale.US, "%.4f", value)
    }

    fun load(air: Boolean, factor: Int): JSONArray {
        val indices = 0 until side * side
        val locations =
            "latitude=" +
                indices.joinToString(",") { sample(it, true, factor) } +
                "&longitude=" +
                indices.joinToString(",") { sample(it, false, factor) }
        val url =
            if (air)
                "https://air-quality-api.open-meteo.com/v1/air-quality?$locations&current=$AIR_FIELDS"
            else
                "https://api.open-meteo.com/v1/forecast?$locations&hourly=temperature_2m,wind_speed_10m,wind_direction_10m,precipitation&forecast_hours=25&models=best_match&cell_selection=nearest"
        return JSONArray(fetch(url)).also { require(it.length() == side * side) }
    }
}

private val tiles = android.util.LruCache<String, Bitmap>(48)

private suspend fun baseMap(center: Region, cache: java.io.File, factor: Int) = coroutineScope {
    val region = Region(center.x * factor, center.y * factor)
    val level =
        when (factor) {
            4 -> 9
            2 -> 8
            else -> 7
        }
    val total = 128 * factor
    val left = floor(region.x - 1).toInt()
    val top = floor(region.y - 1).toInt()
    val requests =
        List(9) { i ->
            async(Dispatchers.IO) {
                val path = "$level/${(left+i%3+total)%total}/${top+i/3}.png"
                tiles.get(path)
                    ?: runCatching {
                            val file = java.io.File(cache, "osm-" + path.replace('/', '-'))
                            if (
                                file.exists() &&
                                    System.currentTimeMillis() - file.lastModified() < 604800000L
                            ) {
                                BitmapFactory.decodeFile(file.path)?.let {
                                    tiles.put(path, it)
                                    return@runCatching it
                                }
                            }
                            URL("https://tile.openstreetmap.org/$path")
                                .openConnection()
                                .apply {
                                    setRequestProperty(
                                        "User-Agent",
                                        "SimpleWeatherAndroid/1.0 (weather.sky)",
                                    )
                                    connectTimeout = 6500
                                    readTimeout = 6000
                                }
                                .getInputStream()
                                .use {
                                    val bytes = it.readBytes()
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                                        runCatching { file.writeBytes(bytes) }
                                    }
                                }
                                ?.also { tiles.put(path, it) }
                        }
                        .getOrNull()
            }
        }
    val result = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    val images = requests.awaitAll()
    require(images.any { it != null })
    images.forEachIndexed { i, image ->
        if (image != null)
            canvas.drawBitmap(
                image,
                ((left + i % 3 - region.x + 1) * 256).toFloat(),
                ((top + i / 3 - region.y + 1) * 256).toFloat(),
                null,
            )
    }
    result
}

private fun JSONArray.readValue(i: Int, layer: Layer, hour: Int, field: String): Float {
    val point = getJSONObject(i)
    return if (layer.pollution) point.getJSONObject("current").optDouble(field).toFloat()
    else point.getJSONObject("hourly").getJSONArray(field).optDouble(hour).toFloat()
}

private fun Layer.palette(): IntArray {
    val layer = this
    val colors = layer.colors()
    val stops = layer.scaleStops()
    return IntArray(stops.lastIndex * 128 + 1) { index ->
        val a = (index / 128).coerceAtMost(stops.lastIndex - 1)
        lerp(colors[a], colors[a + 1], index / 128f - a).toArgb()
    }
}

private fun grid(fieldValues: MapField, layer: Layer): Bitmap {
    val palette = layer.palette()
    val stops = layer.scaleStops()
    val resolution = 512
    val pixels =
        IntArray(resolution * resolution) { index ->
            val value =
                fieldValues.sample(
                    (index % resolution + .5f) / resolution,
                    (index / resolution + .5f) / resolution,
                )
            if (!value.isFinite()) 0 else palette[(colorIndex(value, stops) * 128).roundToInt()]
        }
    return Bitmap.createBitmap(pixels, resolution, resolution, Bitmap.Config.ARGB_8888)
}

@Composable
fun WeatherMap(
    place: City,
    data: Forecast,
    aqi: Int,
    wet: Boolean,
    wide: Boolean,
    f: Boolean,
    full: Boolean,
    setMap: (Boolean) -> Unit,
    warnings: List<Signal>,
    scrolling: () -> Boolean,
    choose: (City) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val cache = context.cacheDir
    var outlines by remember(place) { mutableStateOf(true) }
    val polygons = remember(warnings) { warnings.map { it.level to warningPath(it.geometry) } }
    val auto = data.mapLayer(aqi, wet)
    var places by remember(full) { mutableStateOf(false) }
    var manual by remember(place) { mutableStateOf<Layer?>(null) }
    val layer = if (full) manual ?: auto else auto
    val home = remember(place) { Region(mapX(place.lon), mapY(place.lat).coerceIn(1.0, 127.0)) }
    var region by remember(place) { mutableStateOf(home) }
    var retry by remember { mutableIntStateOf(0) }

    var zoom by remember(place) { mutableFloatStateOf(1f) }
    val factor = if (zoom >= 4) 4 else if (zoom >= 2) 2 else 1
    var map by remember(region, retry, factor) { mutableStateOf<Bitmap?>(null) }
    var vectors by remember(region, retry, factor) { mutableStateOf<List<PositionedTile>?>(null) }
    val hasMap = vectors != null || map != null
    var weather by
        remember(region, data.updated, retry, factor) { mutableStateOf<JSONArray?>(null) }
    var pollution by
        remember(region, data.updated, retry, factor) { mutableStateOf<JSONArray?>(null) }
    var error by
        remember(region, layer.pollution, retry, data.updated, factor) { mutableStateOf(false) }
    var baseError by remember(region, retry) { mutableStateOf(false) }

    var hour by remember(layer) { mutableIntStateOf(0) }
    var playing by remember(layer, full) { mutableStateOf(false) }
    val points = if (layer.pollution) pollution else weather
    var radar by remember(full) { mutableStateOf(false) }
    var pinChoice by remember { mutableStateOf<City?>(null) }
    var frames by remember(region, retry) { mutableStateOf(emptyList<Scan>()) }
    var index by remember(region, retry) { mutableIntStateOf(0) }
    var image by remember(region, retry) { mutableStateOf<Bitmap?>(null) }
    var frameTime by remember(region, retry) { mutableLongStateOf(0) }
    var moving by remember(region, retry) { mutableStateOf<RadarMotion?>(null) }
    var covered by remember(region, retry) { mutableStateOf<Boolean?>(null) }
    var requestFuture by remember { mutableStateOf(false) }
    val future = radar && requestFuture && moving != null
    var minute by remember(region) { mutableIntStateOf(0) }
    var radarFailed by remember(region, retry) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(Instant.now().epochSecond) }
    val location = City(localText("地图中心", "Map Center"), latitude(region.y), longitude(region.x))
    LaunchedEffect(radar, region, retry) {
        while (radar) {
            delay(400)
            try {
                val all = withContext(Dispatchers.IO) { scans() }
                now = Instant.now().epochSecond
                frames = all
                index = all.lastIndex
                covered =
                    withContext(Dispatchers.IO) {
                        radarImage(location, null).getPixel(256, 256) ushr 24 == 0
                    }
                moving =
                    withContext(Dispatchers.IO) {
                        runCatching { motion(location, all, now) }.getOrNull()
                    }
                radarFailed = false
            } catch (e: Exception) {
                ensureActive()
                radarFailed = true
                playing = false
            }
            delay(300000)
        }
    }
    LaunchedEffect(radar, index, frames, future, region, retry, playing) {
        if (!radar || frames.isEmpty()) return@LaunchedEffect
        if (!future) {
            val scan = frames.getOrNull(index) ?: return@LaunchedEffect
            image =
                withContext(Dispatchers.IO) {
                    runCatching { radarImage(location, scan) }.getOrNull()
                }
            radarFailed = image == null
            frameTime = scan.time
        }
        if (playing) {
            delay(if (future) 150 else 700)
            if (future) {
                while (isActive) {
                    minute = (minute + 1) % 61
                    delay(150)
                }
            } else index = (index + 1) % frames.size
        }
    }
    LaunchedEffect(region, retry, factor, full) {
        delay(350)
        baseError = false
        val tiles =
            runCatching { vectorMap(cache, region.x, region.y, factor, full || retry > 0) }
                .onFailure { failure ->
                    if (failure is CancellationException) throw failure
                    android.util.Log.w(
                        "WeatherMap",
                        "Vector map unavailable: ${failure.javaClass.simpleName}",
                    )
                }
                .getOrNull()
        if (!full) awaitForecastIdle(scrolling)
        vectors = tiles
        if (tiles == null && !full && retry == 0) return@LaunchedEffect
        if (tiles == null) {
            val fallback = runCatching { baseMap(region, cache, factor) }.getOrNull()
            if (!full) awaitForecastIdle(scrolling)
            map = fallback
            baseError = fallback == null
        } else
            android.util.Log.i(
                "WeatherMap",
                "Vector tiles ready at level ${7 + factor.countTrailingZeroBits()}",
            )
    }
    LaunchedEffect(region, layer.pollution, retry, data.updated, factor, full) {
        if (points != null) return@LaunchedEffect
        delay(450)
        val result =
            withContext(Dispatchers.IO) {
                // A preview represents 81 points. Reuse a recent explicit map lookup.
                val preview = java.io.File(cache, "map-grid-${place.key}-${layer.pollution}.json")
                val atHome = region == home && factor == 1
                val rows =
                    runCatching {
                            val cached =
                                if (
                                    atHome &&
                                        retry == 0 &&
                                        preview.isFile &&
                                        System.currentTimeMillis() - preview.lastModified() in
                                            0 until HOUR_MS
                                )
                                    runCatching { JSONArray(preview.readText()) }
                                        .getOrNull()
                                        ?.takeIf { it.length() == side * side }
                                else null
                            cached
                                ?: if (full || retry > 0)
                                    region.load(layer.pollution, factor).also {
                                        if (atHome) runCatching { preview.writeText(it.toString()) }
                                    }
                                else null
                        }
                        .getOrNull()
                if (layer.pollution && data.chinaAir() && rows != null)
                    for (i in 0 until rows.length()) {
                        val current = rows.getJSONObject(i).getJSONObject("current")
                        current.put("cn_aqi", chinaIndex(current, -1) ?: org.json.JSONObject.NULL)
                    }
                rows
            }
        if (!full) awaitForecastIdle(scrolling)
        if (layer.pollution) pollution = result else weather = result
        error = result == null && (full || retry > 0)
    }
    LaunchedEffect(playing, radar) {
        if (radar) return@LaunchedEffect
        while (playing) {
            delay(850)
            hour = (hour + 1) % (layer.timeline + 1)
        }
    }
    val field = if (data.chinaAir() && layer == Layer.Air) "cn_aqi" else layer.field
    val radarFrame = if (future) moving?.frame else image
    val styledRadar =
        remember(radarFrame, radar) {
            if (radar && radarFrame != null) {
                val stops = Layer.Rain.scaleStops()
                val palette = Layer.Rain.palette()
                val colors =
                    IntArray(71) { db ->
                        val rate = (10.0.pow(db / 10.0) / 200).pow(.625).toFloat()
                        palette[(colorIndex(rate, stops) * 128).roundToInt()]
                    }
                val pixels = echoes(radarFrame)
                for (i in pixels.indices) if (pixels[i] != 0) pixels[i] = colors[pixels[i]]
                Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888)
            } else null
        }
    val samples =
        remember(points, hour, layer, field) {
            points?.let { rows ->
                MapField(FloatArray(side * side) { rows.readValue(it, layer, hour, field) })
            }
        }
    val temperatures =
        remember(points, hour, layer) {
            if (layer == Layer.Rain && points != null)
                MapField(
                    FloatArray(side * side) { points.readValue(it, layer, hour, Layer.Heat.field) }
                )
            else null
        }
    val bitmap by
        produceState<Bitmap?>(null, samples, layer) {
            val result = samples?.let { withContext(Dispatchers.Default) { grid(it, layer) } }
            if (!full) awaitForecastIdle(scrolling)
            value = result
        }
    val traces =
        remember(points, hour, layer, radar) {
            if (layer != Layer.Wind || points == null || radar) emptyList()
            else
                WindField(
                        FloatArray(side * side) { points.readValue(it, layer, hour, layer.field) },
                        FloatArray(side * side) {
                            points.readValue(it, layer, hour, "wind_direction_10m")
                        },
                    )
                    .traces()
        }
    val windLines = remember(traces) { Array(5) { FloatArray(traces.size * 4) } }
    val saved = remember(place, full) { context.saved().filter { it.key != place.key } }
    // Preserve dark map lettering above the weather colors without brightening pale terrain.
    val lettering = remember {
        android.graphics.ColorMatrixColorFilter(
            floatArrayOf(
                0f,
                0f,
                0f,
                0f,
                255f,
                0f,
                0f,
                0f,
                0f,
                255f,
                0f,
                0f,
                0f,
                0f,
                255f,
                -1.10f,
                -2.55f,
                -.35f,
                1f,
                529f,
            )
        )
    }
    val panel: @Composable (Boolean) -> Unit = { expanded ->
        Column(Modifier.fillMaxWidth()) {
            if (!expanded)
                Row(
                    Modifier.fillMaxWidth().clickable { setMap(true) }.padding(bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (points == null)
                            (if (usesChinese) "${auto.title}地图 · 点按加载图层"
                            else "${auto.title} Map · Tap to load")
                        else (if (usesChinese) "${auto.title}地图" else "${auto.title} Map"),
                        Modifier.weight(1f),
                        fontSize = 12.sp,
                        color = Color.White.copy(.78f),
                    )
                    Text("↗", fontSize = 13.sp)
                }
            val drift =
                if (layer == Layer.Wind && traces.isNotEmpty())
                    rememberInfiniteTransition(label = localText("风向", "Direction"))
                        .animateFloat(
                            0f,
                            1f,
                            infiniteRepeatable(tween(2250, easing = LinearEasing)),
                            label = localText("风场", "Wind Field"),
                        )
                else null
            val area =
                if (expanded) Modifier.weight(1f)
                else if (wide) Modifier.height(200.dp) else Modifier.aspectRatio(1f)
            Box(
                area
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (expanded) 0.dp else 12.dp))
                    .background(Color(0xff26313c))
                    .then(
                        if (expanded)
                            Modifier.pointerInput(home) {
                                    detectTapGestures(
                                        onLongPress = { pos ->
                                            val unit = max(size.width, size.height) * zoom / 2
                                            val lat =
                                                latitude(
                                                    (region.y + (pos.y - size.height / 2f) / unit)
                                                        .coerceIn(1.0, 127.0)
                                                )
                                            val lon =
                                                longitude(
                                                    region.x + (pos.x - size.width / 2f) / unit
                                                )
                                            pinChoice =
                                                City(
                                                    String.format(
                                                        Locale.US,
                                                        "%.3f, %.3f",
                                                        lat,
                                                        lon,
                                                    ),
                                                    lat,
                                                    lon,
                                                )
                                        },
                                        onDoubleTap = { zoom = if (zoom >= 4) 1f else zoom * 2 },
                                    )
                                }
                                .pointerInput(home) {
                                    detectTransformGestures { _, pan, scale, _ ->
                                        zoom = (zoom * scale).coerceIn(1f, 5f)
                                        val unit = max(size.width, size.height) * zoom / 2
                                        if (pan != Offset.Zero)
                                            region =
                                                Region(
                                                    (region.x - pan.x / unit + world) % world,
                                                    (region.y - pan.y / unit).coerceIn(1.0, 127.0),
                                                )
                                    }
                                }
                        else Modifier.clickable { setMap(true) }
                    )
            ) {
                Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                    val canvas = drawContext.canvas.nativeCanvas
                    val length = max(size.width, size.height) * zoom
                    val x = (size.width - length) / 2
                    val y = (size.height - length) / 2
                    val rect = RectF(x, y, x + length, y + length)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    map?.let {
                        p.colorFilter =
                            android.graphics.ColorMatrixColorFilter(
                                floatArrayOf(
                                    -.15f,
                                    -.42f,
                                    -.05f,
                                    0f,
                                    212f,
                                    -.15f,
                                    -.42f,
                                    -.05f,
                                    0f,
                                    213f,
                                    -.15f,
                                    -.42f,
                                    -.05f,
                                    0f,
                                    218f,
                                    0f,
                                    0f,
                                    0f,
                                    1f,
                                    0f,
                                )
                            )
                        val half = length / (factor * 2)
                        canvas.drawBitmap(
                            it,
                            null,
                            RectF(
                                center.x - half,
                                center.y - half,
                                center.x + half,
                                center.y + half,
                            ),
                            p,
                        )
                        p.colorFilter = null
                    }
                    if (radar && expanded) {
                        val motion = moving
                        if (future && motion != null) {
                            val delta = motion.drift.scale(now, minute) * length / 512
                            rect.offset(delta * motion.drift.dx, delta * motion.drift.dy)
                        }
                        styledRadar?.let { canvas.drawBitmap(it, null, rect, p) }
                    } else if (bitmap != null) {
                        val span = length / factor
                        val startX = center.x - span / 2
                        val startY = center.y - span / 2
                        canvas.drawBitmap(
                            checkNotNull(bitmap),
                            null,
                            RectF(startX, startY, startX + span, startY + span),
                            p,
                        )
                        if (traces.isNotEmpty()) {
                            val phase = drift?.value ?: 0f
                            p.color = android.graphics.Color.WHITE
                            p.strokeWidth = .75.dp.toPx()
                            p.strokeCap = Paint.Cap.ROUND
                            traces.forEachIndexed { index, path ->
                                val step = ((phase + index * .618034f) % 1f) * 14f
                                val head = step.toInt()
                                val fraction = step - head
                                for (segment in 0..4) {
                                    val at = 2 * (head + segment)
                                    val batch = windLines[segment]
                                    val offset = index * 4
                                    for (component in 0..3) {
                                        val pos = at + component
                                        batch[offset + component] =
                                            (if (component % 2 == 0) startX else startY) +
                                                span *
                                                    (path[pos] +
                                                        (path[pos + 2] - path[pos]) * fraction)
                                    }
                                }
                            }
                            for (segment in 0..4) {
                                p.alpha = (segment + 1) * 24
                                canvas.drawLines(windLines[segment], p)
                            }
                        }
                        if (expanded && points != null) {
                            p.textAlign = Paint.Align.CENTER
                            p.textSize = 11.sp.toPx()
                            val radius = 11.dp.toPx()
                            for (city in saved) {
                                val u = .5f + ((mapX(city.lon) - region.x) * factor / 2).toFloat()
                                val v = .5f + ((mapY(city.lat) - region.y) * factor / 2).toFloat()
                                if (u !in 0f..1f || v !in 0f..1f) continue
                                val px = startX + u * span
                                val py = startY + v * span
                                if (hypot(px - center.x, py - center.y) < radius * 3) continue
                                val raw = (temperatures ?: samples)?.sample(u, v) ?: continue
                                if (!raw.isFinite()) continue
                                val label =
                                    when (layer) {
                                        Layer.Heat,
                                        Layer.Rain ->
                                            temperature(raw.roundToInt(), f).removeSuffix("°")
                                        Layer.Wind -> measure(Metric.Wind, raw).substringBefore(" ")
                                        else -> raw.roundToInt().toString()
                                    }
                                p.color = 0xde141825.toInt()
                                canvas.drawCircle(px, py, radius, p)
                                p.color = android.graphics.Color.WHITE
                                canvas.drawText(label, px, py - (p.ascent() + p.descent()) / 2, p)
                                p.setShadowLayer(3f, 0f, 1f, 0xff10121a.toInt())
                                canvas.drawText(city.displayName, px, py + radius * 2.35f, p)
                                p.clearShadowLayer()
                            }
                        }
                    }
                    map?.let { base ->
                        val span = length / factor
                        p.alpha = 224
                        p.colorFilter = lettering
                        canvas.drawBitmap(
                            base,
                            null,
                            RectF(
                                center.x - span / 2,
                                center.y - span / 2,
                                center.x + span / 2,
                                center.y + span / 2,
                            ),
                            p,
                        )
                        p.colorFilter = null
                    }
                    if (outlines && polygons.isNotEmpty()) {
                        canvas.save()
                        canvas.translate(center.x, center.y)
                        canvas.scale(length / 2, length / 2)
                        canvas.translate(-region.x.toFloat(), -region.y.toFloat())
                        for ((level, path) in polygons) {
                            p.color = if (level >= 3) 0xffff5855.toInt() else 0xffffc05f.toInt()
                            p.style = Paint.Style.FILL
                            p.alpha = 32
                            canvas.drawPath(path, p)
                            p.alpha = 240
                            p.style = Paint.Style.STROKE
                            p.strokeWidth = 3.dp.toPx() / length
                            canvas.drawPath(path, p)
                        }
                        canvas.restore()
                    }
                    val pin =
                        Offset(
                            center.x + ((home.x - region.x) * length / 2).toFloat(),
                            center.y + ((home.y - region.y) * length / 2).toFloat(),
                        )
                    drawCircle(Color.White, 6.dp.toPx(), pin)
                    drawCircle(Color(0xff2c88ff), 4.dp.toPx(), pin)
                }
                // The static vector drawing has its own display list. Wind animation
                // and radar frames must not re-layout city names on every tick.
                vectors?.let { tiles ->
                    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                        val canvas = drawContext.canvas.nativeCanvas
                        val scale = max(size.width, size.height) * zoom / 2
                        val reserved =
                            mutableListOf(
                                RectF(
                                    center.x - 33.dp.toPx(),
                                    center.y - 65.dp.toPx(),
                                    center.x + 33.dp.toPx(),
                                    center.y + 12.dp.toPx(),
                                )
                            )
                        if (region == home) {
                            reserved.add(
                                RectF(
                                    center.x - 56.dp.toPx(),
                                    center.y,
                                    center.x + 56.dp.toPx(),
                                    center.y + 36.dp.toPx(),
                                )
                            )
                        }
                        if (expanded) {
                            reserved.add(RectF(0f, 0f, 75.dp.toPx(), 308.dp.toPx()))
                            reserved.add(
                                RectF(size.width - 72.dp.toPx(), 0f, size.width, 228.dp.toPx())
                            )
                            for (city in saved) {
                                val px = center.x + ((mapX(city.lon) - region.x) * scale).toFloat()
                                val py = center.y + ((mapY(city.lat) - region.y) * scale).toFloat()
                                reserved.add(
                                    RectF(
                                        px - 36.dp.toPx(),
                                        py - 15.dp.toPx(),
                                        px + 36.dp.toPx(),
                                        py + 32.dp.toPx(),
                                    )
                                )
                            }
                        }
                        canvas.drawGeography(
                            tiles,
                            scale / factor,
                            size.width,
                            size.height,
                            density,
                        )
                        canvas.drawPlaceNames(
                            tiles,
                            scale / factor,
                            size.width,
                            size.height,
                            12.sp.toPx() / 12f,
                            reserved,
                        )
                    }
                }
                if (region == home && vectors != null) {
                    Text(
                        context.widgetTitle(place),
                        Modifier.align(Alignment.Center)
                            .offset(y = 22.dp)
                            .background(Color(0xa61a2839), RoundedCornerShape(9.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        maxLines = 1,
                    )
                }
                if ((if (radar) radarFailed else error) || baseError)
                    TextButton(onClick = { retry++ }, modifier = Modifier.align(Alignment.Center)) {
                        Text(localText("地图加载失败，重试", "Map unavailable. Retry"))
                    }
                if (hasMap || points != null) {
                    val metric = if (layer == Layer.Rain) Layer.Heat.field else field
                    val sampled =
                        points?.readValue(middle, layer, hour, metric)?.takeIf { it.isFinite() }
                    val current = region == home && hour == 0
                    val value =
                        when {
                            current && layer == Layer.Wind ->
                                measure(Metric.Wind, data.value("wind_speed_10m"))
                            current && layer == Layer.Air && aqi > 0 -> aqi.toString()
                            current && (layer == Layer.Heat || layer == Layer.Rain) ->
                                temperature(data.temp, f)
                            sampled == null -> "—"
                            layer == Layer.Wind -> measure(Metric.Wind, sampled)
                            layer.pollution -> sampled.roundToInt().toString()
                            else -> temperature(sampled.roundToInt(), f)
                        }
                    val wind = layer == Layer.Wind
                    val large = expanded && (wind || layer == Layer.Heat || layer == Layer.Air)
                    Column(
                        Modifier.align(Alignment.Center)
                            .offset(y = if (large) (-32).dp else (-21).dp)
                            .size(if (large) 54.dp else 37.dp)
                            .background(
                                if (wind) Color(0xeb1877a8) else Color(0xe51b1d27),
                                RoundedCornerShape(50),
                            )
                            .border(
                                if (large) 1.5.dp else .7.dp,
                                Color.White.copy(if (wind) .9f else .43f),
                                RoundedCornerShape(50),
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (wind && large)
                            Text(localText("风", "Wind"), fontSize = 9.sp, lineHeight = 10.sp)
                        Text(
                            value.substringBefore(" "),
                            fontSize = if (large) 18.sp else 13.sp,
                            lineHeight = if (large) 20.sp else 15.sp,
                            maxLines = 1,
                        )
                        if (wind && value.contains(' '))
                            Text(value.substringAfter(" "), fontSize = 9.sp, lineHeight = 10.sp)
                        if (large && layer == Layer.Heat && region == home)
                            Text(
                                temperature(data.days.first().low, f) +
                                    "  " +
                                    temperature(data.days.first().high, f),
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                            )
                    }
                }
                if (expanded) {
                    Column(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(11.dp)) {
                        FloatingAction(localText("关闭地图", "Close Map"), { setMap(false) }) {
                            Icon(Icons.Default.Close, null)
                        }
                        Spacer(Modifier.height(7.dp))
                        LayerLegend(layer, data.chinaAir(), f)
                    }
                    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(11.dp)) {
                        MapButtons(
                            layer,
                            radar,
                            { choice, live ->
                                manual = choice
                                radar = live
                                playing = false
                                hour = 0
                                requestFuture = false
                            },
                            {
                                region = home
                                zoom = 1f
                                hour = 0
                                playing = false
                            },
                            { places = true },
                            warnings.isNotEmpty(),
                            outlines,
                            { outlines = !outlines },
                            {
                                context.openWeb(
                                    ventusky(latitude(region.y), longitude(region.x), layer)
                                )
                            },
                        )
                    }
                    if (layer.timeline > 0 || radar)
                        Column(
                            Modifier.align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 26.dp)
                                .widthIn(max = 510.dp)
                                .mapGlass()
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (radar) localText("实况雷达", "Live Radar")
                                    else layer.title + localText("预报", "Forecast"),
                                    Modifier.weight(1f),
                                    fontSize = 14.sp,
                                )
                                if (layer == Layer.Rain) {
                                    TextButton({
                                        radar = true
                                        playing = false
                                        requestFuture = true
                                        minute = 0
                                    }) {
                                        Text(
                                            localText("1小时", "1 hr"),
                                            color = if (radar) Color.Cyan else Color.White,
                                        )
                                    }
                                    TextButton({
                                        radar = false
                                        playing = false
                                        hour = 0
                                    }) {
                                        Text(
                                            localText("12小时", "12 hr"),
                                            color = if (!radar) Color.Cyan else Color.White,
                                        )
                                    }
                                }
                            }
                            if (radar)
                                Text(
                                    when {
                                        covered == false ->
                                            localText("中心无雷达覆盖", "No radar coverage here")
                                        radarFailed -> localText("雷达资料暂不可用", "Radar unavailable")
                                        future ->
                                            localText(
                                                "降水外推 · 边缘可能缺测",
                                                "Extrapolated · Coverage varies",
                                            )
                                        frameTime == 0L -> localText("读取雷达…", "Loading radar…")
                                        now - frameTime > 1500 ->
                                            localText("历史帧 · 资料延迟", "Past frame · Delayed")
                                        else ->
                                            (if (usesChinese) "雷达观测 · ${(now-frameTime)/60} 分钟前"
                                            else "Radar · ${(now-frameTime)/60} min ago")
                                    },
                                    fontSize = 12.sp,
                                )
                            if (expanded && radar) {
                                if (frames.size > 1)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton({ playing = !playing }) {
                                            Text(
                                                if (playing) localText("暂停", "Pause")
                                                else localText("播放", "Play")
                                            )
                                        }
                                        Slider(
                                            if (future) minute.toFloat() else index.toFloat(),
                                            {
                                                playing = false
                                                if (future) minute = it.roundToInt()
                                                else index = it.roundToInt()
                                            },
                                            Modifier.weight(1f),
                                            valueRange =
                                                0f..(if (future) 60f
                                                    else frames.lastIndex.toFloat()),
                                        )
                                        Text(
                                            if (future)
                                                (if (usesChinese) "+$minute 分" else "+$minute min")
                                            else
                                                clock(
                                                    LocalDateTime.ofInstant(
                                                        Instant.ofEpochSecond(frameTime),
                                                        data.zone,
                                                    )
                                                )
                                        )
                                        if (moving != null)
                                            TextButton({
                                                requestFuture = !future
                                                playing = false
                                                minute = 0
                                            }) {
                                                Text(
                                                    if (future) localText("实况", "Live")
                                                    else localText("外推", "Estimate")
                                                )
                                            }
                                    }
                            }
                            if (expanded && !radar && layer.timeline > 0)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { playing = !playing }) {
                                        Text(
                                            if (playing) localText("暂停", "Pause")
                                            else localText("播放", "Play")
                                        )
                                    }
                                    Slider(
                                        hour.toFloat(),
                                        {
                                            playing = false
                                            hour = it.roundToInt()
                                        },
                                        Modifier.weight(1f),
                                        valueRange = 0f..layer.timeline.toFloat(),
                                        steps = 0,
                                        colors =
                                            SliderDefaults.colors(
                                                activeTrackColor = Color.White,
                                                inactiveTrackColor = Color.White.copy(.23f),
                                                thumbColor = Color.White,
                                            ),
                                    )
                                    Text(
                                        if (hour == 0) localText("当前", "Now")
                                        else
                                            data.updated
                                                .atZone(data.zone)
                                                .plusHours(hour.toLong())
                                                .format(
                                                    java.time.format.DateTimeFormatter.ofPattern(
                                                        "HH:00"
                                                    )
                                                ),
                                        Modifier.padding(8.dp),
                                    )
                                }
                        }
                }
                Text(
                    (if (radar) "RainViewer" else "Open-Meteo") +
                        (if (vectors != null) " · OpenFreeMap · © OpenMapTiles" else "") +
                        " · © OpenStreetMap contributors",
                    Modifier.align(Alignment.BottomEnd)
                        .then(if (expanded) Modifier.navigationBarsPadding() else Modifier)
                        .background(Color(0x99000000))
                        .padding(4.dp),
                    fontSize = 10.sp,
                )
            }
        }
    }
    if (places)
        MapPlaces(layer, f, { places = false }) { city ->
            places = false
            region = Region(mapX(city.lon), mapY(city.lat).coerceIn(1.0, 127.0))
            zoom = 1f
            hour = 0
            playing = false
        }
    pinChoice?.let { city ->
        AlertDialog(
            onDismissRequest = { pinChoice = null },
            title = { Text(localText("收藏此位置？", "Save this location?")) },
            text = { Text(city.displayName) },
            confirmButton = {
                TextButton({
                    pinChoice = null
                    setMap(false)
                    choose(city)
                }) {
                    Text(localText("收藏", "Save"))
                }
            },
            dismissButton = { TextButton({ pinChoice = null }) { Text(localText("取消", "Cancel")) } },
        )
    }
    GlassCard { panel(false) }
    if (full)
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { setMap(false) },
            properties =
                androidx.compose.ui.window.DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
        ) {
            val slide = remember { Animatable(1f) }
            LaunchedEffect(Unit) { slide.animateTo(0f, tween(335, easing = FastOutSlowInEasing)) }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationY = size.height * slide.value }
                    .background(Color(0xff182331))
            ) {
                panel(true)
            }
        }
}

private fun warningPath(shape: org.json.JSONObject): android.graphics.Path {
    val path = android.graphics.Path().apply { fillType = android.graphics.Path.FillType.EVEN_ODD }
    fun polygon(rings: JSONArray) {
        for (i in 0 until rings.length()) {
            val ring = rings.getJSONArray(i)
            for (j in 0 until ring.length()) {
                val point = ring.getJSONArray(j)
                val x = mapX(point.getDouble(0)).toFloat()
                val y = mapY(point.getDouble(1)).toFloat()
                if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
    }
    val coords = shape.optJSONArray("coordinates") ?: return path
    when (shape.optString("type")) {
        "Polygon" -> polygon(coords)
        "MultiPolygon" -> repeat(coords.length()) { polygon(coords.getJSONArray(it)) }
    }
    return path
}

fun ventusky(lat: Double, lon: Double, layer: Layer): String {
    val key =
        when (layer) {
            Layer.Rain -> "rain-1h"
            Layer.Heat -> "temperature-2m"
            Layer.Wind -> "wind-10m"
            Layer.Air -> "aqi"
            Layer.Dust -> "pm25"
        }
    return String.format(Locale.US, "https://www.ventusky.com/?p=%.4f;%.4f;8&l=%s", lat, lon, key)
}
