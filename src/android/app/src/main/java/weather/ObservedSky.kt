package weather.sky

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.delay

// A warning can be issued well before an event starts. Only use an observed,
// active event for the regional backdrop, never to replace point forecast data.
internal fun observationEnd(
    now: Instant,
    expires: Instant?,
    sent: String,
    field: (String) -> String,
): Instant? {
    if (expires == null || field("certainty") != "Observed" || field("urgency") == "Past")
        return null
    return try {
        val starts = listOf(sent, field("effective"), field("onset")).filter { it.isNotBlank() }
        if (starts.any { OffsetDateTime.parse(it).toInstant() > now }) return null
        val ends = field("ends").takeIf { it.isNotBlank() }?.let { OffsetDateTime.parse(it).toInstant() }
        minOf(expires, ends ?: expires, now.plusSeconds(3600)).takeIf { it > now }
    } catch (_: DateTimeParseException) {
        null
    }
}

private val warningSuffix = Regex("""(?: (?:warning|advisory)|(?:红色|橙色|黄色|蓝色)?预警(?:信号)?)$""")

internal fun Signal.observedScene(now: Instant): SkyScene? {
    if (observedUntil == null || now >= observedUntil || now < sent) return null
    // Match event types, never free-text descriptions, directions or watches.
    return when (event.trim().lowercase().replace(warningSuffix, "")) {
        "dust storm", "duststorm", "blowing dust", "sandstorm", "sand storm",
        "扬沙", "沙尘", "沙尘暴", "强沙尘暴", "特强沙尘暴" -> SkyScene.BlowingDust
        "hail", "hailstorm", "冰雹" -> SkyScene.Hail
        "hurricane", "typhoon", "飓风", "台风", "强台风", "超强台风" -> SkyScene.Hurricane
        "tropical storm", "severe tropical storm", "热带风暴", "强热带风暴" -> SkyScene.TropicalStorm
        else -> null
    }
}

@Composable
internal fun weatherScene(city: City, forecast: Forecast): SkyScene {
    val context = LocalContext.current
    val local = remember(forecast) { forecast.scene() }
    val revision = context.store().getLong("bulletin:" + city.key, 0L)
    val regional by key(city.key, revision) {
        produceState<SkyScene?>(null) {
            if (revision == 0L) return@produceState
            val signals = context.storedBulletin(city)?.signals ?: return@produceState
            while (true) {
                val now = Instant.now()
                val active = signals.firstOrNull { it.observedScene(now) != null }
                value = active?.observedScene(now)
                val end = active?.observedUntil ?: break
                delay((end.toEpochMilli() - now.toEpochMilli()).coerceAtLeast(1L))
            }
        }
    }
    return if (local == SkyScene.Hail) local else regional ?: local
}
