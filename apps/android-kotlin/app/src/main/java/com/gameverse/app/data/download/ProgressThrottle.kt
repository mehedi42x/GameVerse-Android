package com.gameverse.app.data.download

/**
 * Throttles [DownloadProgress] callbacks so a 64 KiB-chunk download
 * loop does not recompose UI / churn state on every chunk.
 *
 * Emission rules:
 *  - the first progress value is emitted immediately (UI leaves 0%);
 *  - afterwards a value is emitted when at least [minIntervalMs] has
 *    elapsed since the last emission OR the fraction advanced by at
 *    least [minFractionDelta] (whichever comes first — fast links
 *    still move smoothly, slow links still update on a timer);
 *  - the final value (`bytesDownloaded >= totalBytes > 0`) is always
 *    emitted, exactly once per distinct final value;
 *  - regressions (a restarted download reporting fewer bytes than
 *    already shown for the same total) are dropped, so the bar never
 *    jumps backwards within one download; call [reset] when a new
 *    download of the same game starts from zero on purpose.
 *
 * Thread-safe; the clock is injectable for unit tests. Integration
 * hook: wrap any existing `onProgress` with
 * `ProgressThrottle(sink = onProgress)` — [DeltaPatcher] already does
 * this internally; `HttpGameDownloadManager` can adopt it the same way
 * without changing its interface.
 */
class ProgressThrottle(
    private val minIntervalMs: Long = 100L,
    private val minFractionDelta: Double = 0.01,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val sink: (DownloadProgress) -> Unit,
) : (DownloadProgress) -> Unit {
    private var lastEmitted: DownloadProgress? = null
    private var lastEmittedAtMs: Long = 0L
    private var pending: DownloadProgress? = null

    init {
        require(minIntervalMs >= 0) { "minIntervalMs must be >= 0" }
        require(minFractionDelta >= 0.0) { "minFractionDelta must be >= 0" }
    }

    @Synchronized
    override fun invoke(progress: DownloadProgress) {
        val last = lastEmitted
        if (last != null &&
            progress.gameId == last.gameId &&
            progress.totalBytes == last.totalBytes &&
            progress.bytesDownloaded < last.bytesDownloaded
        ) {
            return // regression within one download; never go backwards
        }
        val isFinal =
            progress.totalBytes > 0 &&
                progress.bytesDownloaded >= progress.totalBytes
        if (isFinal && progress == last) return
        val now = clockMs()
        val due =
            when {
                last == null -> true
                isFinal -> true
                progress.gameId != last.gameId -> true
                now - lastEmittedAtMs >= minIntervalMs -> true
                progress.fraction - last.fraction >= minFractionDelta -> true
                else -> false
            }
        if (due) {
            lastEmitted = progress
            lastEmittedAtMs = now
            pending = null
            sink(progress)
        } else {
            pending = progress
        }
    }

    /** Emit the most recent suppressed value, if any (e.g. on pause). */
    @Synchronized
    fun flush() {
        val value = pending ?: return
        pending = null
        lastEmitted = value
        lastEmittedAtMs = clockMs()
        sink(value)
    }

    /** Forget all state; the next value is emitted immediately. */
    @Synchronized
    fun reset() {
        lastEmitted = null
        pending = null
        lastEmittedAtMs = 0L
    }
}
