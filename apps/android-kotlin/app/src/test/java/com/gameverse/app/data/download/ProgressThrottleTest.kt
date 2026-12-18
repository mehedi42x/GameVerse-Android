package com.gameverse.app.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressThrottleTest {
    @Test
    fun `first immediate then interval or fraction gates emission`() {
        var now = 0L
        val emitted = mutableListOf<DownloadProgress>()
        val throttle =
            ProgressThrottle(
                minIntervalMs = 100L,
                minFractionDelta = 0.01,
                clockMs = { now },
                sink = { emitted += it },
            )
        throttle(DownloadProgress("g", 0L, 10_000L)) // first: immediate
        throttle(DownloadProgress("g", 50L, 10_000L)) // 0.5% and 0 ms: suppressed
        throttle(DownloadProgress("g", 90L, 10_000L)) // still <1%: suppressed
        assertEquals(1, emitted.size)

        throttle(DownloadProgress("g", 150L, 10_000L)) // 1.5% advance: emitted
        assertEquals(2, emitted.size)
        assertEquals(150L, emitted.last().bytesDownloaded)

        throttle(DownloadProgress("g", 160L, 10_000L)) // suppressed again
        now = 100L
        throttle(DownloadProgress("g", 170L, 10_000L)) // interval elapsed: emitted
        assertEquals(3, emitted.size)
        assertEquals(170L, emitted.last().bytesDownloaded)
    }

    @Test
    fun `final value always emitted exactly once`() {
        var now = 0L
        val emitted = mutableListOf<DownloadProgress>()
        val throttle =
            ProgressThrottle(
                clockMs = { now },
                sink = { emitted += it },
            )
        throttle(DownloadProgress("g", 9_990L, 10_000L))
        throttle(DownloadProgress("g", 10_000L, 10_000L)) // final, no wait
        throttle(DownloadProgress("g", 10_000L, 10_000L)) // duplicate final dropped
        assertEquals(2, emitted.size)
        assertEquals(1f, emitted.last().fraction)
    }

    @Test
    fun `regressions within one download are dropped`() {
        val emitted = mutableListOf<DownloadProgress>()
        val throttle =
            ProgressThrottle(
                minIntervalMs = 0L,
                clockMs = { 0L },
                sink = { emitted += it },
            )
        throttle(DownloadProgress("g", 5_000L, 10_000L))
        throttle(DownloadProgress("g", 100L, 10_000L)) // restarted slice: dropped
        throttle(DownloadProgress("g", 6_000L, 10_000L))
        assertEquals(listOf(5_000L, 6_000L), emitted.map { it.bytesDownloaded })
    }

    @Test
    fun `flush emits pending and reset re-arms`() {
        var now = 0L
        val emitted = mutableListOf<DownloadProgress>()
        val throttle =
            ProgressThrottle(
                clockMs = { now },
                sink = { emitted += it },
            )
        throttle(DownloadProgress("g", 0L, 10_000L))
        throttle(DownloadProgress("g", 10L, 10_000L)) // pending
        throttle.flush()
        assertEquals(2, emitted.size)
        assertEquals(10L, emitted.last().bytesDownloaded)

        throttle.reset()
        throttle(DownloadProgress("g", 0L, 10_000L)) // first again: immediate
        assertEquals(3, emitted.size)
    }
}
