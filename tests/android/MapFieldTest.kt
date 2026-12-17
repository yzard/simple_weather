package weather.sky

import org.junit.Assert.*
import org.junit.Test

class MapFieldTest {
    @Test
    fun interpolationPreservesEdgesAndMissingObservations() {
        val samples = FloatArray(side * side) { it.toFloat() }
        val field = MapField(samples)
        assertEquals(middle.toFloat(), field.sample(.5f, .5f), .001f)
        assertEquals(samples.last(), field.sample(1f, 1f), .001f)
        assertEquals(.5f, field.sample(.5f / (side - 1), 0f), .001f)
        samples[middle] = Float.NaN
        assertTrue(field.sample(.5f, .5f).isNaN())
        assertTrue(field.sample(-.1f, .3f).isNaN())
    }

    @Test
    fun northerlyWindsFlowSouthAcrossTheBearingSeam() {
        val field =
            WindField(
                FloatArray(side * side) { 20f },
                FloatArray(side * side) { if (it % 2 == 0) 359f else 1f },
            )
        assertEquals(0f, field.east.sample(.5f / (side - 1), 0f), .001f)
        assertTrue(field.south.sample(.5f, .5f) > 19.9f)
        val path = field.traces().first()
        assertTrue(path[41] > path[1])
    }

    @Test
    fun mapScalesClampExtremesAndKeepZeroRainTransparent() {
        for (layer in Layer.entries) {
            val stops = layer.scaleStops()
            assertEquals(stops.size, layer.colors().size)
            assertEquals(0f, colorIndex(-100f, stops), .001f)
            assertEquals(stops.lastIndex.toFloat(), colorIndex(1000f, stops), .001f)
            stops.forEachIndexed { i, value ->
                assertEquals(i.toFloat(), colorIndex(value, stops), .001f)
            }
        }
        assertEquals(0f, Layer.Rain.colors().first().alpha, .001f)
    }
}
