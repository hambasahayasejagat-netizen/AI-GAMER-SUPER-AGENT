package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSessionGenerationGuardTest {
    @Test
    fun staleProjectionStopCannotInvalidateNewerSession() {
        val guard = CaptureSessionGenerationGuard()
        val oldSession = guard.beginSession()
        val newSession = guard.beginSession()

        assertTrue(newSession > oldSession)
        assertFalse(guard.invalidateSession(oldSession))
        assertTrue(guard.isCurrent(newSession))
        assertEquals(newSession, guard.activeSessionId())
    }

    @Test
    fun currentProjectionStopInvalidatesOnlyItsOwnSession() {
        val guard = CaptureSessionGenerationGuard()
        val session = guard.beginSession()

        assertTrue(guard.invalidateSession(session))
        assertFalse(guard.isCurrent(session))
        assertEquals(0L, guard.activeSessionId())
    }

    @Test
    fun manualStopInvalidatesActiveSessionAndMakesLateCallbackStale() {
        val guard = CaptureSessionGenerationGuard()
        val session = guard.beginSession()

        guard.invalidateActiveSession()

        assertFalse(guard.invalidateSession(session))
        assertFalse(guard.isCurrent(session))
    }

    @Test
    fun eachNewSessionReceivesDistinctIdentity() {
        val guard = CaptureSessionGenerationGuard()
        val first = guard.beginSession()
        guard.invalidateActiveSession()
        val second = guard.beginSession()

        assertTrue(first != second)
        assertTrue(guard.isCurrent(second))
        assertFalse(guard.isCurrent(first))
    }
}
