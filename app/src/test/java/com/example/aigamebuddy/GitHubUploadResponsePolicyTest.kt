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

    @Test fun retriesOnlyTransientAndRateLimitedResponses() {
        listOf(408, 429, 500, 502, 503).forEach {
            assertTrue("Expected retry for HTTP $it", GitHubUploadResponsePolicy.shouldRetry(it, null, null))
        }
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(403, "0", null))
        assertTrue(GitHubUploadResponsePolicy.shouldRetry(403, null, "30"))
        assertFalse(GitHubUploadResponsePolicy.shouldRetry(400, null, null))
        assertFalse(GitHubUploadResponsePolicy.shouldRetry(401, null, null))
        assertFalse(GitHubUploadResponsePolicy.shouldRetry(403, "10", null))
        assertFalse(GitHubUploadResponsePolicy.shouldRetry(404, null, null))
        assertFalse(GitHubUploadResponsePolicy.shouldRetry(422, null, null))
    }
}
