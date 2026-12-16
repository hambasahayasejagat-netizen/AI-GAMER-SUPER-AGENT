package com.example.aigamebuddy

import java.util.Locale

/**
 * Conservative adapter between a future OCR/vision engine and CryptoHexAnalyzer.
 *
 * This class does not inspect pixels itself. A vision engine must supply OCR text,
 * pixel bounds and confidence values. Missing or uncertain detections fail closed.
 */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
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
            left.toFloat() / width,
            top.toFloat() / height,
            right.toFloat() / width,
            bottom.toFloat() / height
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
    /** Slot keys must be 0, 1 and 2, from left to right. */
    val tileSlotBounds: Map<Int, PixelRect>,
    val forbiddenBounds: List<PixelRect>
)

data class CryptoHexScreenDetection(
    val screenType: CryptoHexScreenType,
    val timerSeconds: Int?,
    val score: Int?,
    val reason: String
)

data class CryptoHexCalibrationResult(
    val safeZones: CryptoHexSafeZones?,
    val reason: String
)

object CryptoHexScreenDetector {
    private val menuTokens = listOf("crypto hex", "coinclick", "dr. hamster", "start")
    private val instructionTokens = listOf("drag the", "onto the field", "how to play", "instructions")
    private val resultTokens = listOf("game over", "your score", "play again", "result")
    private val cooldownTokens = listOf("wait", "cooldown", "try again")
    private val gameplayTokens = emptyList<String>()

    /**
     * Classifies from OCR text supplied by a separate OCR engine.
     * Conflicting/weak text is UNKNOWN rather than guessed as gameplay.
     */
    fun detectScreen(ocrText: String, timerSeconds: Int? = null, score: Int? = null, gameplayStructureConfirmed: Boolean = false): CryptoHexScreenDetection {
        val text = ocrText.lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()

        fun matches(tokens: List<String>) = tokens.count(text::contains)
        val instructionHits = matches(instructionTokens)
        val resultHits = matches(resultTokens)
        val cooldownHits = matches(cooldownTokens)
        val menuHits = matches(menuTokens)
        val gameplayHits = matches(gameplayTokens)

        val ranked = listOf(
            CryptoHexScreenType.INSTRUCTIONS to instructionHits,
            CryptoHexScreenType.RESULT to resultHits,
            CryptoHexScreenType.COOLDOWN to cooldownHits,
            CryptoHexScreenType.MENU to menuHits,
            CryptoHexScreenType.GAMEPLAY to gameplayHits
        ).filter { it.second > 0 }.sortedByDescending { it.second }

        if (gameplayStructureConfirmed && timerSeconds != null && timerSeconds in 1..90) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.GAMEPLAY, timerSeconds, score,
                "HUD tervalidasi dan struktur papan dikonfirmasi oleh visi."
            )
        }

        val winner = ranked.firstOrNull()
        if (winner == null || (ranked.size > 1 && ranked[0].second == ranked[1].second)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.UNKNOWN, timerSeconds, score,
                "Teks layar belum cukup jelas atau saling bertentangan."
            )
        }

        if (winner.first == CryptoHexScreenType.GAMEPLAY && (timerSeconds == null || timerSeconds <= 0)) {
            return CryptoHexScreenDetection(
                CryptoHexScreenType.UNKNOWN, timerSeconds, score,
                "Teks mirip gameplay ditemukan, tetapi timer aktif belum terverifikasi."
            )
        }

        return CryptoHexScreenDetection(
            winner.first, timerSeconds, score,
            "Tipe layar dipilih dari kecocokan OCR; perlu konfirmasi visual untuk keputusan drag."
        )
    }

    /**
     * Rebuilds normalized safe zones from each current frame. Never reuses old
     * pixel coordinates after resolution or layout changes.
     */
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

        val slots = layout.tileSlotBounds.toSortedMap()
        val orderedSlots = slots.values.toList()
        if (orderedSlots.zipWithNext().any { (leftSlot, rightSlot) ->
                leftSlot.center(width, height).x >= rightSlot.center(width, height).x
            }
        ) {
            return CryptoHexCalibrationResult(null, "Urutan tiga slot tile tidak konsisten dari kiri ke kanan.")
        }
        if (orderedSlots.any { it.overlaps(board) }) {
            return CryptoHexCalibrationResult(null, "Area slot tile bertumpang tindih dengan area papan.")
        }
        if (orderedSlots.indices.any { index ->
                orderedSlots.drop(index + 1).any { orderedSlots[index].overlaps(it) }
            }
        ) {
            return CryptoHexCalibrationResult(null, "Area tiga slot tile saling bertumpang tindih.")
        }

        val safeZones = CryptoHexSafeZones(
            boardZone = board.normalized(width, height),
            tileSlotZones = layout.tileSlotBounds.mapValues { (_, rect) -> rect.normalized(width, height) },
            forbiddenZones = layout.forbiddenBounds.map { it.normalized(width, height) },
            calibratedForFrameWidth = width,
            calibratedForFrameHeight = height
        )
        if (!safeZones.isValid()) {
            return CryptoHexCalibrationResult(null, "Validasi zona aman gagal.")
        }
        return CryptoHexCalibrationResult(
            safeZones,
            "Kalibrasi frame ini valid; zona terlarang diterapkan pada sumber dan tujuan drag."
        )
    }
}
