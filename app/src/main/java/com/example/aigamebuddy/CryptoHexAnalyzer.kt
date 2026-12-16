package com.example.aigamebuddy

/**
 * Safe, offline Crypto Hex analysis contract.
 *
 * Coordinates are normalized to the captured frame (0..1). No screen
 * coordinates are assumed: a calibration must be measured for the device.
 * This analyzer never dispatches gestures.
 */
enum class CryptoHexScreenType { MENU, INSTRUCTIONS, GAMEPLAY, COOLDOWN, RESULT, OTHER_GAME, UNKNOWN }
enum class CryptoHexDecisionStatus { WAIT, OBSERVE, NEED_RULE_VALIDATION, PROPOSAL_READY, REJECTED }

data class NormalizedPoint(val x: Float, val y: Float) {
    fun isInsideUnitSquare(): Boolean = x in 0f..1f && y in 0f..1f
}

data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun isValid(): Boolean =
        left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && left < right && top < bottom

    fun contains(point: NormalizedPoint): Boolean =
        isValid() && point.x >= left && point.x <= right && point.y >= top && point.y <= bottom
}

/**
 * Must be calibrated against the actual captured screen.
 * tileSlotZones keys must be exactly 0, 1, 2. Forbidden zones should cover
 * the floating Android overlay, ad banner, and bottom navigation/system bar.
 */
data class CryptoHexSafeZones(
    val boardZone: NormalizedRect,
    val tileSlotZones: Map<Int, NormalizedRect>,
    val forbiddenZones: List<NormalizedRect>,
    val calibratedForFrameWidth: Int,
    val calibratedForFrameHeight: Int
) {
    fun isValid(): Boolean =
        boardZone.isValid() &&
            tileSlotZones.keys == setOf(0, 1, 2) &&
            tileSlotZones.values.all { it.isValid() } &&
            forbiddenZones.all { it.isValid() } &&
            calibratedForFrameWidth > 0 && calibratedForFrameHeight > 0

    fun isForbidden(point: NormalizedPoint): Boolean =
        forbiddenZones.any { it.contains(point) }

    fun isSafeSource(slot: Int, point: NormalizedPoint): Boolean {
        val zone = tileSlotZones[slot] ?: return false
        return point.isInsideUnitSquare() && zone.contains(point) && !isForbidden(point)
    }

    fun isSafeDestination(point: NormalizedPoint): Boolean =
        point.isInsideUnitSquare() && boardZone.contains(point) && !isForbidden(point)
}

data class CryptoHexTile(
    val slot: Int,
    val topColor: String?,
    val present: Boolean,
    val center: NormalizedPoint
)

data class CryptoHexPlacementCandidate(
    val tileSlot: Int,
    val destination: NormalizedPoint,
    val destinationIsValidCell: Boolean,
    val estimatedScoreGain: Int? = null,
    val confidence: Float,
    val colorMatchReason: String
)

/** Structured, reviewable drag proposal; it is not an instruction to execute. */
data class CryptoHexDragProposal(
    val action: String = "drag",
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val dominantTileColor: String,
    val reason: String,
    val tileSlot: Int,
    val estimatedScoreGain: Int?
)

data class CryptoHexObservation(
    val screenType: CryptoHexScreenType,
    val score: Int?,
    val timerSeconds: Int?,
    val boardConfidence: Float,
    val boardBoundsValid: Boolean,
    val tiles: List<CryptoHexTile>,
    val rulesValidated: Boolean = false
)

data class CryptoHexDecision(
    val status: CryptoHexDecisionStatus,
    val reason: String,
    val proposal: CryptoHexDragProposal? = null
)

data class CryptoHexExperience(
    val timestampMs: Long,
    val screenType: CryptoHexScreenType,
    val scoreBefore: Int?,
    val scoreAfter: Int?,
    val timerBefore: Int?,
    val timerAfter: Int?,
    val dragFrom: NormalizedPoint?,
    val dragTo: NormalizedPoint?,
    val boardChanged: Boolean?,
    val note: String
)

object CryptoHexAnalyzer {
    private const val MIN_BOARD_CONFIDENCE = 0.90f
    private const val MIN_CANDIDATE_CONFIDENCE = 0.95f

