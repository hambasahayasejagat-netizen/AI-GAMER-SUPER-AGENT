package com.example.aigamebuddy

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Bitmap-only hexagonal edge candidate extractor.
 *
 * This is an intermediate vision stage: it returns scored local hexagon
 * candidates, NOT board/slot coordinates or calibration evidence.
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
    val candidateLimitReached: Boolean = false,
    val consolidatedCandidateCount: Int = candidates.size,
    /** Full-frame color-component bounds of the Crypto Hex board surface, when proven. */
    val boardSurfaceBounds: PixelRect? = null
)

object CryptoHexHexEdgeCandidateExtractor {
    private const val EDGE_THRESHOLD = 52f
    private const val MIN_EDGE_SUPPORT = 0.58f
    private const val MAX_CANDIDATES = 2048
    private const val CONSOLIDATION_CELL = 8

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

        // Collapse overlapping scale/center hypotheses before the 2048-item
        // budget. Keep the strongest representative; do not lower edge support.
        val ordered = raw.sortedByDescending { it.edgeSupport }
        val consolidated = ArrayList<CryptoHexEdgeCandidate>()
        val buckets = HashMap<Long, MutableList<Int>>()
        fun bucketKey(x: Int, y: Int): Long {
            val bx = floor(x.toDouble() / CONSOLIDATION_CELL).toLong()
            val by = floor(y.toDouble() / CONSOLIDATION_CELL).toLong()
            return (bx shl 32) xor (by and 0xffffffffL)
        }
        fun isDuplicate(candidate: CryptoHexEdgeCandidate): Boolean {
            val bx = candidate.centerX / CONSOLIDATION_CELL
            val by = candidate.centerY / CONSOLIDATION_CELL
            for (dy in -1..1) for (dx in -1..1) {
                val key = bucketKey((bx + dx) * CONSOLIDATION_CELL, (by + dy) * CONSOLIDATION_CELL)
                for (index in buckets[key].orEmpty()) {
                    val kept = consolidated[index]
                    val ratio = max(candidate.radiusX, kept.radiusX).toFloat() /
                        min(candidate.radiusX, kept.radiusX).coerceAtLeast(1)
                    if (ratio > 1.25f) continue
                    val deltaX = (candidate.centerX - kept.centerX).toFloat()
                    val deltaY = (candidate.centerY - kept.centerY).toFloat()
                    val distance = sqrt(deltaX * deltaX + deltaY * deltaY)
                    if (distance <= min(candidate.radiusX, kept.radiusX) * 0.65f) return true
                }
            }
            return false
        }
        ordered.forEach { candidate ->
            if (!isDuplicate(candidate)) {
                val index = consolidated.size
                consolidated += candidate
                buckets.getOrPut(bucketKey(candidate.centerX, candidate.centerY)) { mutableListOf() }
                    .add(index)
            }
        }

        // Preserve spatial coverage before applying the global candidate budget.
        val gridColumns = 8
        val gridRows = 16
        val spatialBuckets = Array(gridColumns * gridRows) { mutableListOf<CryptoHexEdgeCandidate>() }
        consolidated.forEach { candidate ->
            val column = (candidate.centerX * gridColumns / width).coerceIn(0, gridColumns - 1)
            val row = (candidate.centerY * gridRows / height).coerceIn(0, gridRows - 1)
            spatialBuckets[row * gridColumns + column].add(candidate)
        }
        spatialBuckets.forEach { it.sortByDescending { candidate -> candidate.edgeSupport } }

        val selected = ArrayList<CryptoHexEdgeCandidate>()
        var candidateLimitReached = false
        val maxBucketDepth = spatialBuckets.maxOfOrNull { it.size } ?: 0
        loop@ for (depth in 0 until maxBucketDepth) {
            for (bucket in spatialBuckets) {
                val candidate = bucket.getOrNull(depth) ?: continue
                if (selected.size >= MAX_CANDIDATES) {
                    candidateLimitReached = true
                    break@loop
                }
                selected.add(candidate)
            }
        }
        return CryptoHexEdgeScan(
            frameId = frameId,
            width = width,
            height = height,
            candidates = selected,
            reason = if (selected.isEmpty()) "No sufficiently supported hexagonal edge candidate."
                else "Overlapping hypotheses consolidated; spatially balanced candidates await board and tray validation.",
            rawCandidateCount = raw.size,
            candidateLimitReached = candidateLimitReached,
            consolidatedCandidateCount = consolidated.size,
            boardSurfaceBounds = CryptoHexBoardSurfaceDetector.detect(width, height, argb)
        )
    }
}
