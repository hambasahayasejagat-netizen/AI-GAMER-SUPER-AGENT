package com.example.aigamebuddy

/**
 * Auditable per-session state for Crypto Hex calibration and supervised dry-runs.
 *
 * This is data/validation only: it does not perform OCR, detect geometry from pixels,
 * or dispatch Accessibility gestures.
 */
enum class CryptoHexScreenLabel {
    GAME_MENU,
    PRE_GAME,
    GAMEPLAY_CRYPTO_HEX,
    OTHER_GAME,
    COOLDOWN,
    RESULT,
    UNKNOWN
}

enum class CryptoHexForbiddenZoneType {
    ANDROID_FLOATING_CONTROL,
    AD_BANNER,
    SYSTEM_NAVIGATION,
    BROWSER_ADDRESS_BAR,
    OTHER
}

data class CryptoHexForbiddenZone(
    val type: CryptoHexForbiddenZoneType,
    val pixelBounds: PixelRect,
    val normalizedBounds: NormalizedRect
)

data class CryptoHexCalibrationSession(
    val sessionId: String,
    val calibratedAtMs: Long,
    val frameWidthPx: Int,
    val frameHeightPx: Int,
    val boardPixelBounds: PixelRect,
    val boardNormalizedBounds: NormalizedRect,
    /** Keys are fixed to 0, 1 and 2 (left to right). */
    val tileSlotPixelBounds: Map<Int, PixelRect>,
    val tileSlotNormalizedBounds: Map<Int, NormalizedRect>,
    val forbiddenZones: List<CryptoHexForbiddenZone>,
    val safeZones: CryptoHexSafeZones
) {
    fun matchesFrame(width: Int, height: Int): Boolean =
        width == frameWidthPx && height == frameHeightPx &&
            safeZones.calibratedForFrameWidth == width &&
            safeZones.calibratedForFrameHeight == height

    companion object {
        fun create(
            sessionId: String,
            layout: CryptoHexLayoutDetection,
            forbiddenTypes: Map<Int, CryptoHexForbiddenZoneType> = emptyMap(),
            calibratedAtMs: Long = System.currentTimeMillis()
        ): Pair<CryptoHexCalibrationSession?, String> {
            if (sessionId.isBlank()) return null to "ID sesi kalibrasi kosong."

            val result = CryptoHexScreenDetector.calibrate(layout)
            val safeZones = result.safeZones ?: return null to result.reason
            val board = layout.boardBounds ?: return null to "Batas papan belum tersedia."

            val forbidden = layout.forbiddenBounds.mapIndexed { index, rect ->
                CryptoHexForbiddenZone(
                    type = forbiddenTypes[index] ?: CryptoHexForbiddenZoneType.OTHER,
                    pixelBounds = rect,
                    normalizedBounds = rect.normalized(layout.frameWidth, layout.frameHeight)
                )
            }

            return CryptoHexCalibrationSession(
                sessionId = sessionId,
                calibratedAtMs = calibratedAtMs,
                frameWidthPx = layout.frameWidth,
                frameHeightPx = layout.frameHeight,
                boardPixelBounds = board,
                boardNormalizedBounds = board.normalized(layout.frameWidth, layout.frameHeight),
                tileSlotPixelBounds = layout.tileSlotBounds.toMap(),
                tileSlotNormalizedBounds = layout.tileSlotBounds.mapValues { (_, rect) ->
                    rect.normalized(layout.frameWidth, layout.frameHeight)
                },
                forbiddenZones = forbidden,
                safeZones = safeZones
            ) to "Kalibrasi sesi tersimpan dalam koordinat piksel dan ternormalisasi."
        }
    }
}

data class CryptoHexDryRunReport(
    val sessionId: String,
    val screenLabel: CryptoHexScreenLabel,
    val decision: CryptoHexDecision,
    val sourceChecksPassed: Boolean,
    val destinationChecksPassed: Boolean,
    val frameMatchesCalibration: Boolean,
    val executed: Boolean = false
) {
    val mayRequestSupervisedReview: Boolean
        get() = frameMatchesCalibration &&
            sourceChecksPassed &&
            destinationChecksPassed &&
            decision.status == CryptoHexDecisionStatus.PROPOSAL_READY &&
            decision.proposal != null &&
            !executed
}

object CryptoHexDryRun {
    /**
     * Evaluates one frame against the current session calibration.
     * A report can be reviewed by a person; it is never an execution command.
     */
    fun evaluate(
        session: CryptoHexCalibrationSession?,
        frameWidth: Int,
        frameHeight: Int,
        screenLabel: CryptoHexScreenLabel,
        observation: CryptoHexObservation,
        candidates: List<CryptoHexPlacementCandidate>
    ): CryptoHexDryRunReport {
        val frameMatches = session?.matchesFrame(frameWidth, frameHeight) == true
        if (!frameMatches || session == null) {
            return CryptoHexDryRunReport(
                sessionId = session?.sessionId.orEmpty(),
                screenLabel = screenLabel,
                decision = CryptoHexDecision(
                    CryptoHexDecisionStatus.OBSERVE,
                    "Frame berubah atau kalibrasi sesi tidak tersedia; kandidat dibatalkan."
                ),
                sourceChecksPassed = false,
                destinationChecksPassed = false,
                frameMatchesCalibration = false
            )
        }

        val decision = CryptoHexAnalyzer.decide(observation, session.safeZones, candidates)
        val proposal = decision.proposal
        val sourcePassed = proposal?.let {
            session.safeZones.isSafeSource(it.tileSlot, NormalizedPoint(it.startX, it.startY))
        } ?: false
        val destinationPassed = proposal?.let {
            session.safeZones.isSafeDestination(NormalizedPoint(it.endX, it.endY))
        } ?: false

        return CryptoHexDryRunReport(
            sessionId = session.sessionId,
            screenLabel = screenLabel,
            decision = decision,
            sourceChecksPassed = sourcePassed,
            destinationChecksPassed = destinationPassed,
            frameMatchesCalibration = true
        )
    }
}
