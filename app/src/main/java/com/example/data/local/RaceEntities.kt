package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.example.domain.model.AntiCheatEvent
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.RaceResult
import com.example.domain.model.TrackPoint
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "race_results")
data class RaceResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val modeName: String,
    val participationTypeName: String,
    val durationMinutes: Int,
    val elapsedSeconds: Long,
    val distanceMeters: Double,
    val steps: Int,
    val caloriesBurned: Double,
    val avgPaceSecPerKm: Int,
    val opponentName: String?,
    val opponentDistanceMeters: Double?,
    val didWin: Boolean?,
    val suspicionScore: Int,
    val antiCheatStatusName: String,
    val triggeredEventsJson: String,
    val routePointsJson: String,
    val timestampMs: Long,
    val isFriendly: Boolean
)

@Entity(tableName = "training_progress")
data class TrainingProgressEntity(
    @PrimaryKey val dayNumber: Int,
    val isCompleted: Boolean,
    val completedAtMs: Long?
)

object RaceResultMapper {
    fun toDomain(entity: RaceResultEntity): RaceResult {
        return RaceResult(
            id = entity.id,
            title = entity.title,
            mode = runCatching { RaceMode.valueOf(entity.modeName) }.getOrDefault(RaceMode.SOLO),
            participationType = runCatching {
                RaceParticipationType.valueOf(entity.participationTypeName)
            }.getOrDefault(RaceParticipationType.SOLO),
            durationMinutes = entity.durationMinutes,
            elapsedSeconds = entity.elapsedSeconds,
            distanceMeters = entity.distanceMeters,
            steps = entity.steps,
            caloriesBurned = entity.caloriesBurned,
            avgPaceSecPerKm = entity.avgPaceSecPerKm,
            opponentName = entity.opponentName,
            opponentDistanceMeters = entity.opponentDistanceMeters,
            didWin = entity.didWin,
            suspicionScore = entity.suspicionScore,
            antiCheatStatus = runCatching {
                AntiCheatStatus.valueOf(entity.antiCheatStatusName)
            }.getOrDefault(AntiCheatStatus.VALID),
            triggeredEvents = decodeAntiCheatEvents(entity.triggeredEventsJson),
            routePoints = decodeTrackPoints(entity.routePointsJson),
            timestampMs = entity.timestampMs,
            isFriendly = entity.isFriendly
        )
    }

    fun toEntity(domain: RaceResult): RaceResultEntity {
        return RaceResultEntity(
            id = domain.id,
            title = domain.title,
            modeName = domain.mode.name,
            participationTypeName = domain.participationType.name,
            durationMinutes = domain.durationMinutes,
            elapsedSeconds = domain.elapsedSeconds,
            distanceMeters = domain.distanceMeters,
            steps = domain.steps,
            caloriesBurned = domain.caloriesBurned,
            avgPaceSecPerKm = domain.avgPaceSecPerKm,
            opponentName = domain.opponentName,
            opponentDistanceMeters = domain.opponentDistanceMeters,
            didWin = domain.didWin,
            suspicionScore = domain.suspicionScore,
            antiCheatStatusName = domain.antiCheatStatus.name,
            triggeredEventsJson = encodeAntiCheatEvents(domain.triggeredEvents),
            routePointsJson = encodeTrackPoints(domain.routePoints),
            timestampMs = domain.timestampMs,
            isFriendly = domain.isFriendly
        )
    }

    fun encodeAntiCheatEvents(events: List<AntiCheatEvent>): String {
        val arr = JSONArray()
        events.forEach { ev ->
            arr.put(JSONObject().apply {
                put("ts", ev.timestampMs)
                put("rule", ev.ruleName)
                put("desc", ev.description)
                put("pts", ev.points)
            })
        }
        return arr.toString()
    }

    fun decodeAntiCheatEvents(json: String): List<AntiCheatEvent> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx ->
                val obj = arr.getJSONObject(idx)
                AntiCheatEvent(
                    timestampMs = obj.optLong("ts", 0L),
                    ruleName = obj.optString("rule", ""),
                    description = obj.optString("desc", ""),
                    points = obj.optInt("pts", 0)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeTrackPoints(points: List<TrackPoint>): String {
        val arr = JSONArray()
        points.forEach { pt ->
            arr.put(JSONObject().apply {
                put("lat", pt.latitude)
                put("lng", pt.longitude)
                put("ts", pt.timestampMs)
                put("spd", pt.speedMps.toDouble())
                put("acc", pt.accuracyMeters.toDouble())
            })
        }
        return arr.toString()
    }

    fun decodeTrackPoints(json: String): List<TrackPoint> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx ->
                val obj = arr.getJSONObject(idx)
                TrackPoint(
                    latitude = obj.optDouble("lat", 0.0),
                    longitude = obj.optDouble("lng", 0.0),
                    timestampMs = obj.optLong("ts", 0L),
                    speedMps = obj.optDouble("spd", 0.0).toFloat(),
                    accuracyMeters = obj.optDouble("acc", 0.0).toFloat()
                )
            }
        }.getOrDefault(emptyList())
    }
}
