package com.example.aigamebuddy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassiveCaptureOcrPolicyTest {
    @Test
    fun passiveMetadataModeDefaultsToOcrOff() {
        assertFalse(PassiveCaptureOcrPolicy.shouldInitializeRecognizer(
            passiveMode = true,
            passiveOcrEnabled = false
        ))
    }

    @Test
    fun passiveOcrRequiresExplicitOptIn() {
        assertTrue(PassiveCaptureOcrPolicy.shouldInitializeRecognizer(
            passiveMode = true,
            passiveOcrEnabled = true
        ))
    }

    @Test
    fun normalCaptureKeepsExistingOcrInitialization() {
        assertTrue(PassiveCaptureOcrPolicy.shouldInitializeRecognizer(
            passiveMode = false,
            passiveOcrEnabled = false
        ))
    }
}
