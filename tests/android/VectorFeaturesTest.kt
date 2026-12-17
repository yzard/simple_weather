package weather.sky

import com.google.protobuf.CodedOutputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class VectorFeaturesTest {
    private fun message(write: CodedOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        val output = CodedOutputStream.newInstance(buffer)
        output.write()
        output.flush()
        return buffer.toByteArray()
    }

    @Test
    fun labelsResolveAfterFeaturesAndUseNativeCoordinates() {
        val point = message {
            writeUInt32NoTag(9)
            writeSInt32NoTag(500)
            writeSInt32NoTag(250)
        }
        val layer = message {
            writeUInt32(15, 2)
            writeString(1, "place")
            writeByteArray(
                2,
                message {
                    writeByteArray(2, byteArrayOf(0, 0, 1, 1, 2, 2, 3, 3))
                    writeByteArray(4, point)
                },
            )
            for (key in listOf("class", "name", "name:zh", "rank")) writeString(3, key)
            for (value in listOf("city", "Tokyo", "东京")) writeByteArray(
                4,
                message { writeString(1, value) },
            )
            writeByteArray(4, message { writeSInt64(6, 3L) })
            writeUInt32(5, 1000)
        }
        val features = mutableListOf<VectorFeature>()
        readVectorTile(message { writeByteArray(3, layer) }, features::add)
        val city = features.single()
        assertEquals("东京", city.name)
        assertEquals("city", city.kind)
        assertEquals(3, city.rank)
        val points = mutableListOf<Pair<Float, Float>>()
        city.geometry { _, x, y -> points.add(x to y) }
        assertEquals(listOf(.5f to .25f), points)
    }

    @Test
    fun roadsDecodeSignedDeltas() {
        val feature =
            VectorFeature("transportation", 10, "primary", 1, "", byteArrayOf(9, 8, 6, 10, 3, 2))
        val points = mutableListOf<Pair<Float, Float>>()
        feature.geometry { _, x, y -> points.add(x to y) }
        assertEquals(listOf(.4f to .3f, .2f to .4f), points)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidGeometryCannotLoopIndefinitely() {
        VectorFeature("water", 10, "", 0, "", byteArrayOf(0)).geometry { _, _, _ -> fail() }
    }
}
