package weather.sky

import android.appwidget.AppWidgetManager
import android.content.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

val styles
    get() =
        listOf(
            localText("综合", "Forecast"),
            localText("日月", "Sun & Moon"),
            localText("详细指标", "Details"),
            localText("锁屏简洁", "Compact"),
        )

fun Context.widgetPlace(id: Int) =
    saved().firstOrNull { it.key == store().getString("widget:$id", null) } ?: selected()

@Composable
fun WidgetSettings(style: Int, pick: (Int) -> Unit, preview: (City) -> Unit) {
    val context = LocalContext.current
    val m = AppWidgetManager.getInstance(context)
    val scope = rememberCoroutineScope()
    val ids =
        listOf(Small::class.java, Medium::class.java, Large::class.java).flatMap { p ->
            m.getAppWidgetIds(ComponentName(context, p)).map { it to p.simpleName }
        }
    var id by remember { mutableIntStateOf(0) }
    var city by remember(id) { mutableStateOf(context.store().getString("widget:$id", null)) }
    LaunchedEffect(city, id) {
        preview(context.saved().firstOrNull { it.key == city } ?: context.selected())
    }
    if (ids.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            (listOf(0 to localText("新组件", "New widget")) + ids).forEach { (value, title) ->
                FilterChip(
                    value == id,
                    {
                        id = value
                        pick(context.store().getInt("style:$id", 0))
                    },
                    { Text("$title $value") },
                )
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(city == null, { city = null }, { Text(localText("跟随城市", "Location")) })
        context.saved().forEach { p ->
            FilterChip(p.key == city, { city = p.key }, { Text(p.displayName) })
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        styles.forEachIndexed { i, v -> FilterChip(style == i, { pick(i) }, { Text(v) }) }
    }
    TextButton({
        context.store().edit().putString("widget:$id", city).putInt("style:$id", style).apply()
        scope.launch(Dispatchers.IO) { context.redrawWidgets() }
        android.widget.Toast.makeText(
                context,
                localText("已保存", "Saved"),
                android.widget.Toast.LENGTH_SHORT,
            )
            .show()
    }) {
        Text(
            if (id == 0) localText("设为新增组件默认值", "Set as Default")
            else localText("保存组件设置", "Save Widget")
        )
    }
}
