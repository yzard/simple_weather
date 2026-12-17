package weather.sky

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Share only active requests. A new wake or resume after completion always goes online.
internal class ForecastRequests {
    private val active = ConcurrentHashMap<String, FutureTask<Result<Forecast>>>()

    fun load(key: String, fetch: () -> Forecast): Forecast {
        val task = FutureTask { runCatching(fetch) }
        val pending = active.putIfAbsent(key, task)
        if (pending != null) return pending.get().getOrThrow()
        try {
            task.run()
            return task.get().getOrThrow()
        } finally {
            active.remove(key, task)
        }
    }
}

internal data class ForecastResult(val forecast: Forecast?, val offline: Boolean)

internal fun networkFirst(fetch: () -> Forecast, fallback: () -> Forecast?): ForecastResult =
    runCatching(fetch)
        .fold(
            onSuccess = { ForecastResult(it, false) },
            onFailure = { ForecastResult(fallback(), true) },
        )

internal fun Context.refreshOrCached(city: City) = networkFirst({ refresh(city) }, { cache(city) })

// Publish each result on the caller's dispatcher without waiting for slower locations.
internal suspend fun loadLocations(
    cities: List<City>,
    load: (City) -> Forecast?,
    publish: (String, Forecast?) -> Unit,
) = coroutineScope {
    for (city in cities.distinctBy { it.key }) {
        launch {
            val result = withContext(Dispatchers.IO) { load(city) }
            publish(city.key, result)
        }
    }
}

internal fun MutableMap<String, Forecast>.showCached(key: String, cached: Forecast?) {
    if (cached != null && key !in this) this[key] = cached
}
