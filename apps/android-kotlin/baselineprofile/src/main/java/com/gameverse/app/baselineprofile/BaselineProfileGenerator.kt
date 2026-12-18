package com.gameverse.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the Baseline Profile merged into the release APK
 * (installed at first launch by profileinstaller in :app).
 *
 * Run on a connected API 33+ device (or rooted API 28+):
 *   gradle :app:generateReleaseBaselineProfile
 *
 * Covers cold start plus the critical journeys (all 5 tabs, Home and
 * Discover scrolling, Game Details) — see [criticalUserJourney].
 * includeInStartupProfile marks the cold-start portion as the startup
 * profile so first-frame code is compiled ahead of the rest.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() {
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
            criticalUserJourney()
        }
    }
}
