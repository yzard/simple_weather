package weather.sky

import android.Manifest
import android.content.Context
import android.location.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.IOException
import kotlin.math.*
import kotlinx.coroutines.*

const val LOCAL = "我的位置"
val City.local
    get() = name == LOCAL

fun orderedPages(entries: List<City>): List<City> =
    listOfNotNull(entries.lastOrNull { it.local }) + entries.filterNot { it.local }.distinct()

fun moved(from: City?, to: City, precise: Boolean): Boolean {
    if (from == null) return true
    val dy = Math.toRadians(to.lat - from.lat)
    val dx = Math.toRadians(to.lon - from.lon)
    val a =
        sin(dy / 2).pow(2) +
            cos(Math.toRadians(from.lat)) * cos(Math.toRadians(to.lat)) * sin(dx / 2).pow(2)
    return 12742000 * asin(sqrt(a.coerceIn(0.0, 1.0))) >= (if (precise) 100 else 2000)
}

internal fun Context.saveLocation(
    pages: List<City>,
    previous: City?,
    next: City,
    district: District?,
) {
    val prefs = store()
    val edit = prefs.edit().putString("cities", pages.joinToString("\n"))
    if (previous != null && previous.key != next.key) {
        val shared = pages.any { !it.local && it.key == previous.key }
        for (prefix in listOf("rain:", "sub:", "live:")) {
            if (prefs.getBoolean(prefix + previous.key, false))
                edit.putBoolean(prefix + next.key, true)
            if (!shared) edit.remove(prefix + previous.key)
        }
        if (!shared) {
            edit.remove(previous.key).remove("seen:" + previous.key)
            java.io.File(cacheDir, "cap-${previous.key}.json").delete()
            for (air in listOf(true, false)) java.io
                .File(cacheDir, "map-grid-${previous.key}-$air.json")
                .delete()
            for (prefix in
                listOf(
                    "air:",
                    "zone:",
                    "country:",
                    "bulletin:",
                    "forecast.last:",
                    "precipitation.attempt:",
                    "bulletin.attempt:",
                    "met.expires:",
                )) edit.remove(prefix + previous.key)
            prefs.all.forEach { (key, value) ->
                if (key.startsWith("widget:") && value == previous.key)
                    edit.putString(key, next.key)
                if (key.startsWith("state:" + previous.key)) edit.remove(key)
            }
        }
    }
    synchronized(prefs) {
        // Releases through 1.12.7 stored AQI separately under the old GPS fix.
        if (previous != null && previous.key != next.key) {
            val area = prefs.getString(DISTRICT_AREA, null)
            val slot = LOCAL_FORECAST + area
            if (area != null && prefs.getString("origin:$slot", null) == previous.key &&
                !prefs.contains("air:$slot")
            ) prefs.getString("air:" + previous.key, null)?.let { edit.putString("air:$slot", it) }
        }
        if (district != null)
            edit.putDistrict(prefs, next, district, pages.any { !it.local && it.key == next.key })
        edit.apply()
    }
    if (previous != null && (rainOn(next) || subscribed(next))) updateWatch()
}

@Composable
internal fun rememberLocationRequest(
    current: City?,
    enabled: Boolean,
    receive: (City, District?) -> Unit,
    setEnabled: (Boolean) -> Unit,
    message: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val place by rememberUpdatedState(current)
    val accept by rememberUpdatedState(receive)
    val report by rememberUpdatedState(message)
    var retry by remember { mutableIntStateOf(0) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val granted = context.locationAccess() != LocationAccess.None
            setEnabled(granted)
            if (granted) retry++
            else report(localText("未获得定位权限，可继续使用固定城市", "Location denied. Saved cities still work."))
        }
    val request: () -> Unit = {
        if (context.locationAccess() != LocationAccess.None) {
            setEnabled(true)
            retry++
        } else
            permission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
    }
    LaunchedEffect(Unit) {
        if (enabled && !context.store().getBoolean("location_prompt", false)) {
            context.store().edit().putBoolean("location_prompt", true).apply()
            if (context.locationAccess() == LocationAccess.None) request()
        }
    }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(enabled, retry) {
        val job =
            scope.launch {
                val access = context.locationAccess()
                if (!enabled || access == LocationAccess.None) return@launch
                val stored = context.saved().firstOrNull { it.local }
                if (stored != null && stored != place) accept(stored, null)
                report(localText("正在定位…", "Locating…"))
                val city = context.oneFix(access)
                if (city == null) {
                    report(
                        localText(
                            "暂时无法定位，显示上次位置或固定城市",
                            "Location unavailable. Showing a saved place.",
                        )
                    )
                    return@launch
                }
                report("")
                val precise = access == LocationAccess.Precise
                val prefs = context.store()
                if (
                    prefs.getBoolean("location_precise", false) != precise ||
                        moved(stored, city, precise)
                ) {
                    // Keep the old page visible until the new address can select its cache.
                    val district = withContext(Dispatchers.IO) {
                        if (stored != null && stored != city) context.resolveDistrict(stored)
                        context.lookupDistrict(city)
                    }
                    accept(city, district)
                    prefs.edit().putBoolean("location_precise", precise).apply()
                }
            }
        onPauseOrDispose { job.cancel() }
    }
    return request
}

private fun Context.lookupDistrict(city: City): District? {
    if (!Geocoder.isPresent()) return null
    return try {
        reserveRequest(Provider.Geocoder, 1, false)
        val address = Geocoder(this).getFromLocation(city.lat, city.lon, 1)?.firstOrNull() ?: return null
        address.countryCode?.let {
            store().edit().putString("country:" + city.key, it).apply()
        }
        val name =
            listOf(
                address.subLocality,
                address.locality,
                address.subAdminArea,
                address.adminArea,
            )
            .firstOrNull { !it.isNullOrBlank() } ?: return null
        District(
            name,
            districtKey(address.countryCode, address.adminArea, address.locality, address.subLocality),
        )
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

// The header, city list and migration can request the same address together.
@Synchronized
private fun Context.resolveDistrict(city: City): String? {
    val prefs = store()
    if (prefs.getString("district.key", null) == city.key &&
        prefs.getString("district.locale", null) == weatherLanguage &&
        prefs.contains(DISTRICT_AREA)
    ) return prefs.getString("district.name", null)
    val district = lookupDistrict(city) ?: return null
    synchronized(prefs) {
        val pages = saved()
        if (city !in pages) return null
        val edit = prefs.edit()
        edit.putDistrict(prefs, city, district, pages.any { !it.local && it.key == city.key })
        edit.apply()
    }
    return district.name
}

@Composable
fun district(city: City): String {
    if (!city.local) return city.displayName
    val context = LocalContext.current
    val label by
        produceState(context.widgetTitle(city), city) {
            value = context.widgetTitle(city)
            if (value == localText("定位中…", "Locating…")) {
                val name = withContext(Dispatchers.IO) { context.resolveDistrict(city) }
                value = name ?: localText("附近", "Nearby")
                if (name != null) withContext(Dispatchers.IO) { context.redrawWidgets() }
            }
        }
    return label
}
