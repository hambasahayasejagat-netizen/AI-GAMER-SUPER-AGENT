package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CryptoHexHexEdgeCandidateExtractorTest {
    private fun drawLine(
        pixels: IntArray, width: Int, x0: Int, y0: Int, x1: Int, y1: Int
    ) {
        var x = x0
        var y = y0
        val dx = abs(x1 - x0)
        val sx = if (x0 < x1) 1 else -1
        val dy = -abs(y1 - y0)
        val sy = if (y0 < y1) 1 else -1
        var error = dx + dy
        while (true) {
            if (x in 0 until width && y in 0 until width) {
                pixels[y * width + x] = 0xffffffff.toInt()
            }
            if (x == x1 && y == y1) break
            val twice = 2 * error
            if (twice >= dy) { error += dy; x += sx }
            if (twice <= dx) { error += dx; y += sy }
        }
    }

    private fun outlinedHexagon(width: Int, cx: Int, cy: Int, rx: Int, ry: Int): IntArray {
        val pixels = IntArray(width * width) { 0xff101010.toInt() }
        val points = arrayOf(
            intArrayOf(cx - rx, cy),
            intArrayOf(cx - rx / 2, cy - ry),
            intArrayOf(cx + rx / 2, cy - ry),
            intArrayOf(cx + rx, cy),
            intArrayOf(cx + rx / 2, cy + ry),
            intArrayOf(cx - rx / 2, cy + ry)
        )
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            drawLine(pixels, width, a[0], a[1], b[0], b[1])
        }
        return pixels
    }

    @Test fun extractsHexagonalEdgeCandidatesFromBitmapPixels() {
        val pixels = outlinedHexagon(240, 120, 120, 24, 17)
        val result = CryptoHexHexEdgeCandidateExtractor.extract(11L, 240, 240, pixels)
        assertEquals(11L, result.frameId)
        assertTrue(result.candidates.any {
            abs(it.centerX - 120) <= 5 && abs(it.centerY - 120) <= 5 &&
                it.edgeSupport >= 0.58f
        })
    }

    @Test fun blankFrameDoesNotInventHexagonCandidates() {
        val pixels = IntArray(240 * 240) { 0xff202020.toInt() }
        val result = CryptoHexHexEdgeCandidateExtractor.extract(12L, 240, 240, pixels)
        assertTrue(result.candidates.isEmpty())
    }

    @Test fun rejectsInvalidFrameBuffer() {
        val result = CryptoHexHexEdgeCandidateExtractor.extract(13L, 240, 240, IntArray(20))
        assertTrue(result.candidates.isEmpty())
        assertTrue(result.reason.contains("invalid"))
    }

    @Test fun scanReportsRawConsolidatedAndBudgetedCandidateCounts() {
        val pixels = outlinedHexagon(240, 120, 120, 24, 17)
        val result = CryptoHexHexEdgeCandidateExtractor.extract(14L, 240, 240, pixels)
        assertTrue(result.rawCandidateCount >= result.consolidatedCandidateCount)
        assertTrue(result.consolidatedCandidateCount >= result.candidates.size)
        assertTrue(result.candidates.size <= 2048)
    }

}
