package com.example.aigamebuddy

import android.os.Debug

/**
 * Best-effort, read-only memory snapshot for passive runtime diagnostics.
 *
 * Native heap values come from Android's native allocator counters.
 * graphicsPssKb is Android's process graphics PSS category when exposed by
 * the platform; it is NOT a complete or device-independent GPU allocation
 * counter. A null value means the platform did not expose that category.
 */
internal object CryptoHexRuntimeMemoryDiagnostics {
    data class Snapshot(
        val nativeHeapAllocatedBytes: Long,
        val nativeHeapSizeBytes: Long,
        val nativeHeapFreeBytes: Long,
        val nativePssKb: Int,
        val graphicsPssKb: Int?
    )

    fun sample(): Snapshot {
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val graphicsPss = memoryInfo.memoryStats["summary.graphics"]?.toIntOrNull()
        return Snapshot(
            nativeHeapAllocatedBytes = Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L),
            nativeHeapSizeBytes = Debug.getNativeHeapSize().coerceAtLeast(0L),
            nativeHeapFreeBytes = Debug.getNativeHeapFreeSize().coerceAtLeast(0L),
            nativePssKb = memoryInfo.nativePss.coerceAtLeast(0),
            graphicsPssKb = graphicsPss?.coerceAtLeast(0)
        )
    }
}
