package com.gameverse.app.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.random.Random

/**
 * Weak-network retry helper for the blocking [GameVerseApi] transport and
 * for Range-resumable downloads.
 *
 * Policy (fixed by product decision, not per-call improvisation):
 *  - At most [RetryConfig.maxRetries] retries (default 3), i.e. up to
 *    4 attempts in total including the first one.
 *  - Backoff before retry 1 / 2 / 3 is 1 s / 2 s / 4 s, each scaled by
 *    uniform jitter of ±[RetryConfig.jitterFraction] (default ±20%) so a
 *    fleet of phones on a flaky link does not retry in lockstep.
 *  - Retryable failures only: [IOException] (which includes
 *    [SocketTimeoutException]) and HTTP 429 / 502 / 503 / 504.
 *    Every other HTTP status (400/401/403/404/409/422/500/…) is final:
 *    retrying cannot change the server's answer.
 *  - Idempotency gate: GET / HEAD / PUT / DELETE / OPTIONS are retried
 *    automatically. POST / PATCH are retried ONLY when the caller marks
 *    the call `retrySafe = true`, meaning repeating it has the same
 *    intended end-state and creates nothing twice (e.g. "mark read",
 *    heartbeat, logout). A non-idempotent POST that fails with an
 *    IOException may already have been processed by the server, so it
 *    is attempted exactly once.
 *  - A server `Retry-After` (seconds) larger than the computed backoff
 *    wins, capped at [RetryConfig.maxRetryAfterMs] so a hostile or
 *    broken header cannot park the caller forever.
 *
 * Pure JVM apart from the suspend variant's [delay]; the sleeper and the
 * jitter source are injectable so unit tests assert exact timing without
 * sleeping. Blocking entry points must be called off the main thread
 * (the existing API contract is already "blocking, Dispatchers.IO").
 */
data class RetryConfig(
    /** Retries after the first attempt. 3 => delays 1 s, 2 s, 4 s. */
    val maxRetries: Int = 3,
    /** Delay before the first retry; doubles per retry. */
    val initialDelayMs: Long = 1_000L,
    /** Jitter amplitude as a fraction of the nominal delay, 0.0..1.0. */
    val jitterFraction: Double = 0.2,
    /** Upper bound honoured for a server Retry-After hint. */
    val maxRetryAfterMs: Long = 30_000L,
) {
    init {
        require(maxRetries >= 0) { "maxRetries must be >= 0" }
        require(initialDelayMs >= 0) { "initialDelayMs must be >= 0" }
        require(jitterFraction in 0.0..1.0) { "jitterFraction must be in 0.0..1.0" }
        require(maxRetryAfterMs >= 0) { "maxRetryAfterMs must be >= 0" }
    }

    companion object {
        val DEFAULT = RetryConfig()
        val RETRYABLE_HTTP_STATUSES: Set<Int> = setOf(429, 502, 503, 504)
        val IDEMPOTENT_METHODS: Set<String> =
            setOf("GET", "HEAD", "PUT", "DELETE", "OPTIONS")
    }
}

/** Outcome of one attempt, as classified by the caller. */
sealed interface AttemptOutcome<out T> {
    data class Success<T>(val value: T) : AttemptOutcome<T>

    /**
     * A failed attempt. [value] is what the caller wants back if no
     * (further) retry happens (e.g. an `ApiResult.Err`); [httpStatus]
     * and/or [error] drive the retry decision. At most one of the two
     * is normally set.
     */
    data class Failure<T>(
        val value: T,
        val httpStatus: Int? = null,
        val error: Throwable? = null,
        val retryAfterMs: Long? = null,
    ) : AttemptOutcome<T>
}

/** How the blocking variant waits between attempts; faked in tests. */
fun interface RetrySleeper {
    /** May throw [InterruptedException]; the policy then stops retrying. */
    fun sleep(ms: Long)
}

