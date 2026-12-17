package weather.sky

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.*
import android.os.Build
import java.time.Instant
import kotlinx.coroutines.*

internal fun Context.weatherWidgetIds(): List<Int> {
    val manager = AppWidgetManager.getInstance(this)
    return listOf(Small::class.java, Medium::class.java, Large::class.java).flatMap {
        manager.getAppWidgetIds(ComponentName(this, it)).toList()
    }
}

// SCREEN_ON is only available to a runtime receiver. A non-wakeup alarm also
// handles the next solar transition if Android reclaims the widget process.
internal object WidgetClock {
    const val SOLAR_CHANGE = "weather.sky.SOLAR_CHANGE"
    private var receiver: WidgetWakeReceiver? = null

    @Synchronized
    fun schedule(context: Context, installed: Boolean, next: Instant?) {
        val app = context.applicationContext
        if (installed && receiver == null) {
            val filter =
                IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                    addAction(Intent.ACTION_USER_PRESENT)
                }
            val listener = WidgetWakeReceiver()
            if (Build.VERSION.SDK_INT >= 33)
                app.registerReceiver(listener, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(listener, filter)
            receiver = listener
        } else if (!installed) {
            receiver?.let { app.unregisterReceiver(it) }
            receiver = null
        }
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        val event =
            PendingIntent.getBroadcast(
                app,
                5104,
                Intent(app, WidgetWakeReceiver::class.java).setAction(SOLAR_CHANGE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (!installed || next == null) alarm.cancel(event)
        else {
            // A plain inexact set() can group a morning transition with alarms up to an hour later.
            // Bound the requested window without requiring exact-alarm access or waking the phone.
            val trigger = next.toEpochMilli()
            if (trigger - System.currentTimeMillis() <= 10 * 60_000L)
                alarm.set(AlarmManager.RTC, trigger, event)
            else alarm.setWindow(AlarmManager.RTC, trigger, 10 * 60_000L, event)
        }
    }
}

internal suspend fun Context.refreshWidgetCities(skip: City?) = coroutineScope {
    val places = weatherWidgetIds().map { widgetPlace(it) }.distinctBy { it.key }
    if (places.isEmpty()) {
        WidgetClock.schedule(this@refreshWidgetCities, false, null)
        return@coroutineScope
    }
    val targets = places.filter { it.key != skip?.key }
    if (targets.isEmpty()) return@coroutineScope
    targets
        .map { city ->
            async(Dispatchers.IO) {
                runCatching { refresh(city) }
                    .onFailure {
                        android.util.Log.w(
                            "WeatherRefresh",
                            "Widget request failed: ${it.javaClass.simpleName}",
                        )
                    }
            }
        }
        .awaitAll()
    redrawWidgets()
}

class WidgetWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            WidgetClock.SOLAR_CHANGE -> Unit
            else -> return
        }
        android.util.Log.i("WeatherRefresh", "Widget event ${intent.action}")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                context.applicationContext.refreshWidgetCities(null)
            } finally {
                pending.finish()
            }
        }
    }
}
