package com.example.aigamebuddy

/**
 * Contract and fail-closed acceptance gate for geometry extracted from one
 * MediaProjection frame. This class does not fabricate image evidence: a
 * pixel-vision extractor must supply every bound and confidence value.
 *
 * The actual pixel candidate extractor is a separate implementation stage.
 */
enum class CryptoHexGeometryStatus { VALID, UNKNOWN }

enum class CryptoHexGeometryFeature {
    VIEWPORT, SCORE_HUD, TIMER_HUD, BOARD, SLOT_0, SLOT_1, SLOT_2, EXCLUSION_SCAN
}

data class CryptoHexGeometryEvidence(
    val frameId: Long,
    val frameWidth: Int,
    val frameHeight: Int,
    val viewportBounds: PixelRect?,
    val scoreHudBounds: PixelRect?,
    val timerHudBounds: PixelRect?,
    val boardBounds: PixelRect?,
    /** Exactly three structural slot bounds, including an empty tile slot. */
    val tileSlotBounds: Map<Int, PixelRect>,
    /** Every positively identified exclusion area in this frame. */
    val forbiddenBounds: List<PixelRect>,
    /** True only when the exclusion-area scan completed; empty may mean none found. */
    val exclusionScanComplete: Boolean,
    val confidence: Map<CryptoHexGeometryFeature, Float>
)

data class CryptoHexGeometryResult(
    val status: CryptoHexGeometryStatus,
    val frameId: Long?,
    val frameWidth: Int?,
    val frameHeight: Int?,
    val layout: CryptoHexLayoutDetection? = null,
    val viewportBounds: PixelRect? = null,
    val scoreHudBounds: PixelRect? = null,
    val timerHudBounds: PixelRect? = null,
    val reason: String
) {
    val isValid: Boolean get() = status == CryptoHexGeometryStatus.VALID && layout != null
}

/**
 * Validates a geometry proposal against the actual frame. No coordinates are
 * guessed, scaled from another frame, or carried forward across frame IDs.
 */
object CryptoHexGeometryDetector {
    const val MIN_CONFIDENCE = 0.90f

    fun evaluate(
        evidence: CryptoHexGeometryEvidence?,
        actualFrameId: Long,
        actualFrameWidth: Int,
        actualFrameHeight: Int
    ): CryptoHexGeometryResult {
        fun unknown(reason: String) = CryptoHexGeometryResult(
            status = CryptoHexGeometryStatus.UNKNOWN,
            frameId = evidence?.frameId,
            frameWidth = evidence?.frameWidth,
            frameHeight = evidence?.frameHeight,
            reason = reason
        )

        if (evidence == null) return unknown("Bukti geometri visual belum tersedia.")
        if (actualFrameId <= 0L || evidence.frameId <= 0L || evidence.frameId != actualFrameId) {
            return unknown("ID bukti geometri tidak cocok dengan frame MediaProjection aktif.")
        }
        if (actualFrameWidth <= 0 || actualFrameHeight <= 0 ||
            evidence.frameWidth != actualFrameWidth || evidence.frameHeight != actualFrameHeight
        ) return unknown("Dimensi bukti geometri tidak cocok dengan ukuran frame aktual.")
        if (!evidence.exclusionScanComplete) {
            return unknown("Pemindaian zona terlarang belum selesai.")
        }

        val required = CryptoHexGeometryFeature.values().toSet()
        if (evidence.confidence.keys != required ||
            evidence.confidence.values.any { !it.isFinite() || it < MIN_CONFIDENCE || it > 1f }
        ) return unknown("Confidence fitur tidak lengkap, tidak finite, atau di bawah 0.90.")

        val viewport = evidence.viewportBounds ?: return unknown("Viewport permainan belum terdeteksi.")
        val score = evidence.scoreHudBounds ?: return unknown("Area skor belum terdeteksi.")
        val timer = evidence.timerHudBounds ?: return unknown("Area timer belum terdeteksi.")
        val board = evidence.boardBounds ?: return unknown("Papan Crypto Hex belum terdeteksi.")
        if (!viewport.isInside(actualFrameWidth, actualFrameHeight) ||
            !score.isInside(actualFrameWidth, actualFrameHeight) ||
            !timer.isInside(actualFrameWidth, actualFrameHeight) ||
            !board.isInside(actualFrameWidth, actualFrameHeight)
        ) return unknown("Salah satu batas viewport, HUD, atau papan berada di luar frame.")

        if (evidence.tileSlotBounds.keys != setOf(0, 1, 2)) {
            return unknown("Struktur slot harus tepat berindeks 0, 1, dan 2.")
        }
        val slots = (0..2).map { evidence.tileSlotBounds.getValue(it) }
        if (slots.any { !it.isInside(actualFrameWidth, actualFrameHeight) }) {
            return unknown("Salah satu slot berada di luar frame.")
        }
        if (evidence.forbiddenBounds.any { !it.isInside(actualFrameWidth, actualFrameHeight) }) {
            return unknown("Salah satu zona terlarang berada di luar frame.")
        }

        fun contains(outer: PixelRect, inner: PixelRect) =
            inner.left >= outer.left && inner.top >= outer.top &&
                inner.right <= outer.right && inner.bottom <= outer.bottom

        if (listOf(score, timer, board).any { !contains(viewport, it) } ||
            slots.any { !contains(viewport, it) }
        ) return unknown("Region operasional berada di luar viewport permainan.")
        if (slots.zipWithNext().any { (left, right) ->
                left.right > right.left || left.center(actualFrameWidth, actualFrameHeight).x >=
                    right.center(actualFrameWidth, actualFrameHeight).x
            }
        ) return unknown("Tiga slot tidak terpisah atau tidak berurutan dari kiri ke kanan.")
        if (slots.any { it.top < board.bottom || it.overlaps(board) }) {
            return unknown("Slot harus berada di bawah papan dan tidak boleh memotongnya.")
        }

        val operational = listOf(viewport, score, timer, board) + slots
        if (operational.any { region ->
                evidence.forbiddenBounds.any { forbidden -> region.overlaps(forbidden) }
            }
        ) return unknown("Region operasional beririsan dengan zona terlarang.")

        val layout = CryptoHexLayoutDetection(
            frameWidth = actualFrameWidth,
            frameHeight = actualFrameHeight,
            boardBounds = board,
            boardConfidence = evidence.confidence.getValue(CryptoHexGeometryFeature.BOARD),
            tileSlotBounds = evidence.tileSlotBounds.toMap(),
            forbiddenBounds = evidence.forbiddenBounds.toList()
        )
        val calibrated = CryptoHexScreenDetector.calibrate(layout)
        if (calibrated.safeZones == null) return unknown(calibrated.reason)

        return CryptoHexGeometryResult(
            status = CryptoHexGeometryStatus.VALID,
            frameId = actualFrameId,
            frameWidth = actualFrameWidth,
            frameHeight = actualFrameHeight,
            layout = layout,
            viewportBounds = viewport,
            scoreHudBounds = score,
            timerHudBounds = timer,
            reason = "Geometri lengkap lolos validasi pada frame aktual yang sama."
        )
    }
}
