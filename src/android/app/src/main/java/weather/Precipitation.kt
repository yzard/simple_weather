package weather.sky

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect

// Flatten the two full-screen tint passes once per scene. Sample the midpoint
// too, since the gradient interpolates colors with different alpha values.
internal fun skyTint(shade: Color, atmosphere: Color): List<Color> =
    listOf(0f, .06f, .12f).map { extra ->
        shade.copy(alpha = shade.alpha + extra).compositeOver(atmosphere)
    }

// The snow footage is darkest at the top. Lift the clouds behind the header
// while keeping the lower half blue enough for white text on translucent cards.
internal fun daylightSnow(scene: SkyScene, day: Boolean) =
    day && snowSymbol(scene.code) && scene != SkyScene.Sleet

internal val snowSkyTint = listOf(Color(0x99d1e4ff), Color(0x52afcef1), Color(0x7149698d), Color(0x99517aa3))

internal val sunsetSky =
    Brush.verticalGradient(
        0f to Color(0xff234174),
        .29f to Color(0xff506493),
        .52f to Color(0xff737fad),
        .73f to Color(0xffa298a7),
        1f to Color(0xffe2b89c),
    )

@Composable
private fun SunsetBackdrop(moon: MoonView?) {
    BoxWithConstraints(Modifier.fillMaxSize().background(sunsetSky)) {
        if (moon == null || moon.altitude <= 0.0 || moon.moon.lit < .02) return@BoxWithConstraints
        // Keep the disc in the left header pane when the forecast is split.
        val pane = if (maxWidth >= 620.dp) maxWidth * .47f else maxWidth
        val diameter = pane.coerceAtMost(440.dp) * .116f
        val x = pane * .193f
        val y = maxHeight * .139f
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(x.toPx(), y.toPx())
            val radius = diameter.toPx() * .86f
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x66dfe3ff), Color(0x33ccd3ff), Color.Transparent),
                    center,
                    radius,
                ),
                radius,
                center,
            )
        }
        Box(Modifier.offset(x - diameter / 2, y - diameter / 2).graphicsLayer { alpha = .62f }) {
            LunarDisc(moon, diameter)
        }
    }
}

@Composable
internal fun SkyBackdrop(
    scene: SkyScene,
    day: Boolean,
    enabled: Boolean,
    moon: MoonView?,
) {
    if (scene == SkyScene.Dusk && day) {
        SunsetBackdrop(moon)
        return
    }
    val code = scene.code
    val clip = scene.resource(day)
    var active by remember { mutableStateOf(false) }
    val playing = active && enabled
    var opaque by remember(clip, playing) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val image =
                ImageBitmap(
                    480,
                    (480 * size.height / size.width.coerceAtLeast(1f)).toInt().coerceIn(1, 1500),
                )
            Canvas(image).nativeCanvas.sky(code, day, 480f, image.height.toFloat())
            onDrawBehind {
                // The opaque SurfaceView clears the entire fallback image.
                if (!opaque) drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            }
        }
    ) {
        LifecycleResumeEffect(Unit) {
            active = ValueAnimator.areAnimatorsEnabled()
            onPauseOrDispose { active = false }
        }
        if (playing) key(clip) { SkyVideo(clip, day && clip == R.raw.sky_blue) { opaque = it } }
        if (day && clip == R.raw.sky_blue)
            Canvas(Modifier.fillMaxSize()) {
                val crop = skyScale(size.width.toInt(), size.height.toInt(), 2160, 3840)
                val sun =
                    Offset(
                        size.width * (.4676f - .20165f * crop.first),
                        size.height * (.128f - .04687f * crop.second),
                    )
                val r = size.minDimension * .55f
                drawCircle(
                    Brush.radialGradient(
                        0f to Color(0xffffffff),
                        .12f to Color(0xffffffff),
                        .32f to Color(0x67ffe6d5),
                        .68f to Color.Transparent,
                        .82f to Color(0x18218bff),
                        .89f to Color(0x253dc9ad),
                        .94f to Color(0x18ffb668),
                        1f to Color.Transparent,
                        center = sun,
                        radius = r,
                    ),
                    r,
                    sun,
                )
                for (i in 0 until 6) {
                    val angle = (i + .5) * Math.PI / 3
                    val ray =
                        Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) *
                            r *
                            .31f
                    drawLine(
                        Brush.linearGradient(
                            listOf(Color.White, Color.Transparent),
                            start = sun,
                            end = sun + ray,
                        ),
                        sun,
                        sun + ray,
                        5.dp.toPx(),
                    )
                }
                // The wide crop places the sun behind the left forecast header.
                if (size.width >= 620.dp.toPx()) {
                    val center = Offset(size.width * .235f, size.height * .15f)
                    drawRect(
                        Brush.radialGradient(
                            0f to Color(0x99062d58),
                            .4f to Color(0x730f477a),
                            1f to Color.Transparent,
                            center = center,
                            radius = size.width * .32f,
                        )
                    )
                }
            }
        if (!day && clip == R.raw.sky_stars && moon != null) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val diameter = maxWidth.coerceAtMost(440.dp) * .119f
                val moonX = maxWidth * .77f
                val moonY = maxHeight * .137f
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color(0xd005031c),
                            .38f to Color(0xdf1d1c34),
                            1f to Color(0xf634476c),
                        )
                    )
                    val stars = kotlin.random.Random(48)
                    repeat((size.width / 3.dp.toPx()).toInt()) {
                        val x = stars.nextFloat()
                        val y = stars.nextFloat() * .46f
                        val power = stars.nextFloat()
                        drawCircle(
                            Color.White.copy((.35f + .65f * power) * (1f - y * 1.28f)),
                            (.44f + power * .77f).dp.toPx(),
                            Offset(x * size.width, y * size.height),
                        )
                    }
                    val point = Offset(moonX.toPx(), moonY.toPx())
                    val radius = diameter.toPx() * .88f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color(0x58cbd0ff), Color.Transparent),
                            point,
                            radius,
                        ),
                        radius,
                        point,
                    )
                }
                Box(Modifier.offset(x = moonX - diameter / 2, y = moonY - diameter / 2)) {
                    LunarDisc(moon, diameter)
                }
                Image(
                    painterResource(R.drawable.city_nightcloud),
                    null,
                    contentScale = ContentScale.FillBounds,
                    modifier =
                        Modifier.fillMaxWidth()
                            .fillMaxHeight(.205f)
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                alpha = .21f
                            }
                            .drawWithCache {
                                val fade =
                                    Brush.verticalGradient(
                                        0f to Color.Black,
                                        .78f to Color.Black,
                                        1f to Color.Transparent,
                                    )
                                onDrawWithContent {
                                    drawContent()
                                    drawRect(fade, blendMode = BlendMode.DstIn)
                                }
                            },
                )
            }
        }
        val atmosphere =
            when (scene) {
                SkyScene.Cloudy -> if (day) Color(0x2426303b) else Color(0xce0b0f1d)
                SkyScene.Hot -> Color(0x33ffa43e)
                SkyScene.Frigid -> Color(0x446cafff)
                SkyScene.Haze -> Color(0x55b4a58e)
                SkyScene.Smoky -> Color(0x63665044)
                SkyScene.MostlyClear -> Color(0x217fa5d3)
                SkyScene.Breezy -> if (day) Color(0x2b6bb0f9) else Color.Transparent
                SkyScene.MostlyCloudy -> Color(0x4233445e)
                SkyScene.FreezingRain,
                SkyScene.FreezingDrizzle -> Color(0x4064a1cc)
                SkyScene.Scattered -> Color(0x4a263353)
                SkyScene.BlowingSnow,
                SkyScene.Snow -> if (day) Color(0x33b0c9e3) else Color(0x77242a37)
                SkyScene.TropicalStorm -> Color(0x47405068)
                else -> Color.Transparent
            }
        val shade =
            if (
                !day &&
                    scene.resource(day) !in
                        listOf(
                            R.raw.sky_nightcloud,
                            R.raw.sky_stars,
                            R.raw.sky_dusk,
                            R.raw.sky_dawn,
                        )
            )
                Color(0x590e1125)
            else if (day && clip == R.raw.sky_blue) Color(0x0407162a) else Color(0x1407162a)
        Box(
            Modifier.fillMaxSize()
                .background(
                    remember(scene, day, shade, atmosphere) {
                        val colors = if (daylightSnow(scene, day)) snowSkyTint else skyTint(shade, atmosphere)
                        Brush.verticalGradient(colors)
                    }
                )
        )
    }
}

