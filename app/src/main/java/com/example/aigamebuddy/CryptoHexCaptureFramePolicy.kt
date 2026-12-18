package com.example.aigamebuddy

/**
 * Deterministic policy for passive frame sampling and capture-buffer bounds.
 * The capture callback calls this on its serialized worker thread.
 */
internal class CryptoHexCaptureFramePolicy(
    private val minimumIntervalMs: Long,
    private val maximumPixels: Long
) {
    private var lastAcceptedAtMs: Long? = null

    init {
        require(minimumIntervalMs > 0L)
        require(maximumPixels > 0L)
    }

    fun shouldAnalyze(nowMs: Long): Boolean {
        val previous = lastAcceptedAtMs
        if (previous != null && nowMs >= previous && nowMs - previous < minimumIntervalMs) {
            return false
        }
        lastAcceptedAtMs = nowMs
        return true
    }

    fun isWithinPixelBudget(width: Int, height: Int): Boolean =
        width > 0 && height > 0 && width.toLong() * height.toLong() <= maximumPixels

    /** Upper bound for one ARGB buffer; uses Long arithmetic to avoid Int overflow. */
    fun estimatedArgbBufferBytes(width: Int, height: Int): Long? {
        if (!isWithinPixelBudget(width, height)) return null
        return width.toLong() * height.toLong() * 4L
    }

    fun reset() {
        lastAcceptedAtMs = null
    }
}
