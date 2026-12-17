package weather.sky

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.*

fun recentFix(nowNanos: Long, fixNanos: Long) =
    fixNanos > 0 && nowNanos - fixNanos in 0L..300_000_000_000L

internal enum class LocationAccess {
    None,
    Approximate,
    Precise,
}

internal fun Context.locationAccess(): LocationAccess =
    when {
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED -> LocationAccess.Precise
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED -> LocationAccess.Approximate
        else -> LocationAccess.None
    }

internal fun locationProviders(access: LocationAccess) =
    when (access) {
        LocationAccess.Precise ->
            listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        LocationAccess.Approximate -> listOf(LocationManager.NETWORK_PROVIDER, "fused")
        LocationAccess.None -> emptyList()
    }

private suspend fun Context.requestFix(manager: LocationManager, provider: String, timeout: Long) =
    withTimeoutOrNull(timeout) {
        if (
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                    PackageManager.PERMISSION_GRANTED
        )
            return@withTimeoutOrNull null
        suspendCancellableCoroutine<Location?> { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                signal,
                ContextCompat.getMainExecutor(this@requestFix),
            ) {
                if (continuation.isActive) continuation.resume(it)
            }
        }
    }

internal suspend fun Context.oneFix(access: LocationAccess): City? {
    if (access == LocationAccess.None) return null
    val manager = getSystemService(LocationManager::class.java)
    try {
        val providers =
            locationProviders(access).filter {
                it in manager.allProviders && manager.isProviderEnabled(it)
            }
        val precise = access == LocationAccess.Precise
        val now = SystemClock.elapsedRealtimeNanos()
        val cached =
            providers
                .mapNotNull { manager.getLastKnownLocation(it) }
                .filter { recentFix(now, it.elapsedRealtimeNanos) }
                .maxByOrNull { it.elapsedRealtimeNanos }
        if (
            cached != null &&
                (!precise ||
                    (cached.hasAccuracy() &&
                        cached.accuracy <= 100f &&
                        now - cached.elapsedRealtimeNanos <= 30_000_000_000L))
        ) {
            return City(LOCAL, cached.latitude, cached.longitude)
        }
        var best: Location? = null
        val deadline = SystemClock.elapsedRealtime() + 10000L
        for ((index, provider) in providers.withIndex()) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            val timeout = if (index == providers.lastIndex) remaining else (remaining * 2 / 3)
            val fix = requestFix(manager, provider, timeout) ?: continue
            if (!recentFix(SystemClock.elapsedRealtimeNanos(), fix.elapsedRealtimeNanos)) continue
            if (!precise || (fix.hasAccuracy() && fix.accuracy <= 100f))
                return City(LOCAL, fix.latitude, fix.longitude)
            if (
                best == null ||
                    !best.hasAccuracy() ||
                    (fix.hasAccuracy() && fix.accuracy < best.accuracy)
            )
                best = fix
        }
        return (best ?: cached)?.let { City(LOCAL, it.latitude, it.longitude) }
    } catch (_: SecurityException) {
        return null
    } catch (_: IllegalArgumentException) {
        return null
    }
}
