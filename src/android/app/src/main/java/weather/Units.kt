package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.util.Locale
import kotlinx.coroutines.launch

private fun unitLabel(unit: String) = if (unit == "Bft") localText("蒲福风级", "Beaufort") else unit

val choices =
    mapOf(
        Metric.Wind to
            listOf(
                "km/h" to 1.0,
                "m/s" to 1 / 3.6,
                "mph" to .621371,
                "kn" to .539957,
                "Bft" to 1.0,
            ),
        Metric.Pressure to
            listOf(
                "hPa" to 1.0,
                "inHg" to .02952998,
                "mmHg" to .750062,
                "mbar" to 1.0,
                "kPa" to .1,
            ),
        Metric.Visibility to listOf("km" to 1.0, "mi" to .621371),
        Metric.Amount to listOf("mm" to 1.0, "in" to 1 / 25.4),
    )
val units = mutableStateMapOf<Metric, Int>()

fun measure(metric: Metric, value: Number): String {
    val key = if (metric == Metric.Gust) Metric.Wind else metric
    val (label, factor) =
        choices[key]?.getOrNull(units[key] ?: 0) ?: return value.toString() + key.unit
    if (label == "Bft")
        return (if (usesChinese) "${beaufort(value.toDouble())} 级"
        else "${beaufort(value.toDouble())} Bft")
    val digits =
        when (label) {
            "in" -> 3
            "inHg" -> 2
            else -> 1
        }
    val number =
        String.format(Locale.US, "%.${digits}f", value.toDouble() * factor)
            .trimEnd('0')
            .trimEnd('.')
    return "$number $label"
}

fun beaufort(kmh: Double) =
    listOf(1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118).count { kmh >= it }

fun systemFahrenheit() =
    androidx.core.text.util.LocalePreferences.getTemperatureUnit().startsWith("fahr")

@Composable
fun UnitPanel(mode: Int, select: (Int) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val pref = context.store()
    val scope = rememberCoroutineScope()
    val names =
        listOf(
            localText("摄氏度（°C）", "Celsius (°C)"),
            localText("华氏度（°F）", "Fahrenheit (°F)"),
            localText("使用系统设置", "Use System Setting"),
        )
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text(localText("‹ 天气", "‹ Weather")) }
            Text(
                localText("单位", "Units"),
                Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontSize = 20.sp,
            )
            TextButton(close) { Text(localText("完成", "Done")) }
        }
        Text(localText("气温", "Temperature"), Modifier.padding(12.dp), color = Color.White.copy(.7f))
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.08f))) {
            names.forEachIndexed { i, name ->
                Row(Modifier.fillMaxWidth().clickable { select(i) }.padding(16.dp)) {
                    Text(name, Modifier.weight(1f))
                    if (i == mode) Text("✓", color = MaterialTheme.colorScheme.primary)
                }
                if (i < 2)
                    HorizontalDivider(
                        Modifier.padding(start = 16.dp),
                        color = Color.White.copy(.1f),
                    )
            }
        }
        Text(
            localText("其他单位", "Other Units"),
            Modifier.padding(12.dp),
            color = Color.White.copy(.7f),
        )
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.08f))) {
            listOf(
                    Metric.Wind to localText("风", "Wind"),
                    Metric.Amount to localText("降水", "Precipitation"),
                    Metric.Pressure to localText("气压", "Pressure"),
                    Metric.Visibility to localText("距离", "Distance"),
                )
                .forEachIndexed { row, (metric, title) ->
                    val options = choices.getValue(metric)
                    var show by remember { mutableStateOf(false) }
                    val index = (units[metric] ?: 0).coerceIn(options.indices)
                    Box {
                        Row(Modifier.fillMaxWidth().clickable { show = true }.padding(16.dp)) {
                            Text(title, Modifier.weight(1f))
                            Text(
                                unitLabel(options[index].first) + "  ⌄",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        DropdownMenu(show, { show = false }) {
                            options.forEachIndexed { i, pair ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            unitLabel(pair.first) + if (index == i) "    ✓" else ""
                                        )
                                    },
                                    onClick = {
                                        units[metric] = i
                                        pref.edit().putInt("units:" + metric.name, i).apply()
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            context.redrawWidgets()
                                        }
                                        show = false
                                    },
                                )
                            }
                        }
                    }
                    if (row < 3)
                        HorizontalDivider(
                            Modifier.padding(start = 16.dp),
                            color = Color.White.copy(.1f),
                        )
                }
        }
    }
}
