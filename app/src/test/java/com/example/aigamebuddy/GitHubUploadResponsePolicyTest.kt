package com.example.aigamebuddy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUploadResponsePolicyTest {
    private val validUrl =
        "https://github.com/hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT/issues/123"

    @Test fun acceptsOnlyCreatedIssueWithValidNumberAndRepositoryUrl() {
        assertTrue(GitHubUploadResponsePolicy.isCreated(201, 123, validUrl))
        assertFalse(GitHubUploadResponsePolicy.isCreated(200, 123, validUrl))
        assertFalse(GitHubUploadResponsePolicy.isCreated(201, 0, validUrl))
        assertFalse(GitHubUploadResponsePolicy.isCreated(201, 123, "https://evil.example/issues/123"))
        assertFalse(GitHubUploadResponsePolicy.isCreated(201, 123, validUrl + "/extra"))
        assertFalse(GitHubUploadResponsePolicy.isCreated(201, 123, validUrl + "x"))
    }

    @Test fun retriesOnlyExplicitRateLimitRejections() {
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(429, null, "30"))
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(429, null, null))
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(403, "0", null))
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(403, null, "30"))
        listOf(400, 401, 403, 404, 408, 422, 500, 502, 503).forEach {
            assertFalse("Must not automatically retry ambiguous/rejected HTTP $it",
                GitHubUploadResponsePolicy.shouldRetry(it, "10", null))
        }
    }
}
