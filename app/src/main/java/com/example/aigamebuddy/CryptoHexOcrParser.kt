package com.example.aigamebuddy

import java.util.Locale

data class CryptoHexOcrSnapshot(
    val text: String,
    val screenDetection: CryptoHexScreenDetection,
    val capturedAtMs: Long
)

/** Parses OCR output only; it does not infer board or tile geometry. */
object CryptoHexOcrParser {
    private val timerPattern = Regex("(?<!\\d)(\\d{1,2}):([0-5]\\d)(?!\\d)")
    private val scorePattern = Regex("(?:score|skor)\\s*[:#]?\\s*([0-9][0-9,]*)", RegexOption.IGNORE_CASE)

    fun parse(text: String, capturedAtMs: Long = System.currentTimeMillis()): CryptoHexOcrSnapshot {
        val timer = timerPattern.find(text)?.let {
            (it.groupValues[1].toIntOrNull() ?: 0) * 60 +
                (it.groupValues[2].toIntOrNull() ?: 0)
        }
        val score = scorePattern.find(text)?.groupValues?.get(1)
            ?.replace(",", "")
            ?.toIntOrNull()
        val detection = CryptoHexScreenDetector.detectScreen(
            ocrText = text.lowercase(Locale.ROOT),
            timerSeconds = timer,
            score = score
        )
        return CryptoHexOcrSnapshot(text.trim(), detection, capturedAtMs)
    }
}
