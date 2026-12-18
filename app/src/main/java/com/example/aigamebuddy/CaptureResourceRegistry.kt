package com.example.aigamebuddy

/**
 * Owns one capture session's non-OCR resources. Releases in reverse acquisition
 * order, exactly once, and continues cleanup if one resource throws.
 */
internal class CaptureResourceRegistry(
    private val onReleaseError: (String, Exception) -> Unit = { _, _ -> }
) {
    private data class Entry(val name: String, val release: () -> Unit)
    private val lock = Any()
    private val entries = mutableListOf<Entry>()
    private var released = false

    fun register(name: String, release: () -> Unit) {
        val releaseImmediately = synchronized(lock) {
            if (released) true else {
                entries.add(Entry(name, release))
                false
            }
        }
        if (releaseImmediately) safelyRelease(name, release)
    }

    fun releaseAll() {
        val pending = synchronized(lock) {
            if (released) return
            released = true
            entries.toList().asReversed().also { entries.clear() }
        }
        pending.forEach { safelyRelease(it.name, it.release) }
    }

    private fun safelyRelease(name: String, release: () -> Unit) {
        try {
            release()
        } catch (error: Exception) {
            onReleaseError(name, error)
        }
    }
}
