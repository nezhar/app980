package com.nezhar.app980.robot

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A cleaning preference value, stored by the robot as one or two flags. */
sealed interface Setting {
    val wire: JsonObject
}

enum class Passes(noAutoPasses: Boolean, twoPass: Boolean) : Setting {
    AUTO(false, false), ONE(true, false), TWO(true, true);

    override val wire = flags("noAutoPasses" to noAutoPasses, "twoPass" to twoPass)
}

enum class CarpetBoost(carpetBoost: Boolean, vacHigh: Boolean) : Setting {
    AUTO(true, false), PERFORMANCE(false, true), ECO(false, false);

    override val wire = flags("carpetBoost" to carpetBoost, "vacHigh" to vacHigh)
}

enum class EdgeClean(on: Boolean) : Setting {
    ON(true), OFF(false);

    override val wire = flags("openOnly" to !on)
}

enum class FullBin(pause: Boolean) : Setting {
    KEEP_CLEANING(false), PAUSE(true);

    override val wire = flags("binPause" to pause)
}

private fun flags(vararg values: Pair<String, Boolean>) =
    JsonObject(values.associate { (key, value) -> key to JsonPrimitive(value) })
