package weather.sky

import org.junit.Assert.*
import org.junit.Test

class RelayBaseTest {
    @Test
    fun normalizeBases() {
        assertEquals(
            "https://relay.example/weather",
            relayBaseUrl(" https://RELAY.EXAMPLE:443/weather/ "),
        )
        assertEquals(
            "https://test.example:9443/a/weather",
            relayBaseUrl("https://test.example:9443/a/weather/"),
        )
        assertEquals("https://test.example", relayBaseUrl("https://test.example/"))
    }

    @Test
    fun rejectAmbiguousBases() {
        for (url in
            listOf(
                "",
                "http://x",
                "https://a@x",
                "https://x:70000",
                "https://x/?key",
                "https://x/#y",
                "https://x/a/../b",
                "https://x/%2F",
                "https://x/weather/v1/events",
                "https://x/weather/health",
            )) assertNull(url, relayBaseUrl(url))
    }
}
