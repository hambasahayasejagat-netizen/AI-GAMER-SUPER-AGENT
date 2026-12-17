package com.example.aigamebuddy

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class CryptoHexOcrStatus {
    WAITING_FOR_CALIBRATION,
    PROCESSING,
    SUCCESS,
    EMPTY,
    ERROR
}

data class CryptoHexOcrRequest(
    val requestId: Long,
    val cycleId: Long,
    val frameId: Long
)

/**
 * Tracks OCR request ownership independently from camera frame arrival.
 * A newer camera frame does not invalidate an in-flight OCR request; only a
 * replacement request or explicit cycle cancellation makes its result stale.
 */
class CryptoHexOcrCycleGuard {
    private val nextRequestId = AtomicLong(0L)
    private val nextCycleId = AtomicLong(0L)
    private val activeRequest = AtomicReference<CryptoHexOcrRequest?>(null)

    fun begin(frameId: Long): CryptoHexOcrRequest {
        require(frameId >= 0L)
        return CryptoHexOcrRequest(
            requestId = nextRequestId.incrementAndGet(),
            cycleId = nextCycleId.get(),
            frameId = frameId
        ).also(activeRequest::set)
    }

    fun isCurrent(request: CryptoHexOcrRequest): Boolean =
        activeRequest.get() == request && request.cycleId == nextCycleId.get()

    fun cancelCycle() {
        nextCycleId.incrementAndGet()
        activeRequest.set(null)
    }

    fun finish(request: CryptoHexOcrRequest): Boolean {
        if (!isCurrent(request)) return false
        return activeRequest.compareAndSet(request, null)
    }
}
