package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubDiagnosticPayloadTest {
    private fun payload(
        sessionId: String = java.util.UUID.randomUUID().toString(),
        orientation: String = "portrait"
    ) = GitHubDiagnosticPayload(
        sessionId = sessionId,
        appVersion = "0.1.0",
        buildId = "test-build",
        startedAtEpochMs = 1_000L,
        stoppedAtEpochMs = 2_000L,
        passiveMode = true,
        ocrInvocationCount = 0L,
        framesAcquired = 10L,
        framesAnalyzed = 8L,
        framesDropped = 2L,
        dropRatio = 0.2,
        lastFrameId = 10L,
        lastFrameWidth = 352,
        lastFrameHeight = 800,
        lastFrameOrientation = orientation,
        lastAnalysisLatencyMs = 20L,
        maxAnalysisLatencyMs = 40L,
        totalAnalysisLatencyMs = 100L,
        heapUsedBytes = 1_000L,
        peakHeapUsedBytes = 1_500L,
        heapCommittedBytes = 2_000L,
        nativeHeapAllocatedBytes = 500L,
        nativeHeapSizeBytes = 800L,
        nativeHeapFreeBytes = 300L,
        nativePssKb = 4_000,
        graphicsPssKb = null,
        callbacksSuppressedAfterStop = 1L,
        passiveExceptionCount = 0L,
        resourceReleaseFailureCount = 0L,
        stopCompleted = true
    )

    @Test fun generatedSessionIdsAreUnique() {
        assertNotEquals(payload().sessionId, payload().sessionId)
    }

    @Test fun jsonContainsOnlyAllowlistedFields() {
        val json = payload().toJson()
        assertTrue(json.startsWith("{"))
        assertTrue(json.endsWith("}"))
        assertTrue(json.contains("\"ocrInvocationCount\":0"))
        assertTrue(json.contains("\"graphicsPssKb\":null"))
        assertFalse(json.contains("ocrText"))
        assertFalse(json.contains("gameCommand"))
        assertFalse(json.contains("screenshot"))
        assertFalse(json.contains("token"))
        assertFalse(json.contains("experienceMemory"))
    }

    @Test fun jsonEscapesStringValues() {
        val json = payload(orientation = "portrait\"\\\n").toJson()
        assertTrue(json.contains("portrait\\\"\\\\\\n"))
    }

    @Test fun issueBodyIncludesSessionIdAndPrivacyStatement() {
        val value = payload()
        val body = value.toIssueBody()
        assertTrue(body.contains(value.sessionId))
        assertTrue(body.contains("allowlisted scalar diagnostics only"))
        assertTrue(body.contains("```json"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSessionId() {
        payload(sessionId = "not-a-uuid")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDropRatio() {
        payload().copy(dropRatio = 1.5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeCounters() {
        payload().copy(framesDropped = -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTimestampInversion() {
        payload().copy(startedAtEpochMs = 3_000L)
    }
}
