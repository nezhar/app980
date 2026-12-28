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
