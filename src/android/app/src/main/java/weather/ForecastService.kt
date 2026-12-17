package weather.sky

import android.app.job.*
import android.content.*
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.*

private const val FORECAST_JOB = 5912
internal const val HOUR_MS = 3_600_000L
internal const val DAILY_FORECAST_LIMIT = 96

internal enum class ForecastTrigger {
    Open,
    Scheduled,
    Manual,
}

// Count attempts, including failures. The ledger lives in the app process and
// covers all ordinary city forecasts, independently of warning subscriptions.
internal fun allowedForecast(
    trigger: ForecastTrigger,
    cached: Boolean,
    now: Long,
    previous: Long?,
    attempts: Int,
): Boolean {
    if (trigger == ForecastTrigger.Open && cached) return false
    if (attempts >= DAILY_FORECAST_LIMIT) return false
    val interval = if (trigger == ForecastTrigger.Manual) 60_000L else HOUR_MS
    return previous == null || now - previous >= interval
}

internal fun recentAttempts(history: String, now: Long) =
    history.split(',').mapNotNull { it.toLongOrNull() }.filter { it > now - 24 * HOUR_MS }

internal fun Context.openMeteoPaused() =
    getSharedPreferences("weather.usage", Context.MODE_PRIVATE).getLong("OpenMeteo.until", 0) >
        System.currentTimeMillis()

private const val MISSING_JOB = 5913

@Synchronized
internal fun Context.reserveForecast(
    city: City,
    trigger: ForecastTrigger,
    cached: Boolean,
): Boolean {
    val prefs = store()
    val now = System.currentTimeMillis()
    val history = recentAttempts(prefs.getString("forecast.attempts", "").orEmpty(), now)
    val key = "forecast.last:" + city.key
    val previous = prefs.getLong(key, 0).takeIf { it > 0 }
    if (!allowedForecast(trigger, cached, now, previous, history.size)) return false
    return prefs
        .edit()
        .putString("forecast.attempts", (history + now).joinToString(","))
        .putLong(key, now)
        .commit()
}

internal class ForecastLimited(val waitMillis: Long) : IOException("Provider rate limit")

internal fun Context.scheduleMissingForecasts(place: City) {
    if (System.currentTimeMillis() - store().getLong("forecast.last:" + place.key, 0) < HOUR_MS)
        return
    val jobs = getSystemService(JobScheduler::class.java)
    if (jobs.getPendingJob(MISSING_JOB) != null) return
    val job =
        JobInfo.Builder(MISSING_JOB, ComponentName(this, ForecastService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(1000)
            .build()
    if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS)
        Log.w("WeatherRefresh", "Cannot queue new locations")
}

internal fun Context.scheduleForecasts() {
    val jobs = getSystemService(JobScheduler::class.java)
    if (jobs.getPendingJob(FORECAST_JOB) != null) return
    val job =
        JobInfo.Builder(FORECAST_JOB, ComponentName(this, ForecastService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setPeriodic(HOUR_MS, HOUR_MS / 4)
            .build()
    if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS)
        Log.w("WeatherRefresh", "Could not schedule hourly weather")
}

class ForecastService : JobService() {
    private val tasks = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        tasks[params.jobId] =
            CoroutineScope(Dispatchers.Main).launch {
                withContext(Dispatchers.IO) {
                    val widgets = weatherWidgetIds().map { widgetPlace(it) }
                    val pinned = listOf(selected())
                    val others =
                        (widgets + saved()).sortedBy {
                            store().getLong("forecast.last:" + it.key, 0)
                        }
                    val order =
                        (pinned + others)
                            .distinctBy { it.key }
                            .filter {
                                (params.jobId != MISSING_JOB || !store().contains(it.key)) &&
                                    System.currentTimeMillis() -
                                        store().getLong("forecast.last:" + it.key, 0) >= HOUR_MS
                            }
                    // Preserve capacity for later hours, rotating through large city lists.
                    for (batch in order.take(4).chunked(2)) {
                        ensureActive()
                        loadLocations(
                            batch,
                            { readForecast(it, ForecastTrigger.Scheduled).forecast },
                        ) { _, _ ->
                        }
                        for (city in batch) {
                            ensureActive()
                            runCatching { updatedBulletin(city) }
                        }
                    }
                    redrawWidgets()
                }
                tasks.remove(params.jobId)
                jobFinished(params, false)
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        tasks.remove(params.jobId)?.cancel()
        return false
    }
}
