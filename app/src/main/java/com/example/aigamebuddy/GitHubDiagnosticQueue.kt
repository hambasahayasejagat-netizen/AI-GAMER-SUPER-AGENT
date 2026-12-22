package com.example.aigamebuddy

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * App-private bounded queue. A session is persisted before any WorkManager request.
 * No work is scheduled until the explicit opt-in preference is true.
 */
internal class GitHubDiagnosticQueue(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun enqueue(payload: GitHubDiagnosticPayload): Boolean {
        if (!prefs.getBoolean(KEY_ENABLED, false)) return false
        require(payload.passiveMode && payload.stopCompleted) { "Only completed passive sessions may be queued" }
        val json = payload.toIssueBody()
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_PAYLOAD_BYTES) { "Diagnostic payload too large" }
        val key = SESSION_PREFIX + payload.sessionId
        if (prefs.contains(key)) {
            schedule(payload.sessionId)
            return true
        }
        val pending = pendingCount()
        require(pending < MAX_PENDING) { "Diagnostic queue is full" }
        check(prefs.edit().putString(key, json).commit()) { "Unable to persist diagnostic payload" }
        schedule(payload.sessionId)
        return true
    }

    @Synchronized
    fun pendingCount(): Int = prefs.all.keys
        .filter { it.startsWith(SESSION_PREFIX) }
        .count { key -> !prefs.contains(RECEIPT_PREFIX + key.removePrefix(SESSION_PREFIX)) }

    /** Pending records whose one-shot POST attempt is already consumed or ambiguous. */
    @Synchronized
    fun heldForReconciliationCount(): Int = prefs.all.keys.count { key ->
        key.startsWith(ATTEMPT_PREFIX) &&
            prefs.contains(SESSION_PREFIX + key.removePrefix(ATTEMPT_PREFIX)) &&
            !prefs.contains(RECEIPT_PREFIX + key.removePrefix(ATTEMPT_PREFIX))
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        check(prefs.edit().putBoolean(KEY_ENABLED, enabled).commit()) { "Unable to persist upload preference" }
        if (enabled) {
            reschedulePending()
        } else {
            WorkManager.getInstance(app).cancelAllWorkByTag(WORK_TAG)
        }
    }

    @Synchronized
    fun reschedulePending() {
        if (!prefs.getBoolean(KEY_ENABLED, false)) return
        prefs.all.keys.filter { key ->
            key.startsWith(SESSION_PREFIX) &&
                !prefs.contains(RECEIPT_PREFIX + key.removePrefix(SESSION_PREFIX))
        }.forEach { key -> schedule(key.removePrefix(SESSION_PREFIX)) }
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    @Synchronized
    internal fun payload(sessionId: String): String? = prefs.getString(SESSION_PREFIX + sessionId, null)

    /**
     * Durable at-most-once gate. It is committed before network I/O. If the process
     * dies or the response is ambiguous, later workers refuse to POST this session.
     * This intentionally favors avoiding duplicate public Issues over automatic recovery.
     */
    @Synchronized
    internal fun beginUploadAttempt(sessionId: String): Boolean {
        if (!prefs.contains(SESSION_PREFIX + sessionId) ||
            prefs.contains(RECEIPT_PREFIX + sessionId) ||
            prefs.contains(ATTEMPT_PREFIX + sessionId)
        ) return false
        return prefs.edit().putBoolean(ATTEMPT_PREFIX + sessionId, true).commit()
    }

    @Synchronized
    internal fun clearUploadAttemptForExplicitRejection(sessionId: String): Boolean =
        prefs.edit().remove(ATTEMPT_PREFIX + sessionId).commit()

    @Synchronized
    internal fun hasUploadAttempt(sessionId: String): Boolean =
        prefs.contains(ATTEMPT_PREFIX + sessionId)

    @Synchronized
    internal fun markUploaded(sessionId: String, issueUrl: String) {
        // Persist receipt first. If cleanup fails or the process dies, the receipt
        // still prevents another POST and pending cleanup can be safely retried.
        check(prefs.edit().putString(RECEIPT_PREFIX + sessionId, issueUrl.take(300)).commit()) {
            "Unable to persist upload receipt"
        }
        check(
            prefs.edit()
                .remove(SESSION_PREFIX + sessionId)
                .remove(ATTEMPT_PREFIX + sessionId)
                .commit()
        ) { "Unable to clean uploaded diagnostic queue item" }
    }

    @Synchronized
    internal fun isUploaded(sessionId: String): Boolean = prefs.contains(RECEIPT_PREFIX + sessionId)

    private fun schedule(sessionId: String) {
        val request = OneTimeWorkRequestBuilder<GitHubDiagnosticUploadWorker>()
            .setInputData(Data.Builder().putString(GitHubDiagnosticUploadWorker.KEY_SESSION_ID, sessionId).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(
            WORK_PREFIX + sessionId,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        private const val PREFS = "github_diagnostic_queue_v1"
        private const val KEY_ENABLED = "explicit_upload_enabled"
        private const val SESSION_PREFIX = "pending_"
        private const val RECEIPT_PREFIX = "uploaded_"
        private const val ATTEMPT_PREFIX = "attempted_"
        private const val MAX_PENDING = 20
        private const val MAX_PAYLOAD_BYTES = 24 * 1024
        private const val WORK_TAG = "github_diagnostic_upload"
        private const val WORK_PREFIX = "github_diagnostic_session_"
    }
}
