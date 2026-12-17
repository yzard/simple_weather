package weather.sky

import android.content.*
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.profileinstaller.ProfileInstaller
import androidx.window.layout.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

private object ProfileResult : ProfileInstaller.DiagnosticsCallback {
    override fun onDiagnosticReceived(code: Int, data: Any?) = Unit

    override fun onResultReceived(code: Int, data: Any?) {
        when (code) {
            ProfileInstaller.RESULT_INSTALL_SUCCESS -> android.util.Log.i("WeatherProfile", "Profile staged")
            ProfileInstaller.RESULT_ALREADY_INSTALLED -> Unit
            else -> android.util.Log.w("WeatherProfile", "Profile installation returned $code", data as? Throwable)
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleForecasts()
        if (savedInstanceState == null) {
            val pages = orderedPages(saved())
            val target =
                pages.firstOrNull { it.toString() == intent.getStringExtra("alert") }
                    ?: pages.firstOrNull { it.local && store().getBoolean("follow", true) }
            val edit = store().edit().putString("cities", pages.joinToString("\n"))
            if (target != null) edit.putString("selected", target.toString())
            edit.apply()
        }
        choices.keys.forEach { units[it] = store().getInt("units:" + it.name, 0) }
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(0))
        if (useCloud()) updateWatch()
        val layouts = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this)
        setContent {
            LaunchedEffect(Unit) {
                // Stage the APK profile even on a short visit. ART schedules compilation.
                withFrameNanos { }
                withContext(Dispatchers.IO) {
                    ProfileInstaller.writeProfile(applicationContext, { it.run() }, ProfileResult)
                }
            }
            val layout by layouts.collectAsState(null)
            val hinge =
                layout?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull {
                    it.isSeparating
                }
            MaterialTheme(
                colorScheme =
                    darkColorScheme(primary = Color(0xff92caff), surface = Color(0xff182b41))
            ) {
                CompositionLocalProvider(LocalContentColor provides Color.White) { Weather(hinge) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Weather(hinge: FoldingFeature?) {
    val context = LocalContext.current
    val prefs = context.store()
    var cities by remember { mutableStateOf(context.saved()) }
    var mode by remember {
        mutableIntStateOf(
            prefs.getInt(
                "temperature.mode",
                if (prefs.contains("f")) {
                    if (prefs.getBoolean("f", false)) 1 else 0
                } else 2,
            )
        )
    }
    val f = if (mode == 2) systemFahrenheit() else mode == 1
    val pager =
        rememberPagerState(cities.indexOf(context.selected()).coerceAtLeast(0)) { cities.size }
    val place = cities[pager.currentPage.coerceIn(cities.indices)]
    val scope = rememberCoroutineScope()
    val forecasts = remember { mutableStateMapOf<String, Forecast>() }
    var previewEffects by rememberSaveable { mutableStateOf(false) }
    var list by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var details by remember { mutableStateOf<Day?>(null) }
    var mapPlace by remember { mutableStateOf<City?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        reload++
        val clockChanges =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    reload++
                }
            }
        val filter =
            IntentFilter(Intent.ACTION_TIME_CHANGED).apply {
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        context.registerReceiver(clockChanges, filter)
        onPauseOrDispose {
            resumed = false
            context.unregisterReceiver(clockChanges)
        }
    }
    DisposableEffect(prefs) {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key != null && cities.any { it.key == key || "bulletin:" + it.key == key })
                    reload++
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun refreshNow(city: City) {
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    context.readForecast(city, ForecastTrigger.Manual).also {
                        context.redrawWidgets()
                        runCatching { context.updatedBulletin(city) }
                    }
                }
            result.forecast?.let { forecasts[city.key] = it }
            if (result.offline) {
                val limited = context.openMeteoPaused()
                Toast.makeText(
                        context,
                        if (limited)
                            localText(
                                "天气服务已限流，稍后再试",
                                "Weather service rate limit reached. Try again later.",
                            )
                        else localText("暂时无法刷新，请稍后再试", "Could not refresh. Try again later."),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }
    }
    val current = forecasts[place.key]
    val localPage = cities.firstOrNull { it.local }
    if (localPage != null) district(localPage)
    LaunchedEffect(pager.settledPage, cities, f) {
        val selected = cities.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        prefs.edit().putString("selected", selected.toString()).putBoolean("f", f).apply()
        withContext(Dispatchers.IO) { context.redrawWidgets() }
    }
    fun choose(city: City) {
        if (city !in cities) {
            cities = orderedPages(cities + city)
            prefs.edit().putString("cities", cities.joinToString("\n")).apply()
        }
        list = false
        query = ""
        scope.launch { pager.scrollToPage(cities.indexOf(city)) }
    }
    ReadLinkedCities { incoming ->
        val next = (cities + incoming).distinct()
        if (cities != next) {
            cities = next
            prefs.edit().putString("cities", cities.joinToString("\n")).apply()
        }
    }
    if (context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WATCH)) {
        LaunchedEffect(place, resumed, reload) {
            if (!resumed) return@LaunchedEffect
            while (isActive) {
                val fresh =
                    withContext(Dispatchers.IO) {
                        context.demandForecast(place).forecast
                    }
                if (fresh != null) forecasts[place.key] = fresh
                delay(900000)
            }
        }
        CompactForecast(place, current, f) {
            choose(cities[(cities.indexOf(place) + 1) % cities.size])
        }
        return
    }
    var follow by remember { mutableStateOf(prefs.getBoolean("follow", true)) }
    var locationStatus by remember { mutableStateOf("") }
    var goLocal by rememberSaveable {
        mutableStateOf(
            cities.none { it.local } &&
                (context as MainActivity).intent.getStringExtra("alert") == null
        )
    }
    fun enableFollow(value: Boolean) {
        follow = value
        prefs.edit().putBoolean("follow", value).apply()
        if (!value) goLocal = false
    }
    val requestFix =
        rememberLocationRequest(
            cities.firstOrNull { it.local },
            follow,
            { city ->
                val previous = cities.firstOrNull { it.local }
                val keep = cities.getOrNull(pager.currentPage)
                val next = orderedPages(cities + city)
                context.saveLocation(next, previous, city)
                cities = next
                if (previous != null && next.none { it.key == previous.key })
                    forecasts.remove(previous.key)
                val target =
                    if (goLocal || keep == null || keep.local) 0
                    else next.indexOf(keep).coerceAtLeast(0)
                goLocal = false
                scope.launch { pager.scrollToPage(target) }
            },
            ::enableFollow,
            { locationStatus = it },
        )
    LaunchedEffect(pager.isScrollInProgress) { if (pager.isScrollInProgress) goLocal = false }
    fun locate() {
        val local = cities.firstOrNull { it.local }
        goLocal = local == null
        requestFix()
        if (local != null) choose(local)
    }
    Box(Modifier.fillMaxSize().background(Color(0xff225892))) {
        val skyCity =
            cities.getOrNull(pager.settledPage)?.takeIf { forecasts[it.key] != null } ?: place
        val settled = forecasts[skyCity.key] ?: current
        val phase =
            remember(settled?.displayTime, settled?.zone, skyCity) {
                settled?.let { moonView(it.displayTime.atZone(it.zone), skyCity) }
            }
        if (settled != null) {
            val transition =
                Triple(
                    settled.scene(),
                    settled.daylight,
                    settled.current.optInt("cloud_cover", 100) < 92,
                )
            Crossfade(
                transition,
                animationSpec = tween(680),
                label = localText("城市天空", "City sky"),
            ) { (scene, day, bright) ->
                SkyBackdrop(
                    scene,
                    day,
                    !list && details == null && mapPlace == null && !previewEffects,
                    bright,
                    phase,
                )
            }
        }
        HorizontalPager(
            pager,
            key = { cities[it].toString() },
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            val city = cities[index]
            val data = forecasts[city.key]
            var error by remember { mutableStateOf(false) }
            val selectedPage = pager.settledPage == index && !list && !previewEffects
            LaunchedEffect(city, reload, resumed, selectedPage) {
                if (!resumed || !selectedPage) return@LaunchedEffect
                withContext(Dispatchers.IO) { context.cache(city) }?.let { forecasts[city.key] = it }
                while (isActive) {
                    val result =
                        withContext(Dispatchers.IO) {
                            context.demandForecast(city)
                        }
                    val forecast = result.forecast
                    if (forecast != null) forecasts[city.key] = forecast
                    error = result.offline || forecast == null
                    if (city == context.selected())
                        withContext(Dispatchers.IO) { context.redrawWidgets() }
                    val now = java.time.Instant.now()
                    val boundary = forecast?.nextSolarChange(now)
                    val untilBoundary =
                        boundary?.toEpochMilli()?.minus(now.toEpochMilli()) ?: Long.MAX_VALUE
                    delay(minOf(900000L, untilBoundary.coerceAtLeast(1000L)))
                }
            }
            if (data == null) ForecastPlaceholder(city, f, hinge, error) { refreshNow(city) }
            else
                Dashboard(
                    city,
                    data,
                    f,
                    hinge,
                    error,
                    resumed && selectedPage && details == null,
                    mapPlace == city,
                    { mapPlace = if (it) city else null },
                    { refreshNow(city) },
                    { details = it },
                    { city ->
                        goLocal = false
                        choose(city)
                    },
                )
        }
        Row(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x48243347))))
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FloatingAction(localText("天气地图", "Weather Map"), { mapPlace = place }) {
                Canvas(Modifier.size(23.dp)) {
                    val path =
                        Path().apply {
                            moveTo(1.dp.toPx(), 4.dp.toPx())
                            for ((x, y) in
                                listOf(
                                    8 to 1,
                                    15 to 4,
                                    22 to 1,
                                    22 to 19,
                                    15 to 22,
                                    8 to 19,
                                    1 to 22,
                                )) lineTo(x.dp.toPx(), y.dp.toPx())
                            close()
                        }
                    drawPath(
                        path,
                        Color.White,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx()),
                    )
                    for (x in listOf(8, 15)) drawLine(
                        Color.White,
                        androidx.compose.ui.geometry.Offset(
                            x.dp.toPx(),
                            (if (x == 8) 1 else 4).dp.toPx(),
                        ),
                        androidx.compose.ui.geometry.Offset(
                            x.dp.toPx(),
                            (if (x == 8) 19 else 22).dp.toPx(),
                        ),
                        1.5.dp.toPx(),
                    )
                }
            }
            Row(
                Modifier.widthIn(max = 152.dp)
                    .height(43.dp)
                    .glass()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cities.forEachIndexed { index, city ->
                    val active = index == pager.currentPage
                    val tint = Color.White.copy(alpha = if (active) 1f else .4f)
                    Box(
                        Modifier.size(16.dp)
                            .semantics {
                                contentDescription = city.displayName
                                selected = active
                            }
                            .clickable { scope.launch { pager.animateScrollToPage(index) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (city.local) {
                            val arrow = remember { locationArrowPath().asComposePath() }
                            Canvas(Modifier.size(10.dp)) {
                                scale(
                                    size.width,
                                    size.height,
                                    pivot = androidx.compose.ui.geometry.Offset.Zero,
                                ) {
                                    drawPath(arrow, tint)
                                }
                            }
                        } else {
                            Box(Modifier.size(7.dp).background(tint, CircleShape))
                        }
                    }
                }
            }
            FloatingAction(localText("位置列表", "Locations"), { list = true }) { ListGlyph() }
        }
    }
    LaunchedEffect(list, cities, resumed, reload) {
        if (!list || !resumed) return@LaunchedEffect
        val missing = mutableSetOf<String>()
        loadLocations(cities, context::cache) { key, forecast ->
            if (forecast != null) forecasts[key] = forecast
            if (forecast == null || forecast.age() >= 60) missing.add(key)
        }
        for (batch in cities.filter { it.key in missing }.chunked(2)) {
            loadLocations(batch, { context.demandForecast(it).forecast }) {
                key, forecast ->
                if (forecast != null) forecasts[key] = forecast
            }
        }
    }
    if (previewEffects)
        EffectsPreview {
            previewEffects = false
            list = true
        }
    AnimatedVisibility(
        visible = list,
        enter =
            fadeIn(tween(180)) +
                scaleIn(
                    tween(300),
                    initialScale = .87f,
                    transformOrigin = TransformOrigin(.9f, .94f),
                ),
        exit = fadeOut(tween(180)) + scaleOut(tween(210), targetScale = .9f),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xff546d7b), Color(0xff172133))))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            BackHandler {
                list = false
                query = ""
            }
            Locations(
                cities,
                forecasts,
                query,
                { query = it },
                f,
                mode,
                {
                    mode = it
                    prefs.edit().putInt("temperature.mode", it).apply()
                },
                { city ->
                    goLocal = false
                    choose(city)
                },
                ::locate,
                follow,
                { on -> if (on) locate() else enableFollow(false) },
                locationStatus,
                { refreshNow(place) },
                {
                    list = false
                    previewEffects = true
                },
                { entries ->
                    val next = orderedPages(entries)
                    cities = next
                    prefs.edit().putString("cities", next.joinToString("\n")).apply()
                    scope.launch { pager.scrollToPage(next.indexOf(place).coerceAtLeast(0)) }
                },
                { city ->
                    val next = cities - city
                    if (next.none { it.key == city.key }) context.removeWatch(city)
                    cities = next
                    prefs.edit().putString("cities", next.joinToString("\n")).apply()
                    scope.launch { pager.scrollToPage(next.indexOf(place).coerceAtLeast(0)) }
                },
            )
        }
    }
    details?.let { d ->
        if (current != null)
            ModalBottomSheet(
                onDismissRequest = { details = null },
                sheetState = rememberModalBottomSheetState(true),
            ) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        (if (usesChinese)
                            "${d.rise.monthValue}月${d.rise.dayOfMonth}日  ${condition(d.code)}"
                        else
                            "${d.rise.format(java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.ENGLISH))}  ${condition(d.code)}"),
                        Modifier.padding(start = 22.dp),
                        fontSize = 24.sp,
                    )
                    DetailChart(
                        current.hours.filter { it.time.toLocalDate() == d.rise.toLocalDate() },
                        f,
                    )
                    Text(
                        (solarLabel(place, d.rise.toLocalDate().atStartOfDay(current.zone))
                            ?: (if (usesChinese) "日出 ${clock(d.rise)}     日落 ${clock(d.set)}"
                            else "Sunrise ${clock(d.rise)}     Sunset ${clock(d.set)}")) +
                            (if (d.rain >= 0)
                                (if (usesChinese) "     降水概率 ${d.rain}%"
                                else "     Chance ${d.rain}%")
                            else ""),
                        Modifier.padding(22.dp),
                    )
                }
            }
    }
}

