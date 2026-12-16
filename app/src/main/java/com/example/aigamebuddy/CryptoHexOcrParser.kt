package com.example.aigamebuddy

data class CryptoHexOcrSnapshot(
    val text: String,
    val screenDetection: CryptoHexScreenDetection,
    val capturedAtMs: Long
)

/**
 * HUD parser. OCR score/timer are exposed only after the caller validates the
 * HUD crop. Vision evidence remains separate and must describe the same frame.
 */
object CryptoHexOcrParser {
    private const val MAX_ROUND_SECONDS = 90
    private val timerPattern = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)")
    private val scorePattern = Regex("(?:score|skor)\\s*[:#]?\\s*([0-9][0-9,]*)", RegexOption.IGNORE_CASE)

    fun parse(
        text: String,
        capturedAtMs: Long = System.currentTimeMillis(),
        gameHudValidated: Boolean = false,
        cryptoHexIdentityConfirmed: Boolean = false,
        boardStructureConfirmed: Boolean = false,
        threeTileSlotsConfirmed: Boolean = false
    ): CryptoHexOcrSnapshot {
        val timer = if (gameHudValidated) {
            timerPattern.find(text)?.let { match ->
                val minutes = match.groupValues[1].toIntOrNull()
                val seconds = match.groupValues[2].toIntOrNull()
                if (minutes != null && seconds != null && seconds in 0..59) {
                    (minutes * 60 + seconds).takeIf { it in 1..MAX_ROUND_SECONDS }
                } else null
            }
        } else null
        val score = if (gameHudValidated) {
            scorePattern.find(text)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
        } else null
        val hasValidHud = gameHudValidated && timer != null && score != null
        val detection = CryptoHexScreenDetector.detectScreen(
            ocrText = text,
            timerSeconds = timer,
            score = score,
            hasValidHud = hasValidHud,
            hasHexBoard = boardStructureConfirmed,
            hasExactlyThreeSlots = threeTileSlotsConfirmed,
            cryptoHexIdentityConfirmed = cryptoHexIdentityConfirmed
        )
        return CryptoHexOcrSnapshot(text.trim(), detection, capturedAtMs)
    }
}
