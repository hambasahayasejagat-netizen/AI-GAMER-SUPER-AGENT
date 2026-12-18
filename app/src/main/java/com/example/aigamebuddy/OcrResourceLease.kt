package com.example.aigamebuddy

/**
 * Keeps OCR-owned resources alive until every successfully started async task
 * reports completion, even when STOP or a later task-construction exception
 * requests cleanup first.
 */
internal class OcrResourceLease(private val releaseResources: () -> Unit) {
    private val lock = Any()
    private var pendingTasks = 0
    private var closeRequested = false
    private var released = false

    fun taskStarted() {
        synchronized(lock) {
            check(!closeRequested && !released) { "OCR resource lease is already closing" }
            pendingTasks++
        }
    }

    fun taskFinished() {
        val releaseNow = synchronized(lock) {
            if (pendingTasks > 0) pendingTasks--
            shouldReleaseLocked()
        }
        if (releaseNow) releaseResources()
    }

    fun closeWhenIdle() {
        val releaseNow = synchronized(lock) {
            closeRequested = true
            shouldReleaseLocked()
        }
        if (releaseNow) releaseResources()
    }

    private fun shouldReleaseLocked(): Boolean {
        if (!closeRequested || pendingTasks != 0 || released) return false
        released = true
        return true
    }
}
