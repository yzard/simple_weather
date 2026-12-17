package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun Modifier.mapGlass() =
    clip(RoundedCornerShape(21.dp))
        .background(Color(0xbc263746))
        .border(.6.dp, Color.White.copy(.26f), RoundedCornerShape(21.dp))

@Composable
internal fun LayerLegend(layer: Layer, china: Boolean, f: Boolean) {
    val labels =
        when (layer) {
            Layer.Rain ->
                listOf(
                    localText("极强", "Extreme"),
                    localText("强", "Heavy"),
                    localText("中", "Moderate"),
                    localText("弱", "Light"),
                )
            Layer.Wind ->
                listOf(120, 80, 40, 0).map { measure(Metric.Wind, it).substringBefore(" ") }
            Layer.Air -> listOf("500", "300", "200", "150", "100", "50", "0")
            Layer.Heat -> layer.scaleStops().reversed().map { temperature(it.toInt(), f) }
            Layer.Dust -> layer.scaleStops().reversed().map { it.toInt().toString() }
        }
    Column(Modifier.mapGlass().padding(10.dp)) {
        Text(
            when (layer) {
                Layer.Air ->
                    if (china) localText("AQI (中)", "AQI (CN)")
                    else localText("AQI (美)", "AQI (US)")
                Layer.Wind ->
                    localText("风 (", "Wind (") + measure(Metric.Wind, 0).substringAfter(" ") + ")"
                Layer.Heat ->
                    if (f) localText("气温 (°F)", "Temperature (°F)")
                    else localText("气温 (°C)", "Temperature (°C)")
                else -> layer.title
            },
            fontSize = 11.sp,
            lineHeight = 14.sp,
        )
        Spacer(Modifier.height(7.dp))
        Row(Modifier.height(119.dp)) {
            Box(
                Modifier.width(4.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            when (layer) {
                                Layer.Wind -> listOf(Color.White, Color.White.copy(.22f))
                                Layer.Rain -> layer.colors().drop(1).reversed()
                                else -> layer.colors().reversed()
                            }
                        ),
                        CircleShape,
                    )
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                labels.forEach { Text(it, fontSize = 10.sp, lineHeight = 12.sp) }
            }
        }
    }
}

