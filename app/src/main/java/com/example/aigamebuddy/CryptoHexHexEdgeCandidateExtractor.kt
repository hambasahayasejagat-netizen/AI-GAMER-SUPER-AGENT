package com.example.aigamebuddy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Bitmap-only hexagonal edge candidate extractor.
 *
 * This is deliberately an intermediate vision stage: it returns scored local
 * hexagon candidates, NOT board/slot coordinates or calibration evidence.
 * A later lattice/temporal stage must group candidates and prove exactly three
 * tray slots before CryptoHexGeometryDetector may accept any geometry.
 */
data class CryptoHexEdgeCandidate(
    val centerX: Int,
    val centerY: Int,
    val radiusX: Int,
    val radiusY: Int,
    val edgeSupport: Float
)

data class CryptoHexEdgeScan(
    val frameId: Long,
    val width: Int,
    val height: Int,
    val candidates: List<CryptoHexEdgeCandidate>,
    val reason: String,
    val rawCandidateCount: Int = candidates.size,
    val candidateLimitReached: Boolean = false
)

object CryptoHexHexEdgeCandidateExtractor {
    private const val EDGE_THRESHOLD = 52f
    private const val MIN_EDGE_SUPPORT = 0.58f
    // Keep a wider spatial sample: real-frame diagnostics found 34,947 raw candidates
    // but the 160-item cap left only one candidate below the detected board.
    // This changes only the scan budget; edge-support and fail-closed checks stay intact.
    private const val MAX_CANDIDATES = 512

    /**
     * Scans one immutable ARGB frame. The input array must contain width*height
     * pixels from that exact frame; no coordinates are reused between frames.
     */
    fun extract(
        frameId: Long,
        width: Int,
        height: Int,
        argb: IntArray
    ): CryptoHexEdgeScan {
        fun empty(reason: String) = CryptoHexEdgeScan(frameId, width, height, emptyList(), reason)
        if (frameId <= 0L || width < 48 || height < 48 ||
            width.toLong() * height.toLong() != argb.size.toLong()
        ) return empty("Frame ID, dimensions, or pixel buffer is invalid.")

        val gray = IntArray(argb.size) { index ->
            val color = argb[index]
            (77 * ((color shr 16) and 0xff) +
                150 * ((color shr 8) and 0xff) +
                29 * (color and 0xff)) shr 8
        }
        val gradient = FloatArray(argb.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = -gray[i - width - 1] - 2 * gray[i - 1] - gray[i + width - 1] +
                    gray[i - width + 1] + 2 * gray[i + 1] + gray[i + width + 1]
                val gy = -gray[i - width - 1] - 2 * gray[i - width] - gray[i - width + 1] +
                    gray[i + width - 1] + 2 * gray[i + width] + gray[i + width + 1]
                gradient[i] = sqrt((gx * gx + gy * gy).toFloat())
            }
        }

        val minDimension = min(width, height)
        val minRadius = max(5, minDimension / 32)
        val maxRadius = max(minRadius, minDimension / 9)
        val radiusStep = max(2, minDimension / 64)
        val scanStep = max(2, minDimension / 120)
        val raw = ArrayList<CryptoHexEdgeCandidate>()

        fun edgeAt(x: Int, y: Int): Boolean {
            if (x !in 1 until width - 1 || y !in 1 until height - 1) return false
            var strongest = 0f
            for (dy in -1..1) for (dx in -1..1) {
                strongest = max(strongest, gradient[(y + dy) * width + x + dx])
            }
            return strongest >= EDGE_THRESHOLD
        }

        // Flat-top hexagon perimeter: six straight sides, sampled in both
        // directions so partially occluded cell edges can still be candidates.
        fun support(cx: Int, cy: Int, rx: Int, ry: Int): Float {
            val vertices = arrayOf(
                intArrayOf(cx - rx, cy),
                intArrayOf(cx - rx / 2, cy - ry),
                intArrayOf(cx + rx / 2, cy - ry),
                intArrayOf(cx + rx, cy),
                intArrayOf(cx + rx / 2, cy + ry),
                intArrayOf(cx - rx / 2, cy + ry)
            )
            var hits = 0
            var samples = 0
            for (side in vertices.indices) {
                val a = vertices[side]
                val b = vertices[(side + 1) % vertices.size]
                val length = max(abs(b[0] - a[0]), abs(b[1] - a[1]))
                val count = max(4, length / 2)
                for (step in 1 until count) {
                    val t = step.toFloat() / count
                    val x = (a[0] + (b[0] - a[0]) * t).toInt()
                    val y = (a[1] + (b[1] - a[1]) * t).toInt()
                    samples++
                    if (edgeAt(x, y)) hits++
                }
            }
            return if (samples == 0) 0f else hits.toFloat() / samples
        }

        var rx = minRadius
        while (rx <= maxRadius) {
            val ry = max(4, (rx * 0.72f).toInt())
            for (cy in ry + 2 until height - ry - 2 step scanStep) {
                for (cx in rx + 2 until width - rx - 2 step scanStep) {
                    val score = support(cx, cy, rx, ry)
                    if (score >= MIN_EDGE_SUPPORT) {
                        raw.add(CryptoHexEdgeCandidate(cx, cy, rx, ry, score))
                    }
                }
            }
            rx += radiusStep
        }

        // Preserve spatial coverage before applying the global candidate budget.
        // A global score sort can spend all 512 entries in one visually dense area,
        // hiding the board edges or the tray lower in the same frame.
        // Each cell keeps its strongest candidates; round-robin selection then
        // gives every part of the frame a chance without relaxing edge support.
        val gridColumns = 8
        val gridRows = 16
        val spatialBuckets = Array(gridColumns * gridRows) { mutableListOf<CryptoHexEdgeCandidate>() }
        raw.forEach { candidate ->
            val column = (candidate.centerX * gridColumns / width).coerceIn(0, gridColumns - 1)
            val row = (candidate.centerY * gridRows / height).coerceIn(0, gridRows - 1)
            spatialBuckets[row * gridColumns + column].add(candidate)
        }
        spatialBuckets.forEach { bucket ->
            bucket.sortByDescending { it.edgeSupport }
        }

        // Greedy non-maximum suppression is performed over a spatially balanced
        // stream so dense HUD/board regions cannot monopolize the scan budget.
        val selected = ArrayList<CryptoHexEdgeCandidate>()
        var candidateLimitReached = false
        val maxBucketDepth = spatialBuckets.maxOfOrNull { it.size } ?: 0
        loop@ for (depth in 0 until maxBucketDepth) {
            for (bucket in spatialBuckets) {
                val candidate = bucket.getOrNull(depth) ?: continue
                val duplicate = selected.any { kept ->
                    val dx = abs(candidate.centerX - kept.centerX)
                    val dy = abs(candidate.centerY - kept.centerY)
                    dx < min(candidate.radiusX, kept.radiusX) / 2 &&
                        dy < min(candidate.radiusY, kept.radiusY) / 2
                }
                if (duplicate) continue
                if (selected.size >= MAX_CANDIDATES) {
                    candidateLimitReached = true
                    break@loop
                }
                selected.add(candidate)
            }
        }
        return CryptoHexEdgeScan(
            frameId, width, height, selected,
            if (selected.isEmpty()) "No sufficiently supported hexagonal edge candidate."
            else "Spatially balanced hexagonal edge candidates extracted; board and slot grouping is not yet validated.",
            rawCandidateCount = raw.size,
            candidateLimitReached = candidateLimitReached
        )
    }
}
