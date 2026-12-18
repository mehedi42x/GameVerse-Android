package com.gameverse.app.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold-start Macrobenchmarks for com.gameverse.app.kotlin, comparing
 * compilation states so the Baseline Profile's effect is measurable:
 * no compilation vs. the shipped profile vs. full AOT.
 *
 * Run on a physical device (results on an emulator are not
 * representative):
 *   gradle :baselineprofile:connectedNonMinifiedReleaseAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupNoCompilation() = startup(CompilationMode.None())

    @Test
    fun startupBaselineProfile() =
        startup(
            CompilationMode.Partial(BaselineProfileMode.UseIfAvailable),
        )

    @Test
    fun startupFullCompilation() = startup(CompilationMode.Full())

    /**
     * Frame timing over the critical journeys (5 tabs, Home/Discover
     * scroll, Game Details) with the shipped profile applied — the
     * jank counterpart to the cold-start numbers above.
     */
    @Test
    fun criticalJourneyFrameTiming() {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode =
                CompilationMode.Partial(
                    BaselineProfileMode.UseIfAvailable,
                ),
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait()
            criticalUserJourney()
        }
    }

    private fun startup(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait()
            device.waitForIdle()
        }
    }
}
