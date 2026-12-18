package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexCaptureDiagnosticsTest {
    @Test
    fun reportsIncomingDroppedAnalyzedAndLatencyRatios() {
        val diagnostics = CryptoHexCaptureDiagnostics()
        repeat(120) { index ->
            diagnostics.onFrameAcquired()
            if (index % 60 == 0) {
                diagnostics.onFrameAnalyzed(7L + index, 12_000L + index, 32_000L)
            } else {
                diagnostics.onFrameDropped()
            }
        }

        val snapshot = diagnostics.snapshot()
        assertEquals(120L, snapshot.framesAcquired)
        assertEquals(2L, snapshot.framesAnalyzed)
        assertEquals(118L, snapshot.framesDropped)
        assertEquals(118.0 / 120.0, snapshot.dropRatio, 0.000001)
        assertEquals(67L, snapshot.maxAnalysisLatencyMs)
    }

    @Test
    fun tracksNativeHeapPeakAndNullableGraphicsMemory() {
        val diagnostics = CryptoHexCaptureDiagnostics()
        diagnostics.onRuntimeMemorySample(
            CryptoHexRuntimeMemoryDiagnostics.Snapshot(
                nativeHeapAllocatedBytes = 2_000L,
                nativeHeapSizeBytes = 8_000L,
                nativeHeapFreeBytes = 6_000L,
                nativePssKb = 120,
                graphicsPssKb = null
            )
        )
        diagnostics.onRuntimeMemorySample(
            CryptoHexRuntimeMemoryDiagnostics.Snapshot(
                nativeHeapAllocatedBytes = 3_500L,
                nativeHeapSizeBytes = 9_000L,
                nativeHeapFreeBytes = 5_500L,
                nativePssKb = 140,
                graphicsPssKb = 512
            )
        )

        val snapshot = diagnostics.snapshot()
        assertEquals(3_500L, snapshot.nativeHeapAllocatedBytes)
        assertEquals(3_500L, snapshot.peakNativeHeapAllocatedBytes)
        assertEquals(9_000L, snapshot.nativeHeapSizeBytes)
        assertEquals(5_500L, snapshot.nativeHeapFreeBytes)
        assertEquals(140, snapshot.nativePssKb)
        assertEquals(512, snapshot.graphicsPssKb)
    }

    @Test
    fun preservesUnavailableGraphicsMemoryAsNull() {
        val diagnostics = CryptoHexCaptureDiagnostics()
        diagnostics.onRuntimeMemorySample(
            CryptoHexRuntimeMemoryDiagnostics.Snapshot(
                nativeHeapAllocatedBytes = 2_000L,
                nativeHeapSizeBytes = 8_000L,
                nativeHeapFreeBytes = 6_000L,
                nativePssKb = 120,
                graphicsPssKb = null
            )
        )

        assertNull(diagnostics.snapshot().graphicsPssKb)
    }


    @Test
    fun recordsLastObservedFrameAndRuntimeSafetyCounters() {
        val diagnostics = CryptoHexCaptureDiagnostics()
        diagnostics.onObservedFrame(42L, 360, 800, "portrait")
        diagnostics.onOcrInvocation()
        diagnostics.onCallbackSuppressedAfterStop()
        diagnostics.onPassiveException()
        diagnostics.onResourceReleaseFailure()
        val snapshot = diagnostics.snapshot()
        assertEquals(42L, snapshot.lastFrameId)
        assertEquals(360, snapshot.lastFrameWidth)
        assertEquals(800, snapshot.lastFrameHeight)
        assertEquals("portrait", snapshot.lastFrameOrientation)
        assertEquals(1L, snapshot.ocrInvocationCount)
        assertEquals(1L, snapshot.callbacksSuppressedAfterStop)
        assertEquals(1L, snapshot.passiveExceptionCount)
        assertEquals(1L, snapshot.resourceReleaseFailureCount)
    }

    @Test
    fun metadataOnlySessionCountersRemainZeroByDefault() {
        val snapshot = CryptoHexCaptureDiagnostics().snapshot()
        assertEquals(0L, snapshot.ocrInvocationCount)
        assertEquals(0L, snapshot.callbacksSuppressedAfterStop)
        assertEquals(0L, snapshot.passiveExceptionCount)
        assertEquals(0L, snapshot.resourceReleaseFailureCount)
    }

    @Test
    fun tracksPeakHeapSampleAndResetsForNewSession() {
        val diagnostics = CryptoHexCaptureDiagnostics()
        diagnostics.onFrameAcquired()
        diagnostics.onFrameAnalyzed(11L, 1_000_000L, 4_000_000L)
        diagnostics.onFrameAcquired()
        diagnostics.onFrameAnalyzed(18L, 1_500_000L, 4_000_000L)

        assertEquals(1_500_000L, diagnostics.snapshot().peakSampledHeapUsedBytes)
        assertTrue(diagnostics.snapshot().maxAnalysisLatencyMs >= 18L)

        diagnostics.reset()
        val reset = diagnostics.snapshot()
        assertEquals(0L, reset.framesAcquired)
        assertEquals(0L, reset.peakSampledHeapUsedBytes)
    }
}
