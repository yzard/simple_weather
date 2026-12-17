package weather.sky

import android.graphics.*
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.net.URL
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

private const val week = 604800000L
private const val base = "https://tiles.openfreemap.org/planet"
private val downloads = Semaphore(4)
private val versionLock = Mutex()
private val tileLocks = Array(32) { Mutex() }
private var source: String? = null
private val decoded = LruCache<String, VectorTile>(18)

private suspend fun template() =
    versionLock.withLock {
        source
            ?: JSONObject(fetch(base)).getJSONArray("tiles").getString(0).also {
                require(it.startsWith("$base/") && it.endsWith("/{z}/{x}/{y}.pbf"))
                source = it
            }
    }

internal data class MapName(val x: Float, val y: Float, val title: String, val rank: Int)

internal class VectorTile {
    val lakes = Path().apply { fillType = Path.FillType.EVEN_ODD }
    val rivers = Path()
    val roads = Path()
    val borders = Path()
    val names = mutableListOf<MapName>()

    fun add(feature: VectorFeature) {
        val path =
            when (feature.layer) {
                "water" -> lakes
                "waterway" -> rivers
                "boundary" -> if (feature.rank <= 6) borders else return
                "transportation" ->
                    when (feature.kind) {
                        "motorway",
                        "trunk",
                        "primary" -> roads
                        else -> return
                    }
                "place" -> {
                    if (feature.kind != "city" && feature.kind != "town") return
                    if (feature.name.isBlank()) return
                    feature.geometry { command, x, y ->
                        if (command == 1 && x >= 0f && x < 1f && y >= 0f && y < 1f)
                            names.add(
                                MapName(
                                    x,
                                    y,
                                    feature.name,
                                    feature.rank + if (feature.kind == "town") 20 else 0,
                                )
                            )
                    }
                    return
                }
                else -> return
            }
        feature.geometry { command, x, y ->
            when (command) {
                1 -> path.moveTo(x, y)
                2 -> path.lineTo(x, y)
                7 -> path.close()
            }
        }
    }
}

internal data class PositionedTile(val dx: Float, val dy: Float, val tile: VectorTile)

private suspend fun loadTile(cache: File, level: Int, x: Int, y: Int, online: Boolean): VectorTile {
    val key = "vector-$level-$x-$y.pbf"
    decoded.get(key)?.let {
        return it
    }
    val file = File(cache, key)
    val cached = file.isFile && System.currentTimeMillis() - file.lastModified() in 0L..week
    val bytes =
        if (cached) file.readBytes()
        else {
            if (!online) throw IOException("Tile not cached")
            val address =
                template()
                    .replace("{z}", level.toString())
                    .replace("{x}", x.toString())
                    .replace("{y}", y.toString())
            URL(address)
                .openConnection()
                .apply {
                    connectTimeout = 4500
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "SimpleWeatherAndroid/1.8 (weather.sky)")
                }
                .weatherStream()
                .use { it.readBytes() }
        }
    val tile = VectorTile()
    try {
        readVectorTile(bytes, tile::add)
    } catch (e: IOException) {
        if (cached) file.delete()
        throw e
    }
    if (!cached) {
        try {
            file.writeBytes(bytes)
        } catch (e: IOException) {
            android.util.Log.w("WeatherMap", "Vector tile cache unavailable", e)
        }
    }
    decoded.put(key, tile)
    return tile
}

// Positions are relative to the viewport center in tile units, not raster pixels.
internal suspend fun vectorMap(
    cache: File,
    cx: Double,
    cy: Double,
    factor: Int,
    online: Boolean,
): List<PositionedTile> = coroutineScope {
    val level = 7 + factor.countTrailingZeroBits()
    val count = 1 shl level
    val centerX = cx * factor
    val centerY = cy * factor
    val left = floor(centerX - 1).toInt()
    val top = floor(centerY - 1).toInt()
    // Start with the center. Missing edge tiles should not discard all loaded labels.
    listOf(4, 1, 3, 5, 7, 0, 2, 6, 8)
        .map { index ->
            async(Dispatchers.IO) {
                val x = left + index % 3
                val y = top + index / 3
                if (y !in 0 until count) return@async null
                downloads.withPermit {
                    val tile =
                        try {
                            val column = Math.floorMod(x, count)
                            tileLocks[(31 * column + y) and 31].withLock {
                                loadTile(cache, level, column, y, online)
                            }
                        } catch (failure: IOException) {
                            if (index == 4) throw failure
                            return@withPermit null
                        }
                    PositionedTile((x - centerX).toFloat(), (y - centerY).toFloat(), tile)
                }
            }
        }
        .awaitAll()
        .filterNotNull()
}

internal fun Canvas.drawGeography(
    tiles: List<PositionedTile>,
    tileSize: Float,
    widthPx: Float,
    heightPx: Float,
    density: Float,
) {
    val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    for ((dx, dy, tile) in tiles) {
        save()
        translate(widthPx / 2f + dx * tileSize, heightPx / 2f + dy * tileSize)
        scale(tileSize, tileSize)
        clipRect(0f, 0f, 1f, 1f)
        ink.style = Paint.Style.FILL
        ink.color = 0x69335e82
        drawPath(tile.lakes, ink)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = .85f * density / tileSize
        ink.color = 0x9479c2e9.toInt()
        drawPath(tile.rivers, ink)
        ink.strokeWidth = .65f * density / tileSize
        ink.color = 0x4ddeebf5
        drawPath(tile.roads, ink)
        ink.color = 0x99bcc9da.toInt()
        ink.strokeWidth = 1f * density / tileSize
        drawPath(tile.borders, ink)
        restore()
    }
}

internal fun Canvas.drawPlaceNames(
    tiles: List<PositionedTile>,
    tileSize: Float,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    occupied: MutableList<RectF>,
) {
    val ink =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textAlign = Paint.Align.CENTER
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 2.7f * density
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    val labels =
        tiles
            .flatMap { (dx, dy, tile) ->
                tile.names.map {
                    it.copy(
                        x = widthPx / 2f + (dx + it.x) * tileSize,
                        y = heightPx / 2f + (dy + it.y) * tileSize,
                    )
                }
            }
            .sortedBy { it.rank }
    val shown = mutableSetOf<String>()
    for ((x, y, name, rank) in labels) {
        if (x !in 0f..widthPx || y !in 0f..heightPx || name in shown) continue
        ink.textSize = (if (rank <= 6) 14f else 12f) * density
        val half = ink.measureText(name) / 2 + 6 * density
        val box = RectF(x - half, y - 12 * density, x + half, y + 12 * density)
        if (
            box.left < 0 ||
                box.right > widthPx ||
                box.top < 0 ||
                box.bottom > heightPx ||
                occupied.any { RectF.intersects(it, box) }
        )
            continue
        occupied.add(box)
        shown.add(name)
        val baseline = y - (ink.ascent() + ink.descent()) / 2
        ink.style = Paint.Style.STROKE
        ink.color = 0xc91d293a.toInt()
        drawText(name, x, baseline, ink)
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        drawText(name, x, baseline, ink)
    }
}