@Composable
internal fun MapButtons(
    layer: Layer,
    radar: Boolean,
    pick: (Layer, Boolean) -> Unit,
    locate: () -> Unit,
    showPlaces: () -> Unit,
    warning: Boolean,
    outlines: Boolean,
    toggle: () -> Unit,
    external: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.End) {
        Column(Modifier.mapGlass()) {
            Box {
                IconButton({ menu = true }, Modifier.size(43.dp)) {
                    Canvas(Modifier.size(21.dp).semanticsLabel(localText("图层", "Layers"))) {
                        val w = size.width
                        for (i in 2 downTo 0) {
                            val y = w * (.30f + i * .21f)
                            val path =
                                Path().apply {
                                    moveTo(w * .5f, y - w * .26f)
                                    lineTo(w * .97f, y)
                                    lineTo(w * .5f, y + w * .26f)
                                    lineTo(w * .03f, y)
                                    close()
                                }
                            drawPath(path, Color.White.copy(if (i == 0) 1f else .63f))
                        }
                    }
                }
                DropdownMenu(
                    menu,
                    { menu = false },
                    shape = RoundedCornerShape(21.dp),
                    containerColor = Color(0xf035455a),
                ) {
                    listOf(Layer.Rain, Layer.Heat, Layer.Air, Layer.Wind, Layer.Dust).forEach { item
                        ->
                        DropdownMenuItem(
                            text = {
                                Text((if (layer == item && !radar) "✓  " else "    ") + item.title)
                            },
                            onClick = {
                                menu = false
                                pick(item, false)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (radar) localText("✓  实况雷达", "✓  Live Radar")
                                else localText("    实况雷达", "    Live Radar")
                            )
                        },
                        onClick = {
                            menu = false
                            pick(Layer.Rain, true)
                        },
                    )
                    HorizontalDividerLine()
                    if (warning)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (outlines) localText("✓  预警区域", "✓  Alert Areas")
                                    else localText("预警区域", "Alert Areas")
                                )
                            },
                            onClick = {
                                menu = false
                                toggle()
                            },
                        )
                    DropdownMenuItem(
                        text = { Text(localText("Ventusky 原图 ↗", "Ventusky ↗")) },
                        onClick = {
                            menu = false
                            external()
                        },
                    )
                    val context = LocalContext.current
                    DropdownMenuItem(
                        text = { Text(localText("全球预警 ↗", "Global Alerts ↗")) },
                        onClick = {
                            menu = false
                            context.openWeb(SWIC)
                        },
                    )
                }
            }
            IconButton(locate, Modifier.size(43.dp)) {
                val arrow = remember { locationArrowPath().asComposePath() }
                Canvas(Modifier.size(17.dp).semanticsLabel(localText("回到城市", "Center on City"))) {
                    scale(size.width, size.height, pivot = Offset.Zero) {
                        drawPath(arrow, Color.White)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        FloatingAction(localText("地图位置列表", "Map Locations"), showPlaces) { ListGlyph() }
    }
}

private fun Modifier.semanticsLabel(label: String) = this.semantics { contentDescription = label }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapPlaces(layer: Layer, f: Boolean, close: () -> Unit, pick: (City) -> Unit) {
    val context = LocalContext.current
    val cities = remember { context.saved() }
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = Color(0xf32c394a),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp),
        dragHandle = null,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(layer.title, fontSize = 17.sp)
                Text(
                    localText("我的位置与已存城市", "My Location and Saved Cities"),
                    fontSize = 12.sp,
                    color = Color.White.copy(.7f),
                )
            }
            FloatingAction(localText("关闭列表", "Close List"), close) {
                Icon(Icons.Default.Close, null)
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            cities.forEach { city ->
                val data = remember(city) { context.cache(city) }
                val index by
                    produceState<Int?>(null, city, layer) {
                        if (layer.pollution)
                            value =
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                            val a =
                                                JSONObject(
                                                        fetch(
                                                            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${city.lat}&longitude=${city.lon}&current=$AIR_FIELDS"
                                                        )
                                                    )
                                                    .getJSONObject("current")
                                            when {
                                                layer == Layer.Dust -> a.getInt("pm2_5")
                                                data?.chinaAir() == true -> chinaIndex(a, -1)
                                                else -> a.getInt("us_aqi")
                                            }
                                        }
                                        .getOrNull()
                                }
                    }
                HorizontalDividerLine()
                Row(
                    Modifier.fillMaxWidth().clickable { pick(city) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(district(city), fontSize = 17.sp)
                        val value =
                            when (layer) {
                                Layer.Air ->
                                    index?.let {
                                        (if (data?.chinaAir() == true)
                                            localText("AQI (中) ", "AQI (CN) ")
                                        else localText("AQI (美) ", "AQI (US) ")) + it
                                    }
                                Layer.Dust -> index?.let { "$it µg/m³" }
                                Layer.Wind ->
                                    data?.let { measure(Metric.Wind, it.value("wind_speed_10m")) }
                                Layer.Heat -> data?.let { temperature(it.temp, f) }
                                Layer.Rain -> data?.let { it.currentCondition() }
                            }
                        Text(value ?: "—", fontSize = 12.sp, color = Color.White.copy(.72f))
                    }
                    if (layer == Layer.Air && index != null)
                        Box(
                            Modifier.size(11.dp)
                                .background(
                                    layer
                                        .colors()[
                                            (airLevel(index!!) + 1).coerceAtMost(
                                                layer.colors().lastIndex
                                            )],
                                    CircleShape,
                                )
                        )
                    else if (data != null) Symbol(data.code, data.daylight, 24.dp)
                }
            }
        }
    }
}
