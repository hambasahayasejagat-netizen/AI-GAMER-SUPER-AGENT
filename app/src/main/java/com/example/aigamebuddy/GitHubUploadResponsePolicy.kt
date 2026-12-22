package com.example.aigamebuddy

/**
 * Classifies GitHub Issues API responses without performing network or credential work.
 * A successful creation is accepted only when GitHub returns HTTP 201 and a valid
 * issue number plus a URL belonging to the one configured repository.
 *
 * Automatic retries are limited to explicit rate-limit rejections. Network failures,
 * timeouts, and server errors are ambiguous: GitHub may have created the Issue even
 * when the client did not receive a usable response.
 */
internal object GitHubUploadResponsePolicy {
    private const val ISSUE_URL_PREFIX =
        "https://github.com/hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT/issues/"

    fun isCreated(statusCode: Int, issueNumber: Int, htmlUrl: String): Boolean {
        if (statusCode != 201 || issueNumber <= 0 || !htmlUrl.startsWith(ISSUE_URL_PREFIX)) {
            return false
        }
        val suffix = htmlUrl.removePrefix(ISSUE_URL_PREFIX)
        return suffix.isNotEmpty() && suffix.all(Char::isDigit)
    }

    fun shouldRetry(statusCode: Int, rateLimitRemaining: String?, retryAfter: String?): Boolean =
        statusCode == 429 ||
            (statusCode == 403 && (rateLimitRemaining == "0" || retryAfter != null))
}
