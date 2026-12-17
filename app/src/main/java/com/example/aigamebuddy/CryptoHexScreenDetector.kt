package com.example.aigamebuddy

import java.util.Locale

/**
 * Conservative adapter between OCR and the Crypto Hex analyzer.
 * Pixel/shape evidence is supplied by a separate vision provider; this class
 * never invents geometry and requires all gameplay evidence from one frame.
 */
data class PixelRect(
    val left: Int, val top: Int, val right: Int, val bottom: Int
) {
    fun isInside(width: Int, height: Int): Boolean =
        left >= 0 && top >= 0 && right <= width && bottom <= height &&
            left < right && top < bottom

    fun center(width: Int, height: Int): NormalizedPoint =
        NormalizedPoint(
            ((left + right) / 2f / width).coerceIn(0f, 1f),
            ((top + bottom) / 2f / height).coerceIn(0f, 1f)
        )

    fun normalized(width: Int, height: Int): NormalizedRect =
        NormalizedRect(
            left.toFloat() / width, top.toFloat() / height,
            right.toFloat() / width, bottom.toFloat() / height
        )

    fun overlaps(other: PixelRect): Boolean =
        left < other.right && right > other.left &&
            top < other.bottom && bottom > other.top
}

data class CryptoHexLayoutDetection(
    val frameWidth: Int,
    val frameHeight: Int,
    val boardBounds: PixelRect?,
    val boardConfidence: Float,
    /** Slot keys must be 0, 1 and 2, from left to right. Empty slots still have bounds. */
    val tileSlotBounds: Map<Int, PixelRect>,
    val forbiddenBounds: List<PixelRect>
)

data class CryptoHexScreenDetection(
    val screenType: CryptoHexScreenType,
    val timerSeconds: Int?,
    val score: Int?,
    val reason: String
)

data class CryptoHexCalibrationResult(val safeZones: CryptoHexSafeZones?, val reason: String)

object CryptoHexScreenDetector {
    private val cryptoHexMenuTokens = listOf("crypto hex")
    private val instructionTokens = listOf(
        "controls", "drag the hexagonal tiles", "drag the", "onto the field",
        "how to play", "instructions", "tap to collect"
    )
    private val resultTokens = listOf(
        "you win", "game over", "your score", "play again", "claim reward",
        "submitting", "result", "initializing", "power +", "go home", "choose game"
    )
    private val cooldownTokens = listOf("wait", "cooldown", "try again")
    private val otherGameTokens = listOf("coinclick", "coin click", "dr. hamster", "dr hamster")

