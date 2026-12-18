package com.example.aigamebuddy

import org.junit.Assert.assertEquals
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
