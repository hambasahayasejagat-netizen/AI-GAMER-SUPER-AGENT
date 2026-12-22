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
        val pending = prefs.all.keys.count { it.startsWith(SESSION_PREFIX) }
        require(pending < MAX_PENDING) { "Diagnostic queue is full" }
        check(prefs.edit().putString(key, json).commit()) { "Unable to persist diagnostic payload" }
        schedule(payload.sessionId)
        return true
    }

    @Synchronized
    fun pendingCount(): Int = prefs.all.keys.count { it.startsWith(SESSION_PREFIX) }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            reschedulePending()
        } else {
            WorkManager.getInstance(app).cancelAllWorkByTag(WORK_TAG)
        }
    }

    @Synchronized
    fun reschedulePending() {
        if (!prefs.getBoolean(KEY_ENABLED, false)) return
        prefs.all.keys.filter { it.startsWith(SESSION_PREFIX) }
            .forEach { key -> schedule(key.removePrefix(SESSION_PREFIX)) }
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    @Synchronized
    internal fun payload(sessionId: String): String? = prefs.getString(SESSION_PREFIX + sessionId, null)

    @Synchronized
    internal fun markUploaded(sessionId: String, issueUrl: String) {
        check(
            prefs.edit()
                .remove(SESSION_PREFIX + sessionId)
                .putString(RECEIPT_PREFIX + sessionId, issueUrl.take(300))
                .commit()
        ) { "Unable to persist upload receipt" }
    }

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
        private const val MAX_PENDING = 20
        private const val MAX_PAYLOAD_BYTES = 24 * 1024
        private const val WORK_TAG = "github_diagnostic_upload"
        private const val WORK_PREFIX = "github_diagnostic_session_"
    }
}