fun Modifier.glass() =
    clip(CircleShape)
        .background(Brush.verticalGradient(listOf(Color(0x858296a7), Color(0x77465b71))))
        .border(
            .65.dp,
            Brush.verticalGradient(listOf(Color(0x94ffffff), Color(0x2affffff), Color(0x60ffffff))),
            CircleShape,
        )

fun clock(time: java.time.LocalDateTime) = time.format(DateTimeFormatter.ofPattern("HH:mm"))

@Composable
fun Locations(
    cities: List<City>,
    data: Map<String, Forecast>,
    query: String,
    edit: (String) -> Unit,
    f: Boolean,
    mode: Int,
    selectMode: (Int) -> Unit,
    choose: (City) -> Unit,
    locate: () -> Unit,
    follow: Boolean,
    toggle: (Boolean) -> Unit,
    locationStatus: String,
    refreshCurrent: () -> Unit,
    effects: () -> Unit,
    reorder: (List<City>) -> Unit,
    delete: (City) -> Unit,
) {
    val context = LocalContext.current
    var showUnits by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    if (showUnits) {
        BackHandler { showUnits = false }
        UnitPanel(mode, selectMode) { showUnits = false }
        return
    }
    var preview by rememberSaveable { mutableStateOf<Gallery?>(null) }
    preview?.let { page ->
        val city = context.selected()
        WidgetGallery(city, data[city.key], f, page) { preview = null }
        return
    }
    var hits by remember { mutableStateOf(emptyList<Pair<City, String>>()) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        hits = emptyList()
        status = ""
        if (query.isNotBlank()) {
            status = localText("正在搜索…", "Searching…")
            delay(300)
            try {
                val q = query.trim()
                val exact = coordinates(q)
                val results =
                    if (exact != null) listOf(exact to localText("经纬坐标", "Coordinates"))
                    else {
                        val matches =
                            try {
                                context.search(q)
                            } catch (e: java.io.IOException) {
                                emptyList()
                            }
                        if (matches.isNotEmpty()) matches
                        else withContext(Dispatchers.IO) { address(context, q) }
                    }
                ensureActive()
                hits = results
                status = if (hits.isEmpty()) localText("未找到城市", "No cities found") else ""
            } catch (e: java.io.IOException) {
                status = localText("搜索失败，请检查网络", "Check your network and try again")
            } catch (e: org.json.JSONException) {
                status = localText("搜索服务暂不可用", "Search unavailable")
            }
        }
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var showCloud by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val speech =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
            ->
            if (result.resultCode == android.app.Activity.RESULT_OK) {
                result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    ?.let {
                        searching = true
                        edit(it)
                    }
            }
        }
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    var revealed by remember(cities, editing, searching, showCloud) { mutableStateOf<City?>(null) }
    LaunchedEffect(scroll.isScrollInProgress) {
        if (scroll.isScrollInProgress) revealed = null
    }
    BackHandler(revealed != null) { revealed = null }
    val collapsed by remember { derivedStateOf { scroll.value > 70 } }
    fun cancelSearch() {
        focus.clearFocus()
        edit("")
        searching = false
    }
    BackHandler(searching || editing || showCloud) {
        if (searching) cancelSearch()
        else {
            editing = false
            showCloud = false
        }
    }
    Box(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            if (!searching)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (collapsed) Spacer(Modifier.width(48.dp))
                    Text(
                        if (showCloud) localText("通知", "Notifications")
                        else localText("天气", "Weather"),
                        Modifier.weight(1f),
                        fontSize = if (collapsed) 17.sp else 31.sp,
                        textAlign =
                            if (collapsed) androidx.compose.ui.text.style.TextAlign.Center
                            else androidx.compose.ui.text.style.TextAlign.Start,
                        fontWeight = FontWeight.Bold,
                    )
                    if (editing || showCloud)
                        TextButton({
                            editing = false
                            showCloud = false
                        }) {
                            Text(localText("完成", "Done"), color = Color.White)
                        }
                    else
                        Box {
                            IconButton(
                                {
                                    tools = false
                                    menu = true
                                },
                                Modifier.size(40.dp).glass(),
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    localText("更多", "More"),
                                    Modifier.rotate(90f),
                                )
                            }
                            DropdownMenu(
                                menu,
                                { menu = false },
                                shape = RoundedCornerShape(22.dp),
                                containerColor = Color(0xf0435264),
                            ) {
                                if (!tools) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(localText("刷新当前地点", "Refresh Current Location"))
                                        },
                                        onClick = {
                                            menu = false
                                            refreshCurrent()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(localText("编辑列表", "Edit List")) },
                                        onClick = {
                                            menu = false
                                            editing = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(localText("通知", "Notifications")) },
                                        onClick = {
                                            menu = false
                                            showCloud = true
                                        },
                                    )
                                    HorizontalDividerLine()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                localText("摄氏度", "Celsius") +
                                                    if (mode == 0) " ✓" else ""
                                            )
                                        },
                                        onClick = {
                                            selectMode(0)
                                            menu = false
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                localText("华氏度", "Fahrenheit") +
                                                    if (mode == 1) " ✓" else ""
                                            )
                                        },
                                        onClick = {
                                            selectMode(1)
                                            menu = false
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(localText("单位", "Units")) },
                                        onClick = {
                                            menu = false
                                            showUnits = true
                                        },
                                    )
                                    HorizontalDividerLine()
                                    DropdownMenuItem(
                                        text = {
                                            Text(localText("预览与测试  ›", "Previews & Tests  ›"))
                                        },
                                        onClick = { tools = true },
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text(localText("‹  返回", "‹  Back")) },
                                        onClick = { tools = false },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(localText("天气效果预览", "Weather Effects")) },
                                        onClick = {
                                            menu = false
                                            effects()
                                        },
                                    )
                                    Gallery.entries.forEach { page ->
                                        DropdownMenuItem(
                                            text = { Text(page.title) },
                                            onClick = {
                                                menu = false
                                                preview = page
                                            },
                                        )
                                    }
                                    HorizontalDivider()
                                    RainTestItems { menu = false }
                                }
                            }
                        }
                }
            Column(
                Modifier.fillMaxSize()
                    .background(if (searching) Color(0xff0d1017) else Color.Transparent)
                    .verticalScroll(scroll)
                    .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 90.dp)
            ) {
                if (showCloud) {
                    CloudSettings()
                    cities.forEach { city ->
                        Text(district(city), fontSize = 18.sp)
                        RainSettings(city)
                        LiveSettings(city, context.subscribed(city))
                        HorizontalDividerLine()
                    }
                }
                if (editing) {
                    Row {
                        TextButton(locate) { Text(localText("使用我的位置", "Use My Location")) }
                        TextButton({
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", context.packageName, null),
                                )
                            )
                        }) {
                            Text(localText("定位权限与精度", "Location Permissions"))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(localText("自动跟随我的位置", "Follow My Location"))
                            Text(
                                if (follow)
                                    locationStatus.ifEmpty {
                                        localText(
                                            "打开天气或点击组件时定位一次",
                                            "Locate once on opening Weather or tapping a widget",
                                        )
                                    }
                                else localText("已暂停跟随", "Location paused"),
                                fontSize = 13.sp,
                            )
                        }
                        Switch(follow, toggle)
                    }
                    PlaceTools(cities, edit, reorder)
                }
                if (status.isNotBlank()) Text(status, Modifier.padding(12.dp))
                hits.forEach { (city, region) ->
                    TextButton(onClick = { choose(city) }, modifier = Modifier.fillMaxWidth()) {
                        Text("${city.displayName}   $region", Modifier.weight(1f))
                    }
                }
                if (!showCloud && query.isBlank()) {
                    if (searching)
                        Text(
                            localText("已存位置", "Saved Locations"),
                            Modifier.padding(10.dp),
                            color = Color.White.copy(.7f),
                        )
                    cities.forEach { city ->
                        if (searching)
                            TextButton({ choose(city) }, Modifier.fillMaxWidth()) {
                                Text(district(city), Modifier.weight(1f), color = Color.White)
                            }
                        else key(city) {
                            val deletable = canDeletePlace(city, cities.size, follow)
                            SwipeLocation(
                                enabled = deletable && !editing,
                                open = revealed == city,
                                reveal = { revealed = if (it) city else null },
                                delete = {
                                    revealed = null
                                    delete(city)
                                },
                            ) {
                                LocationTile(city, data[city.key], f, {
                                    if (revealed != null) revealed = null else choose(city)
                                }) {
                                    if (editing) {
                                        if (!city.local && cities.firstOrNull { !it.local } != city)
                                            TextButton({ reorder(listOf(city) + (cities - city)) }) {
                                                Text(localText("置顶", "Pin"), color = Color.White)
                                            }
                                        if (deletable)
                                            IconButton({ delete(city) }) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    (if (usesChinese) "删除${city.displayName}"
                                                    else "Remove ${city.displayName}"),
                                                )
                                            }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!showCloud && !editing)
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    query,
                    edit,
                    Modifier.weight(1f).onFocusChanged { if (it.isFocused) searching = true },
                    singleLine = true,
                    placeholder = {
                        Text(
                            localText("搜索城市、地址或经纬度", "Search cities, addresses or coordinates"),
                            fontSize = 14.sp,
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                try {
                                    speech.launch(
                                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                            .putExtra(
                                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                                            )
                                    )
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(
                                            context,
                                            localText("设备未提供语音搜索", "Voice search unavailable"),
                                            Toast.LENGTH_SHORT,
                                        )
                                        .show()
                                }
                            }
                        ) {
                            Canvas(
                                Modifier.size(20.dp).semantics {
                                    contentDescription = localText("语音搜索", "Voice Search")
                                }
                            ) {
                                val stroke = 1.6.dp.toPx()
                                drawLine(
                                    Color.White,
                                    center.copy(y = size.height * .2f),
                                    center.copy(y = size.height * .52f),
                                    size.width * .33f,
                                    StrokeCap.Round,
                                )
                                drawArc(
                                    Color.White,
                                    0f,
                                    180f,
                                    false,
                                    androidx.compose.ui.geometry.Offset(
                                        size.width * .17f,
                                        size.height * .15f,
                                    ),
                                    size * .66f,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
                                )
                                drawLine(
                                    Color.White,
                                    center.copy(y = size.height * .81f),
                                    center.copy(y = size.height * .97f),
                                    stroke,
                                    StrokeCap.Round,
                                )
                            }
                        }
                    },
                    shape = CircleShape,
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xee292e37),
                            unfocusedContainerColor = Color(0xe3344659),
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                )
                if (searching) {
                    Spacer(Modifier.width(8.dp))
                    FloatingAction(localText("关闭搜索", "Close Search"), { cancelSearch() }) {
                        Icon(Icons.Default.Close, null)
                    }
                }
            }
    }
}

