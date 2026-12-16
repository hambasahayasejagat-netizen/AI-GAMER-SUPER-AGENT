package com.example.aigamebuddy

/**
 * Safe, offline analysis contract for Crypto Hex.
 *
 * This module deliberately does not decode screenshots or dispatch gestures.
 * A future vision adapter must provide measured observations and validated
 * candidate placements before this planner can return an executable proposal.
 */
enum class CryptoHexScreenType { MENU, INSTRUCTIONS, GAMEPLAY, COOLDOWN, RESULT, UNKNOWN }
enum class CryptoHexDecisionStatus { WAIT, OBSERVE, NEED_RULE_VALIDATION, PROPOSAL_READY, REJECTED }

data class NormalizedPoint(val x: Float, val y: Float) {
    fun isInsideUnitSquare(): Boolean = x in 0f..1f && y in 0f..1f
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
    val confidence: Float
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
    val tileSlot: Int? = null,
    val dragFrom: NormalizedPoint? = null,
    val dragTo: NormalizedPoint? = null,
    val estimatedScoreGain: Int? = null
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
        candidates: List<CryptoHexPlacementCandidate> = emptyList()
    ): CryptoHexDecision {
        when (observation.screenType) {
            CryptoHexScreenType.MENU,
            CryptoHexScreenType.INSTRUCTIONS,
            CryptoHexScreenType.COOLDOWN,
            CryptoHexScreenType.RESULT -> return CryptoHexDecision(
                CryptoHexDecisionStatus.WAIT,
                "Layar bukan gameplay aktif; tidak ada drag yang diusulkan."
            )
            CryptoHexScreenType.UNKNOWN -> return CryptoHexDecision(
                CryptoHexDecisionStatus.OBSERVE,
                "Jenis layar belum dikenali dengan yakin."
            )
            CryptoHexScreenType.GAMEPLAY -> Unit
        }

        if (observation.timerSeconds != null && observation.timerSeconds <= 0) {
            return CryptoHexDecision(CryptoHexDecisionStatus.WAIT, "Timer telah habis atau tidak aktif.")
        }
        if (!observation.boardBoundsValid || observation.boardConfidence < MIN_BOARD_CONFIDENCE) {
            return CryptoHexDecision(CryptoHexDecisionStatus.OBSERVE, "Batas atau pembacaan papan belum cukup yakin.")
        }
        if (observation.tiles.size != 3 || observation.tiles.map { it.slot }.toSet() != setOf(0, 1, 2)) {
            return CryptoHexDecision(CryptoHexDecisionStatus.OBSERVE, "Tiga slot tile belum terdeteksi secara lengkap.")
        }
        if (!observation.rulesValidated) {
            return CryptoHexDecision(
                CryptoHexDecisionStatus.NEED_RULE_VALIDATION,
                "Aturan penempatan dan penggabungan Crypto Hex belum divalidasi dari beberapa langkah manual."
            )
        }

        val valid = candidates.filter { candidate ->
            val tile = observation.tiles.firstOrNull { it.slot == candidate.tileSlot }
            tile != null && tile.present &&
                tile.center.isInsideUnitSquare() &&
                candidate.destination.isInsideUnitSquare() &&
                candidate.destinationIsValidCell &&
                candidate.confidence >= MIN_CANDIDATE_CONFIDENCE &&
                candidate.estimatedScoreGain != null
        }

        val best = valid.maxByOrNull { it.estimatedScoreGain ?: Int.MIN_VALUE }
            ?: return CryptoHexDecision(
                CryptoHexDecisionStatus.OBSERVE,
                "Tidak ada kandidat drag yang lolos validasi sumber, tujuan, dan keyakinan."
            )
        val source = observation.tiles.first { it.slot == best.tileSlot }.center

        return CryptoHexDecision(
            CryptoHexDecisionStatus.PROPOSAL_READY,
            "Simulasi menemukan kandidat; belum mengirim sentuhan ke perangkat.",
            best.tileSlot,
            source,
            best.destination,
            best.estimatedScoreGain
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
