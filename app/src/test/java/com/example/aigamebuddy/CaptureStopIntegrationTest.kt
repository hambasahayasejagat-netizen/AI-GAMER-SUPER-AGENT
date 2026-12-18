package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureStopIntegrationTest {
    @Test
    fun captureBackpressureOcrStopAndCleanupFollowOneLifecycle() {
        val policy = CryptoHexCaptureFramePolicy(1_000L, 4_194_304L)
        val diagnostics = CryptoHexCaptureDiagnostics()
        val released = mutableListOf<String>()
        val resourceRegistry = CaptureResourceRegistry()
        resourceRegistry.register("capture-worker") { released.add("worker") }
        resourceRegistry.register("image-reader") { released.add("image-reader") }
        resourceRegistry.register("virtual-display") { released.add("virtual-display") }

        var ocrBitmapsReleased = false
        val ocrLease = OcrResourceLease {
            ocrBitmapsReleased = true
            released.add("ocr-bitmaps")
        }

        repeat(120) { index ->
            diagnostics.onFrameAcquired()
            val nowMs = index * 16L
            if (policy.shouldAnalyze(nowMs)) {
                diagnostics.onFrameAnalyzed(8L, 2_000_000L + index, 8_000_000L)
            } else {
                diagnostics.onFrameDropped()
            }
        }

        // OCR has two asynchronous ML tasks using the accepted frame's crops.
        ocrLease.taskStarted()
        ocrLease.taskStarted()

        // STOP invalidates the OCR request and releases capture resources immediately.
        ocrLease.closeWhenIdle()
        resourceRegistry.releaseAll()

        assertEquals(120L, diagnostics.snapshot().framesAcquired)
        assertEquals(2L, diagnostics.snapshot().framesAnalyzed)
        assertEquals(118L, diagnostics.snapshot().framesDropped)
        assertEquals(listOf("virtual-display", "image-reader", "worker"), released)
        assertTrue(!ocrBitmapsReleased)

        // Both ML Kit callbacks complete after STOP; only now may OCR bitmaps be recycled.
        ocrLease.taskFinished()
        assertTrue(!ocrBitmapsReleased)
        ocrLease.taskFinished()

        assertTrue(ocrBitmapsReleased)
        assertEquals(
            listOf("virtual-display", "image-reader", "worker", "ocr-bitmaps"),
            released
        )
    }
}
