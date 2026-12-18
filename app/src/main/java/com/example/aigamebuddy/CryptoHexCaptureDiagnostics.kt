package com.example.aigamebuddy

/**
 * Runtime counters sampled on the serialized ImageReader callback.
 * Heap values are JVM Runtime heap observations, not native graphics-memory totals.
 */
internal class CryptoHexCaptureDiagnostics {
    data class Snapshot(
        val framesAcquired: Long,
        val framesAnalyzed: Long,
        val framesDropped: Long,
        val dropRatio: Double,
        val lastAnalysisLatencyMs: Long,
        val maxAnalysisLatencyMs: Long,
        val totalAnalysisLatencyMs: Long,
        val sampledHeapUsedBytes: Long,
        val peakSampledHeapUsedBytes: Long,
        val sampledHeapCommittedBytes: Long
    )

    private var acquired = 0L
    private var analyzed = 0L
    private var dropped = 0L
    private var lastLatency = 0L
    private var maxLatency = 0L
    private var totalLatency = 0L
    private var sampledHeap = 0L
    private var peakHeap = 0L
    private var committedHeap = 0L

    @Synchronized fun onFrameAcquired() { acquired++ }
    @Synchronized fun onFrameDropped() { dropped++ }

    @Synchronized
    fun onFrameAnalyzed(latencyMs: Long, heapUsedBytes: Long, heapCommittedBytes: Long) {
        analyzed++
        val safeLatency = latencyMs.coerceAtLeast(0L)
        lastLatency = safeLatency
        maxLatency = maxOf(maxLatency, safeLatency)
        totalLatency += safeLatency
        sampledHeap = heapUsedBytes.coerceAtLeast(0L)
        peakHeap = maxOf(peakHeap, sampledHeap)
        committedHeap = heapCommittedBytes.coerceAtLeast(0L)
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val total = acquired
        return Snapshot(
            framesAcquired = acquired,
            framesAnalyzed = analyzed,
            framesDropped = dropped,
            dropRatio = if (total == 0L) 0.0 else dropped.toDouble() / total.toDouble(),
            lastAnalysisLatencyMs = lastLatency,
            maxAnalysisLatencyMs = maxLatency,
            totalAnalysisLatencyMs = totalLatency,
            sampledHeapUsedBytes = sampledHeap,
            peakSampledHeapUsedBytes = peakHeap,
            sampledHeapCommittedBytes = committedHeap
        )
    }

    @Synchronized fun reset() {
        acquired = 0L
        analyzed = 0L
        dropped = 0L
        lastLatency = 0L
        maxLatency = 0L
        totalLatency = 0L
        sampledHeap = 0L
        peakHeap = 0L
        committedHeap = 0L
    }
}
