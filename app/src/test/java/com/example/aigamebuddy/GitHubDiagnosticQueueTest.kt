package com.example.aigamebuddy

import androidx.test.core.app.ApplicationProvider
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
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun uploadIsDisabledByDefault() {
        val queue = GitHubDiagnosticQueue(context)
        assertFalse(queue.isEnabled())
        assertEquals(0, queue.pendingCount())
    }

    @Test fun optInCanBeDisabledAgain() {
        val queue = GitHubDiagnosticQueue(context)
        queue.setEnabled(true)
        assertTrue(queue.isEnabled())
        queue.setEnabled(false)
        assertFalse(queue.isEnabled())
    }

    @Test fun enqueueDoesNotPersistOrScheduleBeforeOptIn() {
        val queue = GitHubDiagnosticQueue(context)
        assertFalse(queue.enqueue(samplePayload()))
        assertEquals(0, queue.pendingCount())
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
