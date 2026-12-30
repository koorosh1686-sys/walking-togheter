package com.example.domain.logic

import com.example.data.remote.RoomParticipantDto
import kotlin.math.abs

/**
 * Single authoritative multiplayer standings comparator matching backend
 * `RaceRoomsService.compareParticipantsByRank` exactly:
 *
 * 1. Eligibility tier:
 *    - Tier 0: eligible (!disqualified && riskLevel != "UNDER_REVIEW")
 *    - Tier 1: UNDER_REVIEW (pending verification)
 *    - Tier 2: disqualified
 * 2. Authoritative validated GPS distance (meters), descending (0.01m tie epsilon).
 * 3. Tie-breaker ONLY when distance is identical within 0.01m: higher steps descending.
 * 4. Final deterministic tie-breaker: userId ascending.
 *
 * Steps are NEVER compared against another participant's distance.
 */
object RaceStandings {
    const val DISTANCE_TIE_EPSILON_METERS = 0.01

    private fun eligibilityTier(disqualified: Boolean, riskLevel: String): Int = when {
        disqualified -> 2
        riskLevel.equals("UNDER_REVIEW", ignoreCase = true) -> 1
        else -> 0
    }

    data class RankedParticipant(
        val participant: RoomParticipantDto,
        val authoritativeMeters: Double,
        val rank: Int?
    )

    fun rankParticipants(
        participants: List<RoomParticipantDto>,
        currentUserId: String,
        selfServerAcceptedMeters: Double?
    ): List<RankedParticipant> {
        val withMeters = participants.map { p ->
            val rawMeters = if (p.userId == currentUserId && selfServerAcceptedMeters != null &&
                selfServerAcceptedMeters.isFinite() && selfServerAcceptedMeters >= 0.0
            ) {
                maxOf(p.distanceMeters, selfServerAcceptedMeters)
            } else {
                p.distanceMeters
            }
            p to rawMeters.coerceAtLeast(0.0)
        }

        val sorted = withMeters.sortedWith { (a, aMeters), (b, bMeters) ->
            val tierDiff = eligibilityTier(a.disqualified, a.riskLevel) -
                eligibilityTier(b.disqualified, b.riskLevel)
            if (tierDiff != 0) return@sortedWith tierDiff

            if (abs(aMeters - bMeters) > DISTANCE_TIE_EPSILON_METERS) {
                return@sortedWith bMeters.compareTo(aMeters)
            }

            val stepDiff = b.steps.compareTo(a.steps)
            if (stepDiff != 0) return@sortedWith stepDiff

            a.userId.compareTo(b.userId)
        }

        var nextRank = 1
        return sorted.map { (p, meters) ->
            val tier = eligibilityTier(p.disqualified, p.riskLevel)
            val assignedRank = if (tier == 0) nextRank++ else null
            RankedParticipant(
                participant = p,
                authoritativeMeters = meters,
                rank = assignedRank
            )
        }
    }
}