class RetryPolicy(
    val config: RetryConfig = RetryConfig.DEFAULT,
    private val sleeper: RetrySleeper = RetrySleeper { ms -> Thread.sleep(ms) },
    /** Uniform in [0, 1). 0.5 => zero jitter. Faked in tests. */
    private val jitterSource: () -> Double = { Random.nextDouble() },
) {
    /** True when [method] may be repeated, or the caller marked it safe. */
    fun isRetryAllowed(
        method: String,
        retrySafe: Boolean
    ): Boolean = retrySafe || method.uppercase() in RetryConfig.IDEMPOTENT_METHODS

    fun isRetryableStatus(httpStatus: Int?): Boolean = httpStatus != null && httpStatus in RetryConfig.RETRYABLE_HTTP_STATUSES

    /** [SocketTimeoutException] is an [IOException]; named for clarity. */
    fun isRetryableError(error: Throwable?): Boolean = error is SocketTimeoutException || error is IOException

    /**
     * Nominal delay before retry [retryIndex] (1-based: 1 => 1 s,
     * 2 => 2 s, 3 => 4 s with the default config), jitter applied,
     * then raised to a capped [retryAfterMs] when the server asked
     * for a longer wait.
     */
    fun delayBeforeRetryMs(
        retryIndex: Int,
        retryAfterMs: Long? = null
    ): Long {
        require(retryIndex >= 1) { "retryIndex is 1-based" }
        // initialDelayMs * 2^(retryIndex-1), shift capped so a large
        // maxRetries can never overflow into a negative sleep.
        val shift = (retryIndex - 1).coerceAtMost(30)
        val nominal = config.initialDelayMs shl shift
        val unit = jitterSource().coerceIn(0.0, 1.0) // 0.5 => no jitter
        val jittered = nominal * (1.0 + (unit * 2.0 - 1.0) * config.jitterFraction)
        val backoff = jittered.toLong().coerceAtLeast(0L)
        val serverAsk = retryAfterMs?.coerceIn(0L, config.maxRetryAfterMs) ?: 0L
        return maxOf(backoff, serverAsk)
    }

    /**
     * Run [block] (attempt numbers are 1-based) until it succeeds, the
     * failure is not retryable, retries are exhausted, or the waiting
     * thread is interrupted. Returns the success value, or the last
     * failure's value. Exceptions thrown by [block] itself propagate —
     * classify expected failures as [AttemptOutcome.Failure] instead.
     */
    fun <T> execute(
        method: String,
        retrySafe: Boolean = false,
        block: (attempt: Int) -> AttemptOutcome<T>,
    ): T {
        var attempt = 0
        while (true) {
            attempt++
            when (val outcome = block(attempt)) {
                is AttemptOutcome.Success -> return outcome.value
                is AttemptOutcome.Failure -> {
                    val retryIndex = attempt // next try is retry #attempt
                    if (!shouldRetry(method, retrySafe, outcome, retryIndex)) {
                        return outcome.value
                    }
                    try {
                        sleeper.sleep(delayBeforeRetryMs(retryIndex, outcome.retryAfterMs))
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return outcome.value
                    }
                }
            }
        }
    }

    /**
     * Convenience for call sites that signal failure by throwing:
     * retries [IOException] / [SocketTimeoutException] under the same
     * idempotency gate, rethrows anything else immediately, and
     * rethrows the last IOException once retries are exhausted.
     * HTTP-status retry needs [execute] (a status is not an exception
     * in this codebase).
     */
    fun <T> executeThrowing(
        method: String,
        retrySafe: Boolean = false,
        block: (attempt: Int) -> T,
    ): T {
        var attempt = 0
        while (true) {
            attempt++
            try {
                return block(attempt)
            } catch (e: IOException) {
                if (!isRetryAllowed(method, retrySafe) || attempt > config.maxRetries) {
                    throw e
                }
                try {
                    sleeper.sleep(delayBeforeRetryMs(attempt))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        }
    }

    /** Suspend twin of [execute]; waits with [delay], honours cancellation. */
    suspend fun <T> executeSuspend(
        method: String,
        retrySafe: Boolean = false,
        block: suspend (attempt: Int) -> AttemptOutcome<T>,
    ): T {
        var attempt = 0
        while (true) {
            attempt++
            when (val outcome = block(attempt)) {
                is AttemptOutcome.Success -> return outcome.value
                is AttemptOutcome.Failure -> {
                    if (!shouldRetry(method, retrySafe, outcome, attempt)) {
                        return outcome.value
                    }
                    try {
                        delay(delayBeforeRetryMs(attempt, outcome.retryAfterMs))
                    } catch (e: CancellationException) {
                        throw e
                    }
                }
            }
        }
    }

    private fun <T> shouldRetry(
        method: String,
        retrySafe: Boolean,
        failure: AttemptOutcome.Failure<T>,
        retryIndex: Int,
    ): Boolean =
        retryIndex <= config.maxRetries &&
            isRetryAllowed(method, retrySafe) &&
            (isRetryableStatus(failure.httpStatus) || isRetryableError(failure.error))

    companion object {
        /**
         * Parse a `Retry-After` header. Only the delta-seconds form is
         * honoured (the HTTP-date form is ignored rather than guessed);
         * returns null when absent/unparseable/negative.
         */
        fun parseRetryAfterMs(header: String?): Long? {
            val seconds = header?.trim()?.toLongOrNull() ?: return null
            if (seconds < 0) return null
            // Cap before multiplying so a huge value cannot overflow.
            return seconds.coerceAtMost(3_600L) * 1_000L
        }
    }
}
