package weather.sky

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Share active requests across jobs, app resumes and widget wake events.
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

internal fun forecastForTrigger(
    trigger: ForecastTrigger,
    cached: Forecast?,
    fetch: () -> Forecast,
): ForecastResult {
    if (trigger == ForecastTrigger.Open && cached != null) return ForecastResult(cached, false)
    return runCatching(fetch)
        .fold(
            onSuccess = { ForecastResult(it, false) },
            onFailure = { ForecastResult(cached, true) },
        )
}

// Bind the first frame to the same coordinates as subsequent updates. Resolve only
// requested pages, sharing the parsed snapshot between the sky, cards and city list.
internal class DisplayForecasts(
    cities: List<City>,
    private val updates: Map<String, Forecast>,
    read: (City) -> Forecast?,
) {
    private val initial = cities.associate { city -> city.key to lazy { read(city) } }

    operator fun get(key: String): Forecast? = updates[key] ?: initial[key]?.value
}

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
    if (cached == null) return
    val visible = this[key]
    if (visible == null || cached.updated > visible.updated ||
        (cached.updated == visible.updated && cached.displayTime > visible.displayTime)
    ) this[key] = cached
}
