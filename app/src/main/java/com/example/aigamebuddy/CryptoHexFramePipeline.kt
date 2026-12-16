package com.example.aigamebuddy

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * Explicit per-device frame calibration. Values are normalized against the
 * captured MediaProjection frame; no reference-screenshot coordinates are
 * silently reused as device calibration.
 */
data class CryptoHexFrameRegions(
    val gameViewport: NormalizedRect,
    val scoreHud: NormalizedRect,
    val timerHud: NormalizedRect,
    val boardSearch: NormalizedRect,
    val bottomSlotsSearch: NormalizedRect,
    val forbiddenZones: List<NormalizedRect>,
    val calibrationId: String,
    val calibratedFrameWidth: Int,
    val calibratedFrameHeight: Int
) {
    fun isValidFor(width: Int, height: Int): Boolean {
        if (calibrationId.isBlank() || width != calibratedFrameWidth ||
            height != calibratedFrameHeight || width <= 0 || height <= 0
        ) return false
        val regions = listOf(gameViewport, scoreHud, timerHud, boardSearch, bottomSlotsSearch)
        if (regions.any { !it.isValid() } || forbiddenZones.any { !it.isValid() }) return false
        if (!contains(gameViewport, scoreHud) || !contains(gameViewport, timerHud) ||
            !contains(gameViewport, boardSearch) || !contains(gameViewport, bottomSlotsSearch)
        ) return false
        return forbiddenZones.none { intersects(gameViewport, it) &&
            (intersects(scoreHud, it) || intersects(timerHud, it) ||
                intersects(boardSearch, it) || intersects(bottomSlotsSearch, it)) }
    }

    fun crop(bitmap: Bitmap, region: NormalizedRect): Bitmap? {
        if (!isValidFor(bitmap.width, bitmap.height) || !region.isValid()) return null
        val left = (region.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (region.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (region.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (region.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    fun scoreCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, scoreHud)
    fun timerCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, timerHud)
    fun boardCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, boardSearch)
    fun slotsCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, bottomSlotsSearch)

    private fun contains(outer: NormalizedRect, inner: NormalizedRect): Boolean =
        inner.left >= outer.left && inner.top >= outer.top &&
            inner.right <= outer.right && inner.bottom <= outer.bottom

    private fun intersects(a: NormalizedRect, b: NormalizedRect): Boolean =
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
}

/** A fail-closed gate separating app/browser chrome from actual game analysis. */
object CryptoHexFrameGate {
    fun classify(
        appForegroundIsAiGamer: Boolean,
        regions: CryptoHexFrameRegions?,
        frameWidth: Int,
        frameHeight: Int,
        boardDetected: Boolean,
        exactlyThreeSlotsDetected: Boolean,
        scoreHudDetected: Boolean,
        timerHudDetected: Boolean
    ): CryptoHexScreenLabel {
        if (appForegroundIsAiGamer) return CryptoHexScreenLabel.UNKNOWN
        if (regions == null || !regions.isValidFor(frameWidth, frameHeight)) {
            return CryptoHexScreenLabel.UNKNOWN
        }
        if (!boardDetected || !exactlyThreeSlotsDetected ||
            !scoreHudDetected || !timerHudDetected
        ) return CryptoHexScreenLabel.UNKNOWN
        return CryptoHexScreenLabel.GAMEPLAY_CRYPTO_HEX
    }
}
