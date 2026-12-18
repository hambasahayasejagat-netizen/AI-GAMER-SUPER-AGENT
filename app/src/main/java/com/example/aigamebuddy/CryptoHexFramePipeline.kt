package com.example.aigamebuddy

import android.graphics.Bitmap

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
    /** Aggregate bounds retained for preview/layout reference only. */
    val bottomSlotsSearch: NormalizedRect,
    /** Individually calibrated slot bounds, ordered left to right. */
    val leftTileSlot: NormalizedRect,
    val middleTileSlot: NormalizedRect,
    val rightTileSlot: NormalizedRect,
    val forbiddenZones: List<NormalizedRect>,
    val calibrationId: String,
    val calibratedFrameWidth: Int,
    val calibratedFrameHeight: Int
) {
    fun isValidFor(width: Int, height: Int): Boolean {
        if (calibrationId.isBlank() || width != calibratedFrameWidth ||
            height != calibratedFrameHeight || width <= 0 || height <= 0
        ) return false
        val slots = listOf(leftTileSlot, middleTileSlot, rightTileSlot)
        val regions = listOf(gameViewport, scoreHud, timerHud, boardSearch, bottomSlotsSearch) + slots
        if (regions.any { !it.isValid() } || forbiddenZones.any { !it.isValid() }) return false
        if (!contains(gameViewport, scoreHud) || !contains(gameViewport, timerHud) ||
            !contains(gameViewport, boardSearch) || !contains(gameViewport, bottomSlotsSearch) ||
            slots.any { !contains(gameViewport, it) || !contains(bottomSlotsSearch, it) }
        ) return false
        // The aggregate tray and all three individual slots must be below the board.
        // Normalized Y increases downward; touching edges are allowed, overlap is not.
        if (bottomSlotsSearch.top < boardSearch.bottom ||
            slots.any { it.top < boardSearch.bottom }
        ) return false
        // Slots must be strictly ordered left-to-right and must not overlap.
        if (!(leftTileSlot.right <= middleTileSlot.left &&
              middleTileSlot.right <= rightTileSlot.left)) return false
        // Every operational crop/region must remain clear of every forbidden area.
        return regions.none { region ->
            forbiddenZones.any { forbidden -> intersects(region, forbidden) }
        }
    }

    fun crop(bitmap: Bitmap, region: NormalizedRect): Bitmap? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0 ||
            !isValidFor(bitmap.width, bitmap.height) || !region.isValid()
        ) return null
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
    fun leftSlotCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, leftTileSlot)
    fun middleSlotCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, middleTileSlot)
    fun rightSlotCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, rightTileSlot)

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


/**
 * Owns five independent crop bitmaps created from one immutable frame snapshot.
 * Call recycle() when replaced or when the UI leaves the preview lifecycle.
 */
data class CryptoHexCropPreviews(
    val score: Bitmap,
    val timer: Bitmap,
    val slots: List<Bitmap>
) {
    fun recycle() {
        listOf(score, timer) .plus(slots).forEach { if (!it.isRecycled) it.recycle() }
    }
}

object CryptoHexCropPreviewFactory {
    /** All five previews are produced atomically from the same compatible frame. */
    fun create(frameSnapshot: Bitmap?, regions: CryptoHexFrameRegions?): CryptoHexCropPreviews? {
        if (frameSnapshot == null || frameSnapshot.isRecycled ||
            frameSnapshot.width <= 0 || frameSnapshot.height <= 0 ||
            regions == null || !regions.isValidFor(frameSnapshot.width, frameSnapshot.height)
        ) return null

        val score = regions.scoreCrop(frameSnapshot) ?: return null
        val timer = regions.timerCrop(frameSnapshot)
        if (timer == null) {
            score.recycle()
            return null
        }
        val left = regions.leftSlotCrop(frameSnapshot)
        val middle = regions.middleSlotCrop(frameSnapshot)
        val right = regions.rightSlotCrop(frameSnapshot)
        if (left == null || middle == null || right == null) {
            listOfNotNull(left, middle, right).forEach { if (!it.isRecycled) it.recycle() }
            score.recycle()
            timer.recycle()
            return null
        }
        return CryptoHexCropPreviews(score, timer, listOf(left, middle, right))
    }
}
