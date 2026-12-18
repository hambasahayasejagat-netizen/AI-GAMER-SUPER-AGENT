package com.example.aigamebuddy

import android.graphics.Bitmap

/**
 * Owner-approved, fixed pixel ROIs for passive Score/Timer OCR.
 *
 * These bounds are valid only for the exact 352x800 reference-frame size.
 * No normalization, scaling, calibration, or coordinate persistence is allowed.
 */
object CryptoHexApprovedHudRoi {
    const val FRAME_WIDTH = 352
    const val FRAME_HEIGHT = 800

    data class PixelBounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        fun isInside(width: Int, height: Int): Boolean =
            left >= 0 && top >= 0 && right <= width && bottom <= height &&
                left < right && top < bottom
    }

    val SCORE = PixelBounds(14, 164, 84, 187)
    val TIMER = PixelBounds(268, 164, 339, 187)

    fun isValidFor(width: Int, height: Int): Boolean =
        width == FRAME_WIDTH && height == FRAME_HEIGHT &&
            SCORE.isInside(width, height) && TIMER.isInside(width, height)

    fun scoreCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, SCORE)

    fun timerCrop(bitmap: Bitmap): Bitmap? = crop(bitmap, TIMER)

    private fun crop(bitmap: Bitmap, bounds: PixelBounds): Bitmap? {
        if (bitmap.isRecycled || !isValidFor(bitmap.width, bitmap.height) ||
            !bounds.isInside(bitmap.width, bitmap.height)
        ) return null
        return Bitmap.createBitmap(
            bitmap,
            bounds.left,
            bounds.top,
            bounds.right - bounds.left,
            bounds.bottom - bounds.top
        )
    }
}
