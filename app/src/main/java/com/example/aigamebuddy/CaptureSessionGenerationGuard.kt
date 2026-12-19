package com.example.aigamebuddy

import java.util.concurrent.atomic.AtomicLong

/**
 * Associates MediaProjection callbacks with the capture session that registered them.
 * A late callback from an older projection must never tear down a newer session.
 */
internal class CaptureSessionGenerationGuard {
    private val nextSessionId = AtomicLong(0L)
    private val activeSessionId = AtomicLong(0L)

    fun beginSession(): Long {
        val sessionId = nextSessionId.incrementAndGet()
        activeSessionId.set(sessionId)
        return sessionId
    }

    fun isCurrent(sessionId: Long): Boolean =
        sessionId != 0L && activeSessionId.get() == sessionId

    fun invalidateSession(sessionId: Long): Boolean =
        sessionId != 0L && activeSessionId.compareAndSet(sessionId, 0L)

    fun invalidateActiveSession() {
        activeSessionId.set(0L)
    }

    fun activeSessionId(): Long = activeSessionId.get()
}
