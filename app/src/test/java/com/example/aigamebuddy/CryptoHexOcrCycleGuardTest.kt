package com.example.aigamebuddy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexOcrCycleGuardTest {
    @Test
    fun cancelledPendingOcrRequestCannotPublishAsCurrent() {
        val guard = CryptoHexOcrCycleGuard()
        val pending = guard.begin(10L)

        guard.cancelCycle()

        assertFalse(guard.isCurrent(pending))
        assertFalse(guard.finish(pending))
    }

    @Test
    fun newerOcrRequestInvalidatesEarlierRequest() {
        val guard = CryptoHexOcrCycleGuard()
        val first = guard.begin(1L)
        val second = guard.begin(2L)

        assertFalse(guard.isCurrent(first))
        assertTrue(guard.isCurrent(second))
        assertTrue(guard.finish(second))
    }

    @Test
    fun cancellationAndNewCycleRemainMonotonic() {
        val guard = CryptoHexOcrCycleGuard()
        val beforeStop = guard.begin(5L)
        guard.cancelCycle()
        val afterStop = guard.begin(6L)

        assertFalse(guard.isCurrent(beforeStop))
        assertTrue(guard.isCurrent(afterStop))
        assertTrue(guard.finish(afterStop))
    }
}
