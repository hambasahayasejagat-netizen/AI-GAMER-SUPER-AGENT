package com.example.aigamebuddy

import kotlin.math.max
import kotlin.math.min

/**
 * Finds the large connected warm-brown surface used by the Crypto Hex board.
 *
 * This is deliberately independent of screen Y coordinates. The returned
 * rectangle is accepted only when the color component is large, broad, and
 * board-shaped relative to the captured frame. Small brown UI decorations do
 * not qualify.
 */
object CryptoHexBoardSurfaceDetector {
    private const val MIN_HUE_DEGREES = 8f
    private const val MAX_HUE_DEGREES = 30f
    private const val MIN_SATURATION_255 = 130
    private const val MIN_VALUE = 50
    private const val MAX_VALUE = 190

    fun detect(width: Int, height: Int, argb: IntArray): PixelRect? {
        if (width < 48 || height < 48 ||
            width.toLong() * height.toLong() != argb.size.toLong()
        ) return null

        val size = argb.size
        val mask = BooleanArray(size)
        for (index in 0 until size) {
            val color = argb[index]
            val red = (color shr 16) and 0xff
            val green = (color shr 8) and 0xff
            val blue = color and 0xff
            val high = max(red, max(green, blue))
            val low = min(red, min(green, blue))
            if (high !in MIN_VALUE..MAX_VALUE || high == 0) continue

            val delta = high - low
            if (delta * 255 / high < MIN_SATURATION_255) continue

            var hue = when {
                delta == 0 -> 0f
                high == red -> 60f * (((green - blue).toFloat() / delta) % 6f)
                high == green -> 60f * ((blue - red).toFloat() / delta + 2f)
                else -> 60f * ((red - green).toFloat() / delta + 4f)
            }
            if (hue < 0f) hue += 360f
            mask[index] = hue in MIN_HUE_DEGREES..MAX_HUE_DEGREES
        }

        val visited = BooleanArray(size)
        val queue = IntArray(size)
        var best: PixelRect? = null
        var bestArea = 0

        for (seed in 0 until size) {
            if (!mask[seed] || visited[seed]) continue
            var head = 0
            var tail = 0
            queue[tail++] = seed
            visited[seed] = true

            var area = 0
            var minX = width
            var minY = height
            var maxX = -1
            var maxY = -1

            while (head < tail) {
                val current = queue[head++]
                val x = current % width
                val y = current / width
                area++
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)

                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val next = ny * width + nx
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue[tail++] = next
                    }
                }
            }

            val boundsWidth = maxX - minX + 1
            val boundsHeight = maxY - minY + 1
            if (boundsWidth <= 0 || boundsHeight <= 0) continue
            val aspect = boundsWidth.toFloat() / boundsHeight.toFloat()
            val fill = area.toFloat() / (boundsWidth * boundsHeight).toFloat()
            val largeEnough = area >= size * 0.08f
            val boardSized = boundsWidth >= width * 0.55f && boundsHeight >= height * 0.25f
            val boardShaped = aspect in 0.80f..1.60f && fill >= 0.45f
            if (largeEnough && boardSized && boardShaped && area > bestArea) {
                bestArea = area
                best = PixelRect(minX, minY, maxX + 1, maxY + 1)
            }
        }
        return best
    }
}
