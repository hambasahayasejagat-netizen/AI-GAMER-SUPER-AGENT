package com.example.aigamebuddy

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

enum class CryptoHexPixelColor { GREEN, BLUE, PINK_MAROON, OTHER, EMPTY }

data class CryptoHexColorSample(
    val color: CryptoHexPixelColor,
    val confidence: Float,
    val averageSaturation: Float,
    val averageValue: Float,
    val sampledPixels: Int
)

/**
 * Small-patch HSV sampler for a point already supplied by a geometry detector.
 * It does not discover hex cells or slot coordinates by itself.
 */
object CryptoHexPixelSampler {
    fun sample(
        bitmap: Bitmap,
        center: NormalizedPoint,
        radiusPx: Int = 4,
        emptyValueThreshold: Float = 0.16f
    ): CryptoHexColorSample {
        if (!center.isInsideUnitSquare() || radiusPx < 1 ||
            bitmap.width < 3 || bitmap.height < 3
        ) return unknown()

        val cx = (center.x * (bitmap.width - 1)).toInt()
        val cy = (center.y * (bitmap.height - 1)).toInt()
        val left = max(0, cx - radiusPx)
        val top = max(0, cy - radiusPx)
        val right = min(bitmap.width - 1, cx + radiusPx)
        val bottom = min(bitmap.height - 1, cy + radiusPx)
        var hueX = 0.0
        var hueY = 0.0
        var saturation = 0.0
        var value = 0.0
        var count = 0

        for (y in top..bottom) {
            for (x in left..right) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) < 200) continue
                val hsv = FloatArray(3)
                Color.colorToHSV(pixel, hsv)
                hueX += kotlin.math.cos(Math.toRadians(hsv[0].toDouble()))
                hueY += kotlin.math.sin(Math.toRadians(hsv[0].toDouble()))
                saturation += hsv[1]
                value += hsv[2]
                count++
            }
        }
        if (count == 0) return unknown()
        val avgS = (saturation / count).toFloat()
        val avgV = (value / count).toFloat()
        if (avgV <= emptyValueThreshold || avgS < 0.12f) {
            return CryptoHexColorSample(CryptoHexPixelColor.EMPTY, 0.75f, avgS, avgV, count)
        }

        val hue = ((Math.toDegrees(kotlin.math.atan2(hueY, hueX)) + 360.0) % 360.0).toFloat()
        val classified = when {
            hue in 75f..165f && avgS >= 0.28f -> CryptoHexPixelColor.GREEN
            hue in 185f..265f && avgS >= 0.28f -> CryptoHexPixelColor.BLUE
            (hue >= 285f || hue <= 18f) && avgS >= 0.22f -> CryptoHexPixelColor.PINK_MAROON
            else -> CryptoHexPixelColor.OTHER
        }
        val confidence = when (classified) {
            CryptoHexPixelColor.OTHER -> 0.35f
            else -> (0.55f + avgS * 0.35f).coerceIn(0f, 0.90f)
        }
        return CryptoHexColorSample(classified, confidence, avgS, avgV, count)
    }

    private fun unknown() = CryptoHexColorSample(
        CryptoHexPixelColor.OTHER, 0f, 0f, 0f, 0
    )
}
