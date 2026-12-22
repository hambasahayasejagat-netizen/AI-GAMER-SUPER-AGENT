package com.example.aigamebuddy

import java.util.UUID

/**
 * Strict allowlist for one completed passive diagnostic session.
 *
 * This value deliberately has no fields for OCR text, commands, screenshots,
 * experience memory, account identifiers, precise location, or credentials.
 */
internal data class GitHubDiagnosticPayload(
    val sessionId: String = UUID.randomUUID().toString(),
    val schemaVersion: Int = 1,
    val appVersion: String,
    val buildId: String,
    val startedAtEpochMs: Long,
    val stoppedAtEpochMs: Long,
    val passiveMode: Boolean,
    val ocrInvocationCount: Long,
    val framesAcquired: Long,
    val framesAnalyzed: Long,
    val framesDropped: Long,
    val dropRatio: Double,
    val lastFrameId: Long,
    val lastFrameWidth: Int,
    val lastFrameHeight: Int,
    val lastFrameOrientation: String,
    val lastAnalysisLatencyMs: Long,
    val maxAnalysisLatencyMs: Long,
    val totalAnalysisLatencyMs: Long,
    val heapUsedBytes: Long,
    val peakHeapUsedBytes: Long,
    val heapCommittedBytes: Long,
    val nativeHeapAllocatedBytes: Long,
    val nativeHeapSizeBytes: Long,
    val nativeHeapFreeBytes: Long,
    val nativePssKb: Int,
    val graphicsPssKb: Int?,
    val callbacksSuppressedAfterStop: Long,
    val passiveExceptionCount: Long,
    val resourceReleaseFailureCount: Long,
    val stopCompleted: Boolean
) {
    init {
        require(runCatching { UUID.fromString(sessionId) }.isSuccess) { "Invalid session ID" }
        require(schemaVersion == 1) { "Unsupported diagnostic schema" }
        require(appVersion.length <= 40 && buildId.length <= 80) { "Build metadata too long" }
        require(startedAtEpochMs >= 0 && stoppedAtEpochMs >= startedAtEpochMs) { "Invalid session timestamps" }
        require(lastFrameOrientation.length <= 24) { "Orientation too long" }
        require(dropRatio.isFinite() && dropRatio in 0.0..1.0) { "Invalid drop ratio" }
        require(listOf(ocrInvocationCount, framesAcquired, framesAnalyzed, framesDropped,
            lastFrameId, lastAnalysisLatencyMs, maxAnalysisLatencyMs, totalAnalysisLatencyMs,
            heapUsedBytes, peakHeapUsedBytes, heapCommittedBytes, nativeHeapAllocatedBytes,
            nativeHeapSizeBytes, nativeHeapFreeBytes, callbacksSuppressedAfterStop,
            passiveExceptionCount, resourceReleaseFailureCount).all { it >= 0 }) {
            "Diagnostic counters must be non-negative"
        }
        require(lastFrameWidth >= 0 && lastFrameHeight >= 0 && nativePssKb >= 0 &&
            (graphicsPssKb == null || graphicsPssKb >= 0)) { "Invalid diagnostic dimensions or memory values" }
    }

    /** Stable, bounded JSON containing only the explicitly declared fields. */
    fun toJson(): String = buildString {
        append('{')
        field("schemaVersion", schemaVersion.toString(), false)
        field("sessionId", quote(sessionId))
        field("appVersion", quote(appVersion.take(40)))
        field("buildId", quote(buildId.take(80)))
        field("startedAtEpochMs", startedAtEpochMs.toString())
        field("stoppedAtEpochMs", stoppedAtEpochMs.toString())
        field("passiveMode", passiveMode.toString())
        field("ocrInvocationCount", ocrInvocationCount.toString())
        field("framesAcquired", framesAcquired.toString())
        field("framesAnalyzed", framesAnalyzed.toString())
        field("framesDropped", framesDropped.toString())
        field("dropRatio", dropRatio.toString())
        field("lastFrameId", lastFrameId.toString())
        field("lastFrameWidth", lastFrameWidth.toString())
        field("lastFrameHeight", lastFrameHeight.toString())
        field("lastFrameOrientation", quote(lastFrameOrientation))
        field("lastAnalysisLatencyMs", lastAnalysisLatencyMs.toString())
        field("maxAnalysisLatencyMs", maxAnalysisLatencyMs.toString())
        field("totalAnalysisLatencyMs", totalAnalysisLatencyMs.toString())
        field("heapUsedBytes", heapUsedBytes.toString())
        field("peakHeapUsedBytes", peakHeapUsedBytes.toString())
        field("heapCommittedBytes", heapCommittedBytes.toString())
        field("nativeHeapAllocatedBytes", nativeHeapAllocatedBytes.toString())
        field("nativeHeapSizeBytes", nativeHeapSizeBytes.toString())
        field("nativeHeapFreeBytes", nativeHeapFreeBytes.toString())
        field("nativePssKb", nativePssKb.toString())
        field("graphicsPssKb", graphicsPssKb?.toString() ?: "null")
        field("callbacksSuppressedAfterStop", callbacksSuppressedAfterStop.toString())
        field("passiveExceptionCount", passiveExceptionCount.toString())
        field("resourceReleaseFailureCount", resourceReleaseFailureCount.toString())
        field("stopCompleted", stopCompleted.toString())
        append('}')
    }

    fun toIssueBody(): String = buildString {
        appendLine("Automated passive diagnostic session")
        appendLine()
        appendLine("- Session ID: `$sessionId`")
        appendLine("- Schema: $schemaVersion")
        appendLine("- App version: `$appVersion`")
        appendLine("- Build: `$buildId`")
        appendLine("- Passive mode: $passiveMode")
        appendLine("- STOP completed: $stopCompleted")
        appendLine()
        appendLine("### Sanitized diagnostic JSON")
        appendLine("```json")
        appendLine(toJson())
        appendLine("```")
        appendLine()
        append("This issue contains allowlisted scalar diagnostics only; no screenshots, OCR text, game commands, session memory, or credentials.")
    }

    private fun StringBuilder.field(name: String, value: String, comma: Boolean = true) {
        if (comma) append(',')
        append(quote(name)).append(':').append(value)
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }
}
