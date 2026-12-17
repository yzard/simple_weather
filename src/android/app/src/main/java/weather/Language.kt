package weather.sky

import java.util.Locale

internal val usesChinese: Boolean
    get() = Locale.getDefault().language == "zh"

internal val weatherLanguage: String
    get() = if (usesChinese) "zh" else "en"

internal fun localText(chinese: String, english: String) = if (usesChinese) chinese else english

internal val myLocationLabel: String
    get() = localText(LOCAL, "My Location")

// Keep serialized names and location identifiers stable across language changes.
internal val City.displayName: String
    get() =
        when (name) {
            LOCAL -> myLocationLabel
            "上海" -> localText(name, "Shanghai")
            "北京" -> localText(name, "Beijing")
            "深圳" -> localText(name, "Shenzhen")
            else -> name
        }
