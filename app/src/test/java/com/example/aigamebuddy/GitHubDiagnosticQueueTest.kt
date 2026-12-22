package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GitHubDiagnosticQueueTest {
    private val context get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun uploadIsDisabledByDefault() {
        val queue = GitHubDiagnosticQueue(context)
        assertFalse(queue.isEnabled())
        assertEquals(0, queue.pendingCount())
    }

    @Test fun enqueueDoesNotPersistOrScheduleBeforeOptIn() {
        val queue = GitHubDiagnosticQueue(context)
        assertFalse(queue.enqueue(samplePayload()))
        assertEquals(0, queue.pendingCount())
    }

    @Test fun durableAttemptGateSurvivesQueueRecreationAndBlocksSecondPost() {
        val queue = GitHubDiagnosticQueue(context)
        val sessionId = "test-session"
        // Seed only the internal pending record; no WorkManager operation is invoked.
        context.getSharedPreferences("github_diagnostic_queue_v1", android.content.Context.MODE_PRIVATE)
            .edit().putString("pending_$sessionId", "{}").commit()

        assertTrue(queue.beginUploadAttempt(sessionId))
        assertTrue(queue.hasUploadAttempt(sessionId))

        val recreatedQueue = GitHubDiagnosticQueue(context)
        assertFalse(recreatedQueue.beginUploadAttempt(sessionId))
        assertTrue(recreatedQueue.hasUploadAttempt(sessionId))
    }

    @Test fun heldForReconciliationCountExcludesEligiblePendingItems() {
        val queue = GitHubDiagnosticQueue(context)
        val sessionId = "ready-session"
        val prefs = context.getSharedPreferences("github_diagnostic_queue_v1", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("pending_$sessionId", "{}").commit()

        assertEquals(1, queue.pendingCount())
        assertEquals(0, queue.heldForReconciliationCount())

        prefs.edit().putBoolean("attempted_$sessionId", true).commit()
        assertEquals(1, queue.heldForReconciliationCount())
    }

    @Test fun heldForReconciliationCountExcludesItemsWithPersistedUploadReceipt() {
        val queue = GitHubDiagnosticQueue(context)
        val sessionId = "receipt-persisted-session"
        context.getSharedPreferences("github_diagnostic_queue_v1", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("pending_$sessionId", "{}")
            .putBoolean("attempted_$sessionId", true)
            .putString("uploaded_$sessionId", "https://github.com/hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT/issues/123")
            .commit()

        assertEquals(0, queue.pendingCount())
        assertEquals(0, queue.heldForReconciliationCount())
    }

    @Test fun explicitRateLimitRejectionCanClearAttemptGate() {
        val queue = GitHubDiagnosticQueue(context)
        val sessionId = "rate-limit-session"
        context.getSharedPreferences("github_diagnostic_queue_v1", android.content.Context.MODE_PRIVATE)
            .edit().putString("pending_$sessionId", "{}").commit()

        assertTrue(queue.beginUploadAttempt(sessionId))
        assertTrue(queue.clearUploadAttemptForExplicitRejection(sessionId))
        assertFalse(queue.hasUploadAttempt(sessionId))
        assertTrue(queue.beginUploadAttempt(sessionId))
    }

    @Test fun uploadedReceiptIsPersistedBeforePendingCleanup() {
        val queue = GitHubDiagnosticQueue(context)
        val sessionId = "uploaded-session"
        context.getSharedPreferences("github_diagnostic_queue_v1", android.content.Context.MODE_PRIVATE)
            .edit().putString("pending_$sessionId", "{}").putBoolean("attempted_$sessionId", true).commit()

        queue.markUploaded(sessionId, "https://github.com/hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT/issues/123")

        assertTrue(queue.isUploaded(sessionId))
        assertEquals(null, queue.payload(sessionId))
        assertFalse(queue.hasUploadAttempt(sessionId))
    }

    private fun samplePayload() = GitHubDiagnosticPayload(
        appVersion = "test",
        buildId = "unit-test",
        startedAtEpochMs = 100L,
        stoppedAtEpochMs = 200L,
        passiveMode = true,
        ocrInvocationCount = 0L,
        framesAcquired = 1L,
        framesAnalyzed = 1L,
        framesDropped = 0L,
        dropRatio = 0.0,
        lastFrameId = 1L,
        lastFrameWidth = 352,
        lastFrameHeight = 800,
        lastFrameOrientation = "portrait",
        lastAnalysisLatencyMs = 1L,
        maxAnalysisLatencyMs = 1L,
        totalAnalysisLatencyMs = 1L,
        heapUsedBytes = 1L,
        peakHeapUsedBytes = 1L,
        heapCommittedBytes = 1L,
        nativeHeapAllocatedBytes = 1L,
        nativeHeapSizeBytes = 1L,
        nativeHeapFreeBytes = 0L,
        nativePssKb = 1,
        graphicsPssKb = null,
        callbacksSuppressedAfterStop = 0L,
        passiveExceptionCount = 0L,
        resourceReleaseFailureCount = 0L,
        stopCompleted = true
    )
}
