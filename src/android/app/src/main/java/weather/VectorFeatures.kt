package weather.sky

import com.google.protobuf.CodedInputStream

// Mapbox Vector Tile 2.1. Read just the layers used by the weather map. Keys and
// values can follow features, so resolve the tag indices after reading each layer.
internal class VectorFeature(
    val layer: String,
    val extent: Int,
    val kind: String,
    val rank: Int,
    val name: String,
    private val commands: ByteArray,
) {
    fun geometry(visit: (Int, Float, Float) -> Unit) {
        val input = CodedInputStream.newInstance(commands)
        var x = 0
        var y = 0
        while (!input.isAtEnd) {
            val command = input.readUInt32()
            val operation = command and 7
            val count = command ushr 3
            if (operation == 7 && count == 1) {
                visit(7, 0f, 0f)
                continue
            }
            require(operation == 1 || operation == 2)
            require(count in 1..commands.size / 2)
            repeat(count) {
                x += input.readSInt32()
                y += input.readSInt32()
                visit(operation, x.toFloat() / extent, y.toFloat() / extent)
            }
        }
    }
}

private inline fun ByteArray.fields(read: CodedInputStream.(Int) -> Boolean) {
    val stream = CodedInputStream.newInstance(this)
    while (!stream.isAtEnd) {
        val tag = stream.readTag()
        if (!stream.read(tag)) require(stream.skipField(tag))
    }
}

private fun ByteArray.attribute(): String {
    var value = ""
    fields { tag ->
        value =
            when (tag) {
                10 -> readStringRequireUtf8()
                32,
                40 -> readInt64().toString()
                48 -> readSInt64().toString()
                else -> return@fields false
            }
        true
    }
    return value
}

private val usedLayers = setOf("water", "waterway", "transportation", "boundary", "place")

internal fun readVectorTile(bytes: ByteArray, consume: (VectorFeature) -> Unit) {
    bytes.fields { tag ->
        if (tag != 26) return@fields false
        val layer = readByteArray()
        var name = ""
        var extent = 4096
        val keys = mutableListOf<String>()
        val values = mutableListOf<String>()
        val features = mutableListOf<ByteArray>()
        layer.fields layerField@{ field ->
            if (name.isNotEmpty() && name !in usedLayers) return@layerField false
            when (field) {
                10 -> name = readStringRequireUtf8()
                18 -> features.add(readByteArray())
                26 -> keys.add(readStringRequireUtf8())
                34 -> values.add(readByteArray().attribute())
                40 -> extent = readUInt32()
                else -> return@layerField false
            }
            true
        }
        if (name in usedLayers && extent > 0)
            for (feature in features) {
                var kind = ""
                var rank = 100
                var local = ""
                var preferred = ""
                var geometry: ByteArray? = null
                feature.fields featureField@{ field ->
                    when (field) {
                        18 -> {
                            val tags = CodedInputStream.newInstance(readByteArray())
                            while (!tags.isAtEnd) {
                                val key = keys.getOrNull(tags.readUInt32())
                                val value = values.getOrNull(tags.readUInt32()) ?: continue
                                when (key) {
                                    "class" -> kind = value
                                    "name" -> local = value
                                    "name:$weatherLanguage" -> preferred = value
                                    "rank",
                                    "admin_level" -> rank = value.toIntOrNull() ?: rank
                                }
                            }
                        }
                        34 -> geometry = readByteArray()
                        else -> return@featureField false
                    }
                    true
                }
                geometry?.let {
                    consume(
                        VectorFeature(name, extent, kind, rank, preferred.ifBlank { local }, it)
                    )
                }
            }
        true
    }
}
