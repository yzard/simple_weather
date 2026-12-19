package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
fun CompactForecast(city: City, data: Forecast?, f: Boolean, next: () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .background(Color(0xff102b49))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            city.displayName,
            Modifier.clickable { next() }.padding(5.dp),
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
        if (data != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Symbol(data.iconCode, data.daylight, 28.dp)
                Text(temperature(data.temp, f), fontSize = 33.sp)
            }
            Text(data.currentCondition())
            Text(
                localText("高 ", "H:") +
                    temperature(data.days[0].high, f) +
                    localText("  低 ", "  L:") +
                    temperature(data.days[0].low, f),
                fontSize = 13.sp,
            )
            Text(
                (if (usesChinese) "降水 ${data.upcoming.firstOrNull()?.rain?:0}%"
                else "Precip. ${data.upcoming.firstOrNull()?.rain?:0}%")
            )
            data.upcoming.drop(1).take(6).forEach { h ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(h.time) + "  ", fontSize = 13.sp)
                    Symbol(h.iconCode, h.day, 18.dp)
                    Text("  " + temperature(h.temp, f), fontSize = 13.sp)
                }
            }
            Text(localText("更新 ", "Updated ") + clock(data.updated), fontSize = 12.sp)
        } else Text(localText("暂无数据", "Unavailable"))
        TextButton(next) { Text(localText("下一城市", "Next city")) }
    }
}
