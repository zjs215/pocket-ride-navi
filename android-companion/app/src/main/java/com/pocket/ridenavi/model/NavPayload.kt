package com.pocket.ridenavi.model

import org.json.JSONObject
import kotlin.math.roundToInt

enum class TurnType(val code: String, val labelZh: String) {
    STRAIGHT("straight", "直行"),
    LEFT("left", "左转"),
    RIGHT("right", "右转"),
    SLIGHT_LEFT("slight_left", "左前方"),
    SLIGHT_RIGHT("slight_right", "右前方"),
    UTURN("uturn", "掉头"),
    ROUNDABOUT("roundabout", "环岛"),
    DEST("dest", "到达目的地"),
    REROUTE("reroute", "重新规划路线"),
    UNKNOWN("unknown", "继续前行")
}

data class TelemetrySnapshot(
    val speedMps: Double = -1.0,
    val avgKmh: Double = 0.0,
    val tripKm: Double = 0.0,
    val paused: Boolean = false
)

data class NavPayload(
    val state: Int = 1,
    val turn: TurnType = TurnType.UNKNOWN,
    val dist: String = "--",
    val distM: Int = -1,
    val road: String = "",
    val remain: String = "",
    val speedMps: Double = -1.0,
    val avgKmh: Double = 0.0,
    val tripKm: Double = 0.0,
    val paused: Boolean = false,
    val ts: Long = System.currentTimeMillis() / 1000L
) {
    fun withTelemetry(t: TelemetrySnapshot): NavPayload = copy(
        speedMps = t.speedMps,
        avgKmh = t.avgKmh,
        tripKm = t.tripKm,
        paused = t.paused
    )

    fun toJsonString(): String {
        return JSONObject().apply {
            put("t", "nav")
            put("state", state)
            if (state == 1) {
                put("turn", turn.code)
                put("dist", dist)
                put("distM", distM)
                put("road", road)
                put("remain", remain)
                if (speedMps >= 0.0) {
                    put("spd", (speedMps * 100.0).roundToInt() / 100.0)
                    put("avg", (avgKmh * 10.0).roundToInt() / 10.0)
                    put("trip", (tripKm * 100.0).roundToInt() / 100.0)
                    put("paused", paused)
                }
            }
            put("ts", ts)
        }.toString()
    }

    fun contentSignature(): String = "$state|${turn.code}|$dist|$road|$remain|$paused"

    companion object {
        fun stopped(): NavPayload = NavPayload(state = 0)
    }
}

data class BandConfig(
    val keepOn: Boolean = true,
    val vibe: Boolean = true,
    val autoDim: Boolean = true
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("t", "cfg")
            put("keepOn", keepOn)
            put("vibe", vibe)
            put("autoDim", autoDim)
        }.toString()
    }
}
