package weather.sky

import android.content.*
import android.location.*
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.*

fun coordinates(query: String): City? {
    val pair = query.replace('，', ',').split(",")
    if (pair.size != 2) return null
    val latitude = pair[0].trim().toDoubleOrNull() ?: return null
    val longitude = pair[1].trim().toDoubleOrNull() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return City(query, latitude, longitude)
}

@Suppress("DEPRECATION")
fun address(context: Context, q: String): List<Pair<City, String>> {
    if (!Geocoder.isPresent()) return emptyList()
    return Geocoder(context)
        .getFromLocationName(q, 5)
        .orEmpty()
        .filter { it.hasLatitude() && it.hasLongitude() }
        .map {
            City(it.featureName ?: q, it.latitude, it.longitude) to it.getAddressLine(0).orEmpty()
        }
}

@Composable
fun PlaceTools(cities: List<City>, edit: (String) -> Unit, merge: (List<City>) -> Unit) {
    val c = LocalContext.current
    fun status(t: String) = Toast.makeText(c, t, Toast.LENGTH_LONG).show()
    val voice =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            it.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.let(edit)
        }

    val scope = rememberCoroutineScope()
    val export =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
            uri ->
            if (uri != null)
                scope.launch {
                    val success =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                    requireNotNull(c.contentResolver.openOutputStream(uri, "wt"))
                                        .bufferedWriter()
                                        .use {
                                            it.write(
                                                cities
                                                    .filterNot { it.name == "我的位置" }
                                                    .joinToString("\n")
                                            )
                                        }
                                }
                                .isSuccess
                        }
                    status(if (success) "城市已导出" else "导出失败")
                }
        }
    var link by remember { mutableStateOf(c.store().getString("linked", null)) }
    var persist by remember { mutableStateOf(false) }
    val importList =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    val incoming =
                        withContext(Dispatchers.IO) {
                            runCatching { c.readCities(uri) }.getOrNull()
                        }
                    if (incoming == null) status("无法读取城市文件，最多 50 个城市")
                    else {
                        if (persist) {
                            runCatching {
                                    c.contentResolver.takePersistableUriPermission(
                                        uri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                    )
                                }
                                .onSuccess {
                                    link = uri.toString()
                                    c.store().edit().putString("linked", link).apply()
                                }
                                .onFailure { status("文件提供方不支持持续授权，仅合并本次") }
                        }
                        merge((cities + incoming).distinct())
                    }
                }
        }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({
            try {
                voice.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                        )
                )
            } catch (_: ActivityNotFoundException) {
                status("设备未提供语音识别")
            }
        }) {
            Text("语音搜索")
        }
        TextButton({ export.launch("天气城市.txt") }) { Text("导出城市") }
        TextButton({
            persist = false
            importList.launch(arrayOf("text/plain"))
        }) {
            Text("合并城市")
        }
        if (link == null)
            TextButton({
                persist = true
                importList.launch(arrayOf("text/plain"))
            }) {
                Text("关联云端城市文件")
            }
        else
            TextButton({
                runCatching {
                    c.contentResolver.releasePersistableUriPermission(
                        android.net.Uri.parse(link),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                link = null
                c.store().edit().remove("linked").apply()
            }) {
                Text("停止同步")
            }
    }
    if (link != null) Text("每次回到前台单向合并文件中的城市，不同步删除或通知设置。")
}

fun readPlaces(reader: java.io.Reader): List<City> {
    val buffer = CharArray(32768)
    var count = 0
    while (count < buffer.size) {
        val n = reader.read(buffer, count, buffer.size - count)
        if (n < 0) break
        count += n
    }
    require(count in 1 until buffer.size)
    val rows = String(buffer, 0, count).lines().filter { it.isNotBlank() }
    require(rows.size in 1..50)
    return rows
        .map(::city)
        .onEach {
            require(
                it.name.length in 1..100 &&
                    it.name != "我的位置" &&
                    it.lat in -90.0..90.0 &&
                    it.lon in -180.0..180.0
            )
        }
        .distinct()
}

private fun Context.readCities(uri: android.net.Uri) =
    requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use(::readPlaces)

@Composable
fun ReadLinkedCities(add: (List<City>) -> Unit) {
    val context = LocalContext.current
    val applyList by rememberUpdatedState(add)
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(context) {
        val job =
            scope.launch {
                val path = context.store().getString("linked", null) ?: return@launch
                val incoming =
                    withContext(Dispatchers.IO) {
                        runCatching { context.readCities(android.net.Uri.parse(path)) }.getOrNull()
                    }
                if (context.store().getString("linked", null) == path) {
                    if (incoming != null) applyList(incoming)
                    else Toast.makeText(context, "无法读取关联的城市文件", Toast.LENGTH_SHORT).show()
                }
            }
        onStopOrDispose { job.cancel() }
    }
}