    fun decide(
        observation: CryptoHexObservation,
        safeZones: CryptoHexSafeZones?,
        candidates: List<CryptoHexPlacementCandidate> = emptyList()
    ): CryptoHexDecision {
        when (observation.screenType) {
            CryptoHexScreenType.MENU,
            CryptoHexScreenType.INSTRUCTIONS,
            CryptoHexScreenType.COOLDOWN,
            CryptoHexScreenType.RESULT,
            CryptoHexScreenType.OTHER_GAME -> return CryptoHexDecision(
                CryptoHexDecisionStatus.WAIT,
                "Bukan gameplay aktif; tidak ada drag yang diusulkan."
            )
            CryptoHexScreenType.UNKNOWN -> return CryptoHexDecision(
                CryptoHexDecisionStatus.OBSERVE,
                "Jenis layar belum dikenali dengan yakin."
            )
            CryptoHexScreenType.GAMEPLAY -> Unit
        }

        if (observation.timerSeconds == null || observation.timerSeconds <= 0) {
            return CryptoHexDecision(CryptoHexDecisionStatus.WAIT, "Timer tidak aktif atau belum terbaca.")
        }
        if (!observation.boardBoundsValid || observation.boardConfidence < MIN_BOARD_CONFIDENCE) {
            return CryptoHexDecision(CryptoHexDecisionStatus.OBSERVE, "Batas atau pembacaan papan belum cukup yakin.")
        }
        if (safeZones == null || !safeZones.isValid()) {
            return CryptoHexDecision(
                CryptoHexDecisionStatus.OBSERVE,
                "Kalibrasi zona aman belum tersedia; koordinat drag ditolak."
            )
        }
        if (observation.tiles.size != 3 || observation.tiles.map { it.slot }.toSet() != setOf(0, 1, 2)) {
            return CryptoHexDecision(CryptoHexDecisionStatus.OBSERVE, "Tiga slot tile belum terdeteksi lengkap.")
        }
        if (!observation.rulesValidated) {
            return CryptoHexDecision(
                CryptoHexDecisionStatus.NEED_RULE_VALIDATION,
                "Aturan penempatan dan penggabungan belum divalidasi melalui permainan manual."
            )
        }

        val valid = candidates.mapNotNull { candidate ->
            val tile = observation.tiles.firstOrNull { it.slot == candidate.tileSlot } ?: return@mapNotNull null
            val color = tile.topColor?.trim().orEmpty()
            val sourceSafe = tile.present && safeZones.isSafeSource(tile.slot, tile.center)
            val destinationSafe = candidate.destinationIsValidCell &&
                safeZones.isSafeDestination(candidate.destination)
            val confidenceSafe = candidate.confidence >= MIN_CANDIDATE_CONFIDENCE
            val reasonPresent = candidate.colorMatchReason.isNotBlank()
            if (sourceSafe && destinationSafe && confidenceSafe && reasonPresent && color.isNotBlank() &&
                candidate.estimatedScoreGain != null
            ) candidate to tile else null
        }

        val best = valid.maxByOrNull { it.first.estimatedScoreGain ?: Int.MIN_VALUE }
            ?: return CryptoHexDecision(
                CryptoHexDecisionStatus.REJECTED,
                "Semua kandidat ditolak: sumber harus berada di salah satu dari 3 slot tile, tujuan di papan, dan keduanya di luar zona terlarang."
            )

        val candidate = best.first
        val tile = best.second
        val proposal = CryptoHexDragProposal(
            startX = tile.center.x,
            startY = tile.center.y,
            endX = candidate.destination.x,
            endY = candidate.destination.y,
            dominantTileColor = tile.topColor!!.trim(),
            reason = candidate.colorMatchReason,
            tileSlot = tile.slot,
            estimatedScoreGain = candidate.estimatedScoreGain
        )
        return CryptoHexDecision(
            CryptoHexDecisionStatus.PROPOSAL_READY,
            "Kandidat lolos zona aman. Ini hanya proposal simulasi; tidak ada sentuhan yang dikirim.",
            proposal
        )
    }
}

object CryptoHexExperienceRecorder {
    private val entries = java.util.concurrent.CopyOnWriteArrayList<CryptoHexExperience>()

    fun record(entry: CryptoHexExperience) {
        entries.add(entry)
        while (entries.size > 100) entries.removeAt(0)
        ExperienceMemory.record(
            "Crypto Hex / ${entry.screenType.name.lowercase()}",
            "OBSERVASI",
            "Skor ${entry.scoreBefore ?: "?"}->${entry.scoreAfter ?: "?"}; " +
                "timer ${entry.timerBefore ?: "?"}->${entry.timerAfter ?: "?"}; " +
                "board_changed=${entry.boardChanged ?: "?"}; ${entry.note}"
        )
    }

    fun recent(): List<CryptoHexExperience> = entries.toList()
}
