package weather.sky

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.*

@Composable
internal fun FloatingAction(label: String, action: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val highlight by
        animateFloatAsState(
            if (down) 1f else 0f,
            tween(if (down) 70 else 230),
            label = localText("按钮高光", "Button highlight"),
        )
    Box(
        Modifier.size(48.dp)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .clickable(source, null, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(43.dp)
                .graphicsLayer {
                    scaleX = 1f + highlight * .16f
                    scaleY = scaleX
                }
                .drawWithCache {
                    val radius = size.minDimension / 2f
                    val halo =
                        Brush.radialGradient(
                            0f to Color.Transparent,
                            .76f to Color.Transparent,
                            .84f to Color(0x2808111f),
                            1f to Color.Transparent,
                            center = size.center + Offset(0f, 1.5.dp.toPx()),
                            radius = radius + 4.dp.toPx(),
                        )
                    onDrawBehind {
                        drawCircle(halo, radius + 4.dp.toPx(), center + Offset(0f, 1.5.dp.toPx()))
                    }
                }
                .glass()
                .background(Color.White.copy(.68f * highlight)),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
internal fun ListGlyph() {
    Canvas(Modifier.size(21.dp)) {
        for (i in 0..2) {
            val y = size.height * (.23f + i * .27f)
            drawCircle(Color.White, 1.4.dp.toPx(), Offset(size.width * .10f, y))
            drawLine(
                Color.White,
                Offset(size.width * .30f, y),
                Offset(size.width * .94f, y),
                1.65.dp.toPx(),
                StrokeCap.Round,
            )
        }
    }
}

@Composable
internal fun LocationTile(
    city: City,
    forecast: Forecast?,
    f: Boolean,
    choose: () -> Unit,
    tools: @Composable RowScope.() -> Unit,
) {
    val daylight = forecast?.daylight != false
    val preview =
        when (forecast?.code) {
            0,
            1 -> if (daylight) R.drawable.city_blue else R.drawable.city_stars
            2 -> if (daylight) R.drawable.city_cumulus else R.drawable.city_nightcloud
            3,
            45,
            48 -> R.drawable.city_overcast
            in 71..77,
            85,
            86 -> R.drawable.city_snow
            in 95..99 -> R.drawable.city_thunder
            else -> R.drawable.city_rain
        }
    val now by
        produceState(Instant.now(), city) {
            while (true) {
                value = Instant.now()
                kotlinx.coroutines.delay(30000)
            }
        }
    Box(
        Modifier.fillMaxWidth()
            .padding(bottom = 11.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(Color(0xff354962))
            .clickable(onClick = choose)
    ) {
        if (forecast != null) {
            Image(
                painterResource(preview),
                null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier.matchParentSize()
                    .background(
                        if (!daylight && forecast.code > 2) Color(0xcc0e1421) else Color(0x35051526)
                    )
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = 97.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        district(city),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 26.sp,
                        maxLines = 1,
                    )
                    Text(
                        if (city.local) myLocationLabel
                        else
                            forecast?.let { clock(now.atZone(it.zone).toLocalDateTime()) } ?: "–:–",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                if (forecast != null)
                    Text(
                        temperature(forecast.temp, f),
                        fontSize = 40.sp,
                        lineHeight = 44.sp,
                        fontWeight = FontWeight.Light,
                    )
                else PlaceholderBar(48.dp, 30.dp)
                tools()
            }
            Spacer(Modifier.height(13.dp))
            if (forecast != null) {
                val today = forecast.days.first()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        forecast.currentCondition(),
                        Modifier.weight(1f),
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    )
                    Text(
                        (if (usesChinese)
                            "最高 ${temperature(today.high,f)}  最低 ${temperature(today.low,f)}"
                        else "H:${temperature(today.high,f)}  L:${temperature(today.low,f)}"),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

internal fun canDeletePlace(city: City, count: Int, follow: Boolean) =
    count > 1 && (!city.local || !follow)

internal fun keepDeleteOpen(fraction: Float, velocityDp: Float): Boolean =
    when {
        velocityDp < -450f -> true
        velocityDp > 450f -> false
        else -> fraction >= .5f
    }

@Composable
internal fun SwipeLocation(
    enabled: Boolean,
    open: Boolean,
    reveal: (Boolean) -> Unit,
    delete: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val density = LocalDensity.current
    val distance = with(density) { 92.dp.toPx() }
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction by animateFloatAsState(
        targetValue = drag ?: if (open) 1f else 0f,
        animationSpec = if (drag != null) snap() else tween(180),
        label = "Reveal delete",
    )
    val state = rememberDraggableState { delta ->
        drag = ((drag ?: fraction) - delta / distance).coerceIn(0f, 1f)
    }
    Box(
        Modifier.fillMaxWidth().clipToBounds().draggable(
            state = state,
            orientation = Orientation.Horizontal,
            onDragStarted = {
                drag = fraction
                if (!open) reveal(false)
            },
            onDragStopped = { velocity ->
                reveal(keepDeleteOpen(drag ?: fraction, velocity / density.density))
                drag = null
            },
        )
    ) {
        if (fraction > 0f) {
            Box(Modifier.matchParentSize().padding(bottom = 11.dp), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier.width(82.dp).fillMaxHeight()
                        .graphicsLayer { translationX = distance * (1f - fraction) }
                        .clip(RoundedCornerShape(17.dp))
                        .background(Color(0xffff3b30))
                        .clickable(enabled = open, onClick = delete),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(localText("删除", "Delete"), color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
        Box(Modifier.graphicsLayer { translationX = -distance * fraction }) { content() }
    }
}
