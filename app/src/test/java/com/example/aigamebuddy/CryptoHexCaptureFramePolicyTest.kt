package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexCaptureFramePolicyTest {
    @Test
    fun denseCaptureDropsFramesAndKeepsAtMostOneSamplePerInterval() {
        val policy = CryptoHexCaptureFramePolicy(
            minimumIntervalMs = 1_000L,
            maximumPixels = 4_194_304L
        )
        var accepted = 0
        repeat(120) { frame ->
            if (policy.shouldAnalyze(frame * 16L)) accepted++
        }

        assertEquals("Two samples are expected across 1.9 seconds.", 2, accepted)
    }

    @Test
    fun frameAtIntervalBoundaryIsAccepted() {
        val policy = CryptoHexCaptureFramePolicy(1_000L, 4_194_304L)

        assertTrue(policy.shouldAnalyze(10_000L))
        assertFalse(policy.shouldAnalyze(10_999L))
        assertTrue(policy.shouldAnalyze(11_000L))
    }

    @Test
    fun resetAllowsFirstFrameOfNextCaptureCycle() {
        val policy = CryptoHexCaptureFramePolicy(1_000L, 4_194_304L)

        assertTrue(policy.shouldAnalyze(50_000L))
        policy.reset()
        assertTrue(policy.shouldAnalyze(50_001L))
    }

    @Test
    fun paddedCaptureBufferIsRejectedAbovePixelBudget() {
        val policy = CryptoHexCaptureFramePolicy(1_000L, 4_194_304L)

        assertTrue(policy.isWithinPixelBudget(2048, 2048))
        assertFalse(policy.isWithinPixelBudget(2049, 2048))
        assertFalse(policy.isWithinPixelBudget(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun reportsDeterministicArgbBufferUpperBound() {
        val policy = CryptoHexCaptureFramePolicy(1_000L, 4_194_304L)

        assertEquals(16_777_216L, policy.estimatedArgbBufferBytes(2048, 2048))
        assertNotNull(policy.estimatedArgbBufferBytes(352, 800))
        assertNull(policy.estimatedArgbBufferBytes(2049, 2048))
    }
}
