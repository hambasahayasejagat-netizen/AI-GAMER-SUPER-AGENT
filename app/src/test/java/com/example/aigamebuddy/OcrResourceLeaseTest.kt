package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class OcrResourceLeaseTest {
    @Test
    fun exceptionAfterFirstTaskDefersCleanupUntilThatTaskCompletes() {
        val releases = AtomicInteger()
        val lease = OcrResourceLease { releases.incrementAndGet() }

        lease.taskStarted() // First ML task has been submitted.
        lease.closeWhenIdle() // Second task creation throws; STOP may also have happened.

        assertEquals(0, releases.get())
        lease.taskFinished()
        assertEquals(1, releases.get())
        lease.closeWhenIdle()
        assertEquals(1, releases.get())
    }

    @Test
    fun stopWaitsForEveryOutstandingOcrCallbackAndReleasesOnlyOnce() {
        val releases = AtomicInteger()
        val lease = OcrResourceLease { releases.incrementAndGet() }

        lease.taskStarted()
        lease.taskStarted()
        lease.closeWhenIdle()
        lease.taskFinished()

        assertEquals(0, releases.get())
        lease.taskFinished()
        assertEquals(1, releases.get())
        lease.taskFinished()
        assertEquals(1, releases.get())
    }

    @Test
    fun closeWithoutPendingTasksReleasesImmediatelyAndRejectsNewTasks() {
        val releases = AtomicInteger()
        val lease = OcrResourceLease { releases.incrementAndGet() }

        lease.closeWhenIdle()

        assertEquals(1, releases.get())
        var rejected = false
        try {
            lease.taskStarted()
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue(rejected)
        assertFalse(releases.get() > 1)
    }
}
