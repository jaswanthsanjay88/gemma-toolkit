package com.gemmatoolkit.core.cloud

import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class CloudErrorTest {

    @Test
    fun classifiesInvalidKeyErrors() {
        assertTrue(GemmaCloudClient.classifyHttpError(401, "") is CloudError.InvalidKey)
        assertTrue(GemmaCloudClient.classifyHttpError(403, "") is CloudError.InvalidKey)
        assertTrue(
            GemmaCloudClient.classifyHttpError(400, """{"error":{"message":"API key not valid"}}""") is CloudError.InvalidKey
        )
    }

    @Test
    fun classifiesRateLimitErrors() {
        assertTrue(GemmaCloudClient.classifyHttpError(429, "") is CloudError.RateLimited)
        assertTrue(
            GemmaCloudClient.classifyHttpError(403, "RESOURCE_EXHAUSTED quota exceeded") is CloudError.RateLimited
        )
    }

    @Test
    fun classifiesNetworkErrorsAsNoInternet() {
        assertTrue(GemmaCloudClient.classifyThrowable(UnknownHostException("no host")) is CloudError.NoInternet)
        assertTrue(GemmaCloudClient.classifyThrowable(SocketTimeoutException("timeout")) is CloudError.NoInternet)
    }
}