@Composable
fun EffectsPreview(close: () -> Unit) {
    var scene by
        androidx.compose.runtime.saveable.rememberSaveable {
            mutableStateOf(SkyScene.Thunderstorms)
        }
    var day by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize()) {
        val city = androidx.compose.ui.platform.LocalContext.current.selected()
        SkyBackdrop(
            scene,
            day,
            true,
            remember(city) { moonView(java.time.ZonedDateTime.now(), city) },
        )
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(localText("天气效果预览", "Weather Effects"), Modifier.weight(1f), fontSize = 18.sp)
                if (scene != SkyScene.Dawn && scene != SkyScene.Dusk)
                    TextButton(onClick = { day = !day }) {
                        Text(
                            if (day) localText("切到夜晚", "Switch to Night")
                            else localText("切到白天", "Switch to Day"),
                            color = Color.White,
                        )
                    }
                TextButton(onClick = close) { Text(localText("完成", "Done"), color = Color.White) }
            }
            Text(scene.label, Modifier.align(Alignment.CenterHorizontally), fontSize = 28.sp)
            Spacer(Modifier.weight(1f))
            Box(Modifier.widthIn(max = 560.dp).align(Alignment.CenterHorizontally)) {
                Column {
                    RainSurface(scene) {
                        Column(
                            Modifier.heightIn(max = 208.dp).verticalScroll(rememberScrollState())
                        ) {
                            val order =
                                listOf(
                                    SkyScene.LightRain,
                                    SkyScene.Rain,
                                    SkyScene.HeavyRain,
                                    SkyScene.Thunderstorms,
                                    SkyScene.Flurries,
                                    SkyScene.HeavySnow,
                                    SkyScene.PartlyCloudy,
                                    SkyScene.Clear,
                                )
                            (order + SkyScene.entries.filterNot { it in order })
                                .chunked(4)
                                .forEach { items ->
                                    Row(Modifier.fillMaxWidth()) {
                                        items.forEach { item ->
                                            TextButton(
                                                onClick = { scene = item },
                                                modifier = Modifier.weight(1f),
                                                contentPadding = PaddingValues(0.dp),
                                                colors =
                                                    ButtonDefaults.textButtonColors(
                                                        containerColor =
                                                            if (scene == item)
                                                                Color.White.copy(.22f)
                                                            else Color.Transparent
                                                    ),
                                            ) {
                                                Text(
                                                    item.label,
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        if (items.size < 4)
                                            Spacer(Modifier.weight((4 - items.size).toFloat()))
                                    }
                                }
                        }
                        Text(
                            if (ValueAnimator.areAnimatorsEnabled())
                                localText("上下滑动查看更多天气", "Scroll for more weather")
                            else localText("系统已关闭动画", "System animations are off"),
                            color = Color.White.copy(.7f),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}
