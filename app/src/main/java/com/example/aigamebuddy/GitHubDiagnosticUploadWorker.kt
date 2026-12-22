package com.example.aigamebuddy

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Uploads only an already-sanitized queued payload to the fixed repository endpoint.
 * The token is never placed in WorkManager input, logs, or issue content.
 */
internal class GitHubDiagnosticUploadWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {
    override fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val queue = GitHubDiagnosticQueue(applicationContext)
        if (!queue.isEnabled()) return Result.failure()
        val payload = queue.payload(sessionId) ?: return Result.success()
        val token = try {
            GitHubTokenStore(applicationContext).read()
        } catch (_: Exception) {
            return Result.failure()
        } ?: return Result.failure()

        val json = JSONObject()
            .put("title", "AI Gamer passive diagnostic - $sessionId")
            .put("body", payload)
            .toString()
        val request = Request.Builder()
            .url(ISSUE_ENDPOINT)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .post(json.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        val issueUrl = JSONObject(response.body?.string().orEmpty()).optString("html_url")
                        if (issueUrl.startsWith("https://github.com/$OWNER/$REPOSITORY/issues/")) {
                            queue.markUploaded(sessionId, issueUrl)
                            Result.success()
                        } else {
                            Result.retry()
                        }
                    }
                    response.code == 408 || response.code == 429 || response.code >= 500 ||
                        (response.code == 403 && (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null)) -> Result.retry()
                    else -> Result.failure()
                }
            }
        } catch (_: IOException) {
            Result.retry()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
        private const val OWNER = "hambasahayasejagat-netizen"
        private const val REPOSITORY = "AI-GAMER-SUPER-AGENT"
        private const val ISSUE_ENDPOINT = "https://api.github.com/repos/$OWNER/$REPOSITORY/issues"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
