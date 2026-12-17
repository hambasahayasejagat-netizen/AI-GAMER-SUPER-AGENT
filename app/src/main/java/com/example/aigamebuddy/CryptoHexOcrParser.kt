package com.example.aigamebuddy

import android.os.SystemClock

data class CryptoHexOcrSnapshot(
    val text: String,
    val screenDetection: CryptoHexScreenDetection,
    val updatedAtElapsedRealtimeMs: Long,
    val frameId: Long = 0L,
    val requestId: Long? = null,
    val status: CryptoHexOcrStatus = if (text.isBlank()) CryptoHexOcrStatus.EMPTY else CryptoHexOcrStatus.SUCCESS,
    val errorMessage: String? = null
)

/**
 * HUD parser. OCR score/timer are exposed only after the caller validates the
 * HUD crop. Visual evidence is accepted only when its frame identity matches.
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
        threeTileSlotsConfirmed: Boolean = false,
        frameId: Long = 0L,
        requestId: Long? = null,
        visualEvidenceFrameId: Long? = null,
        status: CryptoHexOcrStatus = if (text.isBlank()) CryptoHexOcrStatus.EMPTY else CryptoHexOcrStatus.SUCCESS,
        errorMessage: String? = null
    ): CryptoHexOcrSnapshot {
        val sameFrameEvidence = visualEvidenceFrameId != null && visualEvidenceFrameId == frameId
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
            hasHexBoard = sameFrameEvidence && boardStructureConfirmed,
            hasExactlyThreeSlots = sameFrameEvidence && threeTileSlotsConfirmed,
            cryptoHexIdentityConfirmed = sameFrameEvidence && cryptoHexIdentityConfirmed,
            frameId = frameId,
            visualEvidenceFrameId = visualEvidenceFrameId
        )
        return CryptoHexOcrSnapshot(
            text = text.trim(),
            screenDetection = detection,
            updatedAtElapsedRealtimeMs = capturedAtMs,
            frameId = frameId,
            requestId = requestId,
            status = status,
            errorMessage = errorMessage
        )
    }

    fun waitingForCalibration(frameId: Long, capturedAtMs: Long = System.currentTimeMillis()) =
        parse("", capturedAtMs, frameId = frameId, status = CryptoHexOcrStatus.WAITING_FOR_CALIBRATION)

    fun processing(frameId: Long, requestId: Long, capturedAtMs: Long = System.currentTimeMillis()) =
        parse("", capturedAtMs, frameId = frameId, requestId = requestId, status = CryptoHexOcrStatus.PROCESSING)

    fun failed(frameId: Long, requestId: Long?, capturedAtMs: Long, error: Throwable) =
        parse("", capturedAtMs, frameId = frameId, requestId = requestId,
            status = CryptoHexOcrStatus.ERROR, errorMessage = error.javaClass.simpleName)
}
