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
        val sampledHeapCommittedBytes: Long,
        val nativeHeapAllocatedBytes: Long,
        val peakNativeHeapAllocatedBytes: Long,
        val nativeHeapSizeBytes: Long,
        val nativeHeapFreeBytes: Long,
        val nativePssKb: Int,
        val graphicsPssKb: Int?,
        val lastFrameId: Long,
        val lastFrameWidth: Int,
        val lastFrameHeight: Int,
        val lastFrameOrientation: String,
        val ocrInvocationCount: Long,
        val callbacksSuppressedAfterStop: Long,
        val passiveExceptionCount: Long,
        val resourceReleaseFailureCount: Long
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
    private var nativeHeapAllocated = 0L
    private var peakNativeHeapAllocated = 0L
    private var nativeHeapSize = 0L
    private var nativeHeapFree = 0L
    private var nativePss = 0
    private var graphicsPss: Int? = null
    private var lastFrameId = 0L
    private var lastFrameWidth = 0
    private var lastFrameHeight = 0
    private var lastFrameOrientation = "unknown"
    private var ocrInvocationCount = 0L
    private var callbacksSuppressedAfterStop = 0L
    private var passiveExceptionCount = 0L
    private var resourceReleaseFailureCount = 0L

    @Synchronized fun onObservedFrame(frameId: Long, width: Int, height: Int, orientation: String) {
        lastFrameId = frameId
        lastFrameWidth = width
        lastFrameHeight = height
        lastFrameOrientation = orientation
    }
    @Synchronized fun onOcrInvocation() { ocrInvocationCount++ }
    @Synchronized fun onCallbackSuppressedAfterStop() { callbacksSuppressedAfterStop++ }
    @Synchronized fun onPassiveException() { passiveExceptionCount++ }
    @Synchronized fun onResourceReleaseFailure() { resourceReleaseFailureCount++ }

    @Synchronized fun onRuntimeMemorySample(sample: CryptoHexRuntimeMemoryDiagnostics.Snapshot) {
        nativeHeapAllocated = sample.nativeHeapAllocatedBytes
        peakNativeHeapAllocated = maxOf(peakNativeHeapAllocated, nativeHeapAllocated)
        nativeHeapSize = sample.nativeHeapSizeBytes
        nativeHeapFree = sample.nativeHeapFreeBytes
        nativePss = sample.nativePssKb
        graphicsPss = sample.graphicsPssKb
    }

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
            sampledHeapCommittedBytes = committedHeap,
            nativeHeapAllocatedBytes = nativeHeapAllocated,
            peakNativeHeapAllocatedBytes = peakNativeHeapAllocated,
            nativeHeapSizeBytes = nativeHeapSize,
            nativeHeapFreeBytes = nativeHeapFree,
            nativePssKb = nativePss,
            graphicsPssKb = graphicsPss,
            lastFrameId = lastFrameId,
            lastFrameWidth = lastFrameWidth,
            lastFrameHeight = lastFrameHeight,
            lastFrameOrientation = lastFrameOrientation,
            ocrInvocationCount = ocrInvocationCount,
            callbacksSuppressedAfterStop = callbacksSuppressedAfterStop,
            passiveExceptionCount = passiveExceptionCount,
            resourceReleaseFailureCount = resourceReleaseFailureCount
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
        nativeHeapAllocated = 0L
        peakNativeHeapAllocated = 0L
        nativeHeapSize = 0L
        nativeHeapFree = 0L
        nativePss = 0
        graphicsPss = null
        lastFrameId = 0L
        lastFrameWidth = 0
        lastFrameHeight = 0
        lastFrameOrientation = "unknown"
        ocrInvocationCount = 0L
        callbacksSuppressedAfterStop = 0L
        passiveExceptionCount = 0L
        resourceReleaseFailureCount = 0L
    }
}
