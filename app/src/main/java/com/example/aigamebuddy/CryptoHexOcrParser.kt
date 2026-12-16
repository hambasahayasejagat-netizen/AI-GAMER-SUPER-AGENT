package com.example.aigamebuddy

import java.util.Locale

data class CryptoHexOcrSnapshot(
    val text: String,
    val screenDetection: CryptoHexScreenDetection,
    val capturedAtMs: Long
)

/**
 * Conservative HUD parser. A generic full-screen OCR string is never enough
 * to establish gameplay; callers must first crop/validate the game HUD and
 * confirm board geometry through the separate vision pipeline.
 */
object CryptoHexOcrParser {
    private const val MAX_ROUND_SECONDS = 90
    private val timerPattern = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)")
    private val scorePattern = Regex("(?:score|skor)\\s*[:#]?\\s*([0-9][0-9,]*)", RegexOption.IGNORE_CASE)

    fun parse(
        text: String,
        capturedAtMs: Long = System.currentTimeMillis(),
        gameHudValidated: Boolean = false,
        boardStructureConfirmed: Boolean = false
    ): CryptoHexOcrSnapshot {
        val timer = if (gameHudValidated) {
            timerPattern.find(text)?.let { match ->
                val minutes = match.groupValues[1].toIntOrNull()
                val seconds = match.groupValues[2].toIntOrNull()
                if (minutes != null && seconds != null && seconds in 0..59) {
                    (minutes * 60 + seconds).takeIf { it in 0..MAX_ROUND_SECONDS }
                } else null
            }
        } else null
        val score = if (gameHudValidated) {
            scorePattern.find(text)?.groupValues?.get(1)
                ?.replace(",", "")?.toIntOrNull()
        } else null
        val detection = CryptoHexScreenDetector.detectScreen(
            ocrText = text.lowercase(Locale.ROOT),
            timerSeconds = timer,
            score = score,
            gameplayStructureConfirmed = gameHudValidated && boardStructureConfirmed
        )
        return CryptoHexOcrSnapshot(text.trim(), detection, capturedAtMs)
    }
}
