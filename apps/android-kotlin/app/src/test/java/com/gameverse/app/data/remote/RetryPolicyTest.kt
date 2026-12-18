package com.gameverse.app.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class RetryPolicyTest {
    /** Policy with recorded sleeps and zero jitter (source = 0.5). */
    private fun policy(
        sleeps: MutableList<Long>,
        jitter: Double = 0.5,
        config: RetryConfig = RetryConfig.DEFAULT,
    ): RetryPolicy =
        RetryPolicy(
            config = config,
            sleeper = RetrySleeper { ms -> sleeps += ms },
            jitterSource = { jitter },
        )

    @Test
    fun `backoff is 1s 2s 4s before the three retries`() {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val result =
            policy(sleeps).execute<String>("GET") {
                attempts++
                if (attempts < 4) {
                    AttemptOutcome.Failure("err$attempts", httpStatus = 503)
                } else {
                    AttemptOutcome.Success("ok")
                }
            }
        assertEquals("ok", result)
        assertEquals(4, attempts)
        assertEquals(listOf(1_000L, 2_000L, 4_000L), sleeps)
    }

    @Test
    fun `retries exhaust after three and return last failure`() {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val result =
            policy(sleeps).execute<String>("GET") {
                attempts++
                AttemptOutcome.Failure("err$attempts", httpStatus = 502)
            }
        assertEquals("err4", result)
        assertEquals(4, attempts)
        assertEquals(listOf(1_000L, 2_000L, 4_000L), sleeps)
    }

    @Test
    fun `jitter scales delay by plus minus twenty percent`() {
        assertEquals(800L, policy(mutableListOf(), jitter = 0.0).delayBeforeRetryMs(1))
        assertEquals(1_000L, policy(mutableListOf(), jitter = 0.5).delayBeforeRetryMs(1))
        assertEquals(1_200L, policy(mutableListOf(), jitter = 1.0).delayBeforeRetryMs(1))
        assertEquals(4_800L, policy(mutableListOf(), jitter = 1.0).delayBeforeRetryMs(3))
    }

    @Test
    fun `only 429 502 503 504 statuses retry`() {
        for (status in listOf(429, 502, 503, 504)) {
            var attempts = 0
            policy(mutableListOf()).execute<String>("GET") {
                attempts++
                if (attempts == 1) {
                    AttemptOutcome.Failure("e", httpStatus = status)
                } else {
                    AttemptOutcome.Success("ok")
                }
            }
            assertEquals("status $status", 2, attempts)
        }
        for (status in listOf(200, 400, 401, 403, 404, 409, 422, 500)) {
            var attempts = 0
            val result =
                policy(mutableListOf()).execute<String>("GET") {
                    attempts++
                    AttemptOutcome.Failure("e", httpStatus = status)
                }
            assertEquals("status $status", 1, attempts)
            assertEquals("e", result)
        }
    }

    @Test
    fun `io and socket timeout failures retry on idempotent methods`() {
        for (error in listOf(IOException("reset"), SocketTimeoutException("slow"))) {
            for (method in listOf("GET", "HEAD", "PUT", "DELETE", "OPTIONS")) {
                var attempts = 0
                val result =
                    policy(mutableListOf()).execute<String>(method) {
                        attempts++
                        if (attempts == 1) {
                            AttemptOutcome.Failure("e", error = error)
                        } else {
                            AttemptOutcome.Success("ok")
                        }
                    }
                assertEquals("$method $error", "ok", result)
                assertEquals(2, attempts)
            }
        }
    }

    @Test
    fun `non-idempotent post and patch are attempted exactly once`() {
        for (method in listOf("POST", "PATCH")) {
            var attempts = 0
            val result =
                policy(mutableListOf()).execute<String>(method) {
                    attempts++
                    AttemptOutcome.Failure("e", error = IOException("lost response"))
                }
            assertEquals(method, 1, attempts)
            assertEquals("e", result)
        }
    }

    @Test
    fun `post marked retrySafe retries`() {
        var attempts = 0
        val result =
            policy(mutableListOf()).execute<String>("POST", retrySafe = true) {
                attempts++
                if (attempts < 3) {
                    AttemptOutcome.Failure("e", httpStatus = 504)
                } else {
                    AttemptOutcome.Success("ok")
                }
            }
        assertEquals("ok", result)
        assertEquals(3, attempts)
    }

    @Test
    fun `retry-after larger than backoff wins and is capped`() {
        val p = policy(mutableListOf())
        assertEquals(5_000L, p.delayBeforeRetryMs(1, retryAfterMs = 5_000L))
        assertEquals(1_000L, p.delayBeforeRetryMs(1, retryAfterMs = 10L))
        assertEquals(30_000L, p.delayBeforeRetryMs(1, retryAfterMs = 999_000L))
    }

    @Test
    fun `retry-after header parsing`() {
        assertEquals(3_000L, RetryPolicy.parseRetryAfterMs("3"))
        assertEquals(0L, RetryPolicy.parseRetryAfterMs("0"))
        assertEquals(null, RetryPolicy.parseRetryAfterMs(null))
        assertEquals(null, RetryPolicy.parseRetryAfterMs(""))
        assertEquals(null, RetryPolicy.parseRetryAfterMs("-5"))
        // HTTP-date form is ignored, never guessed.
        assertEquals(null, RetryPolicy.parseRetryAfterMs("Wed, 21 Oct 2015 07:28:00 GMT"))
    }

    @Test
    fun `interrupted sleep stops retrying and restores interrupt flag`() {
        var attempts = 0
        val p =
            RetryPolicy(
                sleeper = RetrySleeper { throw InterruptedException() },
                jitterSource = { 0.5 },
            )
        val result =
            p.execute<String>("GET") {
                attempts++
                AttemptOutcome.Failure("e", httpStatus = 503)
            }
        assertEquals("e", result)
        assertEquals(1, attempts)
        assertTrue(Thread.currentThread().isInterrupted)
        Thread.interrupted() // clear for other tests
    }

    @Test
    fun `executeThrowing retries io then succeeds`() {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val result =
            policy(sleeps).executeThrowing("GET") {
                attempts++
                if (attempts < 3) throw SocketTimeoutException("slow")
                "ok"
            }
        assertEquals("ok", result)
        assertEquals(listOf(1_000L, 2_000L), sleeps)
    }

    @Test
    fun `executeThrowing rethrows after exhaustion and never retries post`() {
        var getAttempts = 0
        try {
            policy(mutableListOf()).executeThrowing<String>("GET") {
                getAttempts++
                throw IOException("down")
            }
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("down", e.message)
        }
        assertEquals(4, getAttempts)

        var postAttempts = 0
        try {
            policy(mutableListOf()).executeThrowing<String>("POST") {
                postAttempts++
                throw IOException("down")
            }
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(1, postAttempts)
    }

    @Test
    fun `executeThrowing does not retry non-io exceptions`() {
        var attempts = 0
        try {
            policy(mutableListOf()).executeThrowing<String>("GET") {
                attempts++
                throw IllegalStateException("bug")
            }
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            // expected
        }
        assertEquals(1, attempts)
    }

    @Test
    fun `suspend variant retries with same gate`() =
        runBlocking {
            val fast =
                RetryPolicy(
                    config = RetryConfig(initialDelayMs = 1L, jitterFraction = 0.0),
                )
            var attempts = 0
            val result =
                fast.executeSuspend<String>("GET") {
                    attempts++
                    if (attempts == 1) {
                        AttemptOutcome.Failure("e", httpStatus = 429)
                    } else {
                        AttemptOutcome.Success("ok")
                    }
                }
            assertEquals("ok", result)
            assertEquals(2, attempts)

            var postAttempts = 0
            val postResult =
                fast.executeSuspend<String>("POST") {
                    postAttempts++
                    AttemptOutcome.Failure("e", httpStatus = 429)
                }
            assertEquals("e", postResult)
            assertEquals(1, postAttempts)
        }

    @Test
    fun `retry allowed classification`() {
        val p = policy(mutableListOf())
        assertTrue(p.isRetryAllowed("get", retrySafe = false))
        assertTrue(p.isRetryAllowed("DELETE", retrySafe = false))
        assertFalse(p.isRetryAllowed("POST", retrySafe = false))
        assertTrue(p.isRetryAllowed("POST", retrySafe = true))
        assertTrue(p.isRetryableError(SocketTimeoutException()))
        assertTrue(p.isRetryableError(IOException()))
        assertFalse(p.isRetryableError(IllegalStateException()))
        assertFalse(p.isRetryableError(null))
    }
}