    /**
     * hasValidHud, hasHexBoard, and hasExactlyThreeSlots are independent,
     * same-frame evidence flags. A HUD alone (including score + timer) never
     * identifies Crypto Hex. UI states and other games take precedence.
     */
    fun detectScreen(
        ocrText: String,
        timerSeconds: Int? = null,
        score: Int? = null,
        hasValidHud: Boolean = false,
        hasHexBoard: Boolean = false,
        hasExactlyThreeSlots: Boolean = false,
        cryptoHexIdentityConfirmed: Boolean = false,
        frameId: Long? = null,
        visualEvidenceFrameId: Long? = null
    ): CryptoHexScreenDetection {
        val text = ocrText.lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()

        fun hasAny(tokens: List<String>) = tokens.any(text::contains)

        if (hasAny(instructionTokens)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.INSTRUCTIONS, timerSeconds, score,
                "Layar instruksi/kontrol terdeteksi; gameplay tidak diaktifkan."
            )
        }
        if (hasAny(cooldownTokens)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.COOLDOWN, timerSeconds, score,
                "Status menunggu/cooldown terdeteksi."
            )
        }
        if (hasAny(resultTokens)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.RESULT, timerSeconds, score,
                "Layar hasil atau pengiriman hasil terdeteksi."
            )
        }
        if (hasAny(otherGameTokens)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.OTHER_GAME, timerSeconds, score,
                "Identitas permainan lain terdeteksi; Crypto Hex tidak diasumsikan."
            )
        }

        val sameFrameEvidence = frameId != null && visualEvidenceFrameId != null && frameId == visualEvidenceFrameId
        val validTimer = timerSeconds != null && timerSeconds in 1..90
        if (hasValidHud && validTimer && sameFrameEvidence && cryptoHexIdentityConfirmed &&
            hasHexBoard && hasExactlyThreeSlots
        ) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.GAMEPLAY, timerSeconds, score,
                "HUD, papan heksagonal, dan tepat tiga slot dikonfirmasi pada frame yang sama."
            )
        }

        // Explicit frame disagreement is a hard UNKNOWN, not a menu fallback:
        // never let evidence from separate frames influence one classification.
        if (frameId != null && visualEvidenceFrameId != null && frameId != visualEvidenceFrameId) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.UNKNOWN, timerSeconds, score,
                "Bukti OCR dan visual berasal dari frame berbeda; penggabungan ditolak."
            )
        }

        if (hasAny(cryptoHexMenuTokens)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.MENU, timerSeconds, score,
                "Layar Crypto Hex teridentifikasi, tetapi bukti gameplay belum lengkap."
            )
        }

        val missing = buildList {
            if (!hasValidHud || !validTimer) add("HUD valid")
            if (!cryptoHexIdentityConfirmed) add("identitas Crypto Hex")
            if (!hasHexBoard) add("papan heksagonal")
            if (!hasExactlyThreeSlots) add("tepat tiga slot")
            if (!sameFrameEvidence) add("identitas frame OCR/visual yang sama")
        }
        return CryptoHexScreenDetection(
            CryptoHexScreenType.UNKNOWN, timerSeconds, score,
            "Bukti satu-frame belum lengkap: ${missing.joinToString()}."
        )
    }

    /** Rebuild normalized safe zones from each current frame; never reuses old pixel coordinates. */
    fun calibrate(layout: CryptoHexLayoutDetection): CryptoHexCalibrationResult {
        val width = layout.frameWidth
        val height = layout.frameHeight
        if (width <= 0 || height <= 0) {
            return CryptoHexCalibrationResult(null, "Ukuran frame tidak valid.")
        }
        if (layout.boardConfidence < 0.90f) {
            return CryptoHexCalibrationResult(null, "Keyakinan deteksi papan di bawah 0.90.")
        }
        val board = layout.boardBounds
            ?: return CryptoHexCalibrationResult(null, "Batas papan belum terdeteksi.")
        if (!board.isInside(width, height)) {
            return CryptoHexCalibrationResult(null, "Batas papan berada di luar frame.")
        }
        if (layout.tileSlotBounds.keys != setOf(0, 1, 2)) {
            return CryptoHexCalibrationResult(null, "Harus terdeteksi tepat tiga slot tile.")
        }
        if (layout.tileSlotBounds.values.any { !it.isInside(width, height) }) {
            return CryptoHexCalibrationResult(null, "Salah satu slot tile berada di luar frame.")
        }
        if (layout.forbiddenBounds.any { !it.isInside(width, height) }) {
            return CryptoHexCalibrationResult(null, "Zona terlarang berada di luar frame.")
        }

        val orderedSlots = layout.tileSlotBounds.toSortedMap().values.toList()
        if (orderedSlots.zipWithNext().any { (leftSlot, rightSlot) ->
                leftSlot.center(width, height).x >= rightSlot.center(width, height).x
            }
        ) return CryptoHexCalibrationResult(null, "Urutan tiga slot tile tidak konsisten dari kiri ke kanan.")
        if (orderedSlots.any { it.overlaps(board) }) {
            return CryptoHexCalibrationResult(null, "Area slot tile bertumpang tindih dengan area papan.")
        }
        if (orderedSlots.indices.any { index ->
                orderedSlots.drop(index + 1).any { orderedSlots[index].overlaps(it) }
            }
        ) return CryptoHexCalibrationResult(null, "Area tiga slot tile saling bertumpang tindih.")

        val safeZones = CryptoHexSafeZones(
            boardZone = board.normalized(width, height),
            tileSlotZones = layout.tileSlotBounds.mapValues { (_, rect) -> rect.normalized(width, height) },
            forbiddenZones = layout.forbiddenBounds.map { it.normalized(width, height) },
            calibratedForFrameWidth = width,
            calibratedForFrameHeight = height
        )
        if (!safeZones.isValid()) return CryptoHexCalibrationResult(null, "Validasi zona aman gagal.")
        return CryptoHexCalibrationResult(
            safeZones,
            "Kalibrasi frame ini valid; zona terlarang diterapkan pada sumber dan tujuan drag."
        )
    }
}
