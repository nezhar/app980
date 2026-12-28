package com.nezhar.app980.robot

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

enum class Activity { UNKNOWN, CHARGING, CLEANING, PAUSED, IDLE, RETURNING, EMPTYING, STUCK }

/** Everything the robot has reported so far. Messages are partial and merged by top-level key. */
class RobotState(val raw: JsonObject = JsonObject(emptyMap())) {
    fun merge(reported: JsonObject) = RobotState(JsonObject(raw + reported))

    private val mission = raw.obj("cleanMissionStatus")

    val name: String? = raw.string("name")
    val battery: Int? = raw.int("batPct")
    val binFull: Boolean = raw.obj("bin").bool("full") == true
    val binMissing: Boolean = raw.obj("bin").bool("present") == false
    val error: Int = mission.int("error") ?: 0
    val notReady: Int = mission.int("notReady") ?: 0
    val minutes: Int? = mission.int("mssnM")?.takeIf { it > 0 }
    val lastCommand: JsonObject? = raw.obj("lastCommand")

    // Null when this robot doesn't support the setting.
    val passes: Passes? = raw.bool("noAutoPasses")?.takeIf { can("multiPass") }?.let { manual ->
        if (!manual) Passes.AUTO else if (raw.bool("twoPass") == true) Passes.TWO else Passes.ONE
    }
    val carpetBoost: CarpetBoost? = raw.bool("carpetBoost")?.takeIf { can("carpetBoost") }?.let { auto ->
        if (raw.bool("vacHigh") == true) CarpetBoost.PERFORMANCE else if (auto) CarpetBoost.AUTO else CarpetBoost.ECO
    }
    val edgeClean: EdgeClean? = raw.bool("openOnly")?.takeIf { can("edge") }?.let { openOnly ->
        if (openOnly) EdgeClean.OFF else EdgeClean.ON
    }
    val fullBin: FullBin? = raw.bool("binPause")?.takeIf { can("binFullDetect") }?.let { pause ->
        if (pause) FullBin.PAUSE else FullBin.KEEP_CLEANING
    }
    val canEmptyBin: Boolean = raw.bool("evacAllowed") == true

    val activity: Activity = when (mission.string("phase")) {
        null -> Activity.UNKNOWN
        "charge" -> Activity.CHARGING
        "run", "new", "resume" -> Activity.CLEANING
        "stop", "pause" -> if ((mission.string("cycle") ?: "none") == "none") Activity.IDLE else Activity.PAUSED
        "hmUsrDock", "hmPostMsn", "hmMidMsn", "dock" -> Activity.RETURNING
        "evac" -> Activity.EMPTYING
        "stuck" -> Activity.STUCK
        else -> Activity.UNKNOWN
    }

    /** Capabilities are version numbers; 0 or missing means unsupported. */
    private fun can(capability: String): Boolean {
        val capabilities = raw.obj("cap") ?: return false
        return (capabilities.int(capability) ?: 0) > 0
    }

    /** Current map version by map id. It changes whenever the map is updated. */
    val mapVersions: Map<String, String> =
        (raw["pmaps"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .flatMap { it.entries }
            .mapNotNull { (id, version) -> (version as? JsonPrimitive)?.contentOrNull?.let { id to it } }
            .toMap()
}

/** Arguments of a room or zone clean, as captured from the robot's last command. */
class RoomPayload private constructor(val json: JsonObject) {
    val regionCount: Int get() = (json["regions"] as JsonArray).size

    val suggestedName: String?
        get() = (json["regions"] as JsonArray).filterIsInstance<JsonObject>()
            .mapNotNull { it.string("region_name") }.joinToString(", ").ifEmpty { null }

    /** Uses the robot's current map version, since a saved one goes stale. */
    fun withCurrentMap(state: RobotState): RoomPayload {
        val version = state.mapVersions[json.string("pmap_id")] ?: return this
        return RoomPayload(JsonObject(json + ("user_pmapv_id" to JsonPrimitive(version))))
    }

    companion object {
        private val keys = listOf("ordered", "pmap_id", "regions", "user_pmapv_id")

        /** One run through all [payloads] in order, or null if they are on different maps. */
        fun combine(payloads: List<RoomPayload>): RoomPayload? {
            val first = payloads.firstOrNull() ?: return null
            if (payloads.size == 1) return first
            if (payloads.any { it.json.string("pmap_id") != first.json.string("pmap_id") }) return null
            val regions = payloads.flatMap { it.json["regions"] as JsonArray }
                .distinctBy { region -> (region as? JsonObject)?.let { it["type"] to it["region_id"] } ?: region }
            return RoomPayload(
                JsonObject(first.json + mapOf("ordered" to JsonPrimitive(1), "regions" to JsonArray(regions))),
            )
        }

        fun from(command: JsonObject?): RoomPayload? {
            if (command == null || command.string("pmap_id") == null) return null
            if ((command["regions"] as? JsonArray).isNullOrEmpty()) return null
            return RoomPayload(JsonObject(command.filterKeys { it in keys }))
        }
    }
}

internal fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject
internal fun JsonObject?.string(key: String): String? =
    (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
internal fun JsonObject?.int(key: String): Int? = (this?.get(key) as? JsonPrimitive)?.doubleOrNull?.toInt()
internal fun JsonObject?.bool(key: String): Boolean? = (this?.get(key) as? JsonPrimitive)?.booleanOrNull