private enum class Gallery(private val chinese: String, private val english: String) {
    Widgets("桌面小组件", "Home Screen Widgets"),
    Rain("小组件降水预览", "Precipitation Widgets"),
    Watch("手表预览", "Watch Preview");

    val title
        get() = localText(chinese, english)
}

@Composable
private fun WidgetGallery(
    place: City,
    data: Forecast?,
    f: Boolean,
    page: Gallery,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val manager = context.getSystemService(android.appwidget.AppWidgetManager::class.java)
    BackHandler(onBack = back)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(page.title, Modifier.weight(1f), fontSize = 24.sp)
            TextButton(onClick = back) { Text(localText("返回", "Back")) }
        }
        var style by remember {
            mutableIntStateOf(
                if (page == Gallery.Widgets) context.store().getInt("style:0", 0) else 0
            )
        }
        var previewCity by remember { mutableStateOf(context.widgetPlace(0)) }
        val simulate = page == Gallery.Rain
        if (page == Gallery.Widgets) WidgetSettings(style, { style = it }) { previewCity = it }

        val snapshot =
            remember(previewCity, data) {
                if (previewCity == place) data else context.cache(previewCity)
            }
        val widgetTitle = district(previewCity)

        val previewRain =
            remember(snapshot, previewCity, simulate, style, units[Metric.Amount]) {
                if (simulate && style == 0 && snapshot != null) {
                    val rates =
                        List(60) { minute ->
                            if (minute in 7..44) 3.8 * kotlin.math.sin((minute - 6) * Math.PI / 39)
                            else 0.0
                        }
                    widgetPrecipitation(
                        Outlook(java.time.Instant.now().epochSecond, rates, true),
                        snapshot.zone,
                        units[Metric.Amount] == 1,
                        0,
                    )
                } else context.widgetRain(previewCity, snapshot)
            }
        if (page == Gallery.Watch) {
            Box(Modifier.size(215.dp).clip(CircleShape)) {
                CompactForecast(previewCity, snapshot, f) {
                    val all = context.saved()
                    previewCity = all[(all.indexOf(previewCity) + 1) % all.size]
                }
            }
            return@Column
        }
        if (simulate && snapshot == null) {
            Text(localText("当前城市尚无天气数据", "No forecast for this city yet"))
            return@Column
        }
        Text(
            if (simulate && style == 0)
                localText(
                    "仅预览模拟降水，桌面始终显示实况",
                    "Simulated precipitation. Home widgets show actual forecasts.",
                )
            else localText("保存设置后，轻触预览添加到桌面", "Save settings, then tap a preview to add it."),
            color = Color.White.copy(.7f),
        )
        if (simulate && previewRain != null && snapshot != null) {
            Spacer(Modifier.height(12.dp))
            ForecastSurface(14.dp, 11.dp) {
                Text(
                    localText("应用内 · 下一小时降水", "In app · Next-hour precipitation"),
                    fontSize = 13.sp,
                )
                MinuteChart(previewRain.outlook, snapshot.snowSoon(), false)
            }
        }
        listOf(
                Triple(Small::class.java, 158, 158),
                Triple(Medium::class.java, 338, 158),
                Triple(Large::class.java, 338, 338),
            )
            .forEach { (provider, w, h) ->
                val name = if (w == 158) "2 × 2" else if (h == 158) "2 × 4" else "4 × 4"
                Text(name, Modifier.padding(12.dp))
                Canvas(
                    Modifier.width(w.dp).aspectRatio(w.toFloat() / h).clickable(
                        enabled = !simulate
                    ) {
                        if (
                            !manager.isRequestPinAppWidgetSupported ||
                                !manager.requestPinAppWidget(
                                    ComponentName(context, provider),
                                    null,
                                    null,
                                )
                        )
                            Toast.makeText(
                                    context,
                                    localText(
                                        "请长按桌面，从小组件列表添加天气",
                                        "Touch and hold the home screen, then add Weather from Widgets.",
                                    ),
                                    Toast.LENGTH_LONG,
                                )
                                .show()
                    }
                ) {
                    val native = drawContext.canvas.nativeCanvas
                    native.save()
                    native.scale(size.width / w, size.height / h)
                    native.widget(
                        w.toFloat(),
                        h.toFloat(),
                        previewCity,
                        widgetTitle,
                        snapshot,
                        f,
                        style,
                        previewRain,
                    )
                    native.restore()
                }
            }
        Spacer(Modifier.height(28.dp))
    }
}
