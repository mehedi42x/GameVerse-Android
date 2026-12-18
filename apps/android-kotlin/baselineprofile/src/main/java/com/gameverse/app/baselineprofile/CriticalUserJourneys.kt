package com.gameverse.app.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/**
 * applicationId of the app under test (app/build.gradle.kts). The
 * Kotlin package is com.gameverse.app, but the installed package —
 * what Macrobenchmark launches — is this.
 */
const val TARGET_PACKAGE = "com.gameverse.app.kotlin"

private const val WAIT_MS = 10_000L
private const val CATALOG_WAIT_MS = 5_000L

/**
 * The journeys worth AOT-compiling: cold start lands on Welcome (or
 * straight in the shell when a session is stored), then every tab,
 * scrolling the two catalog surfaces (Home, Discover) and opening a
 * Game Details page.
 *
 * Everything is best-effort after launch: on a fresh install with no
 * network the catalog can be empty, and profile generation must still
 * succeed with the shell journeys it could run rather than fail.
 */
fun MacrobenchmarkScope.criticalUserJourney() {
    device.waitForIdle()
    enterShellIfNeeded()
    if (!hasTab("Home")) return

    // Home is the landing tab: scroll its catalog down and back up.
    clickTab("Home")
    scrollDown()
    scrollDown()
    scrollUp()
    scrollUp()

    // Discover: scroll the catalog, return to the top, then open the
    // first game card into Game Details and scroll that page.
    clickTab("Discover")
    scrollDown()
    scrollDown()
    scrollUp()
    scrollUp()
    openFirstGameDetails()

    // Remaining tabs, then back Home so each iteration ends where the
    // next cold start begins.
    clickTab("Games")
    scrollDown()
    clickTab("Friends")
    clickTab("Profile")
    scrollDown()
    clickTab("Home")
    device.waitForIdle()
}

/**
 * Signed-out cold start shows Welcome -> "Play as guest" enters the
 * shell without an account. Signed-in (or already-entered) starts go
 * straight to the shell and this is a no-op.
 */
private fun MacrobenchmarkScope.enterShellIfNeeded() {
    if (hasTab("Home")) return
    val guest = device.wait(Until.findObject(By.text("Play as guest")), WAIT_MS)
    guest?.click()
    device.wait(Until.hasObject(By.desc("Home")), WAIT_MS)
    device.waitForIdle()
}

private fun MacrobenchmarkScope.hasTab(label: String): Boolean = device.hasObject(By.desc(label))

/**
 * Bottom-nav items expose their label as contentDescription (and as
 * visible text); the description is unique, the text is not (screen
 * headings reuse words like "Profile"), so prefer the description.
 */
private fun MacrobenchmarkScope.clickTab(label: String) {
    val tab =
        device.wait(Until.findObject(By.desc(label)), WAIT_MS)
            ?: device.findObject(By.text(label))
    tab?.click()
    device.waitForIdle()
}

/**
 * Open the first visible game card. Cards have no testTag/description,
 * so anchor on the "by <developer>" line every card renders; tapping
 * it lands inside the card's clickable area but clear of its
 * Install/Play button (which must never be triggered here). If the
 * catalog is empty/offline this step is skipped, not failed.
 */
private fun MacrobenchmarkScope.openFirstGameDetails() {
    val byLine =
        device.wait(
            Until.findObject(By.textStartsWith("by ")),
            CATALOG_WAIT_MS,
        ) ?: return
    byLine.click()
    val back =
        device.wait(Until.findObject(By.desc("Back")), WAIT_MS)
            ?: return
    device.waitForIdle()
    scrollDown()
    scrollDown()
    scrollUp()
    back.click()
    device.waitForIdle()
}

private fun MacrobenchmarkScope.scrollDown() = device.swipeContent(up = true)

private fun MacrobenchmarkScope.scrollUp() = device.swipeContent(up = false)

/**
 * Centre-screen swipe that stays clear of the bottom nav. Works for
 * every LazyColumn surface (Home, Discover, Games, Profile, Details)
 * without depending on a scrollable node's semantics.
 */
private fun UiDevice.swipeContent(up: Boolean) {
    val x = displayWidth / 2
    val fromY = (displayHeight * if (up) 0.72 else 0.38).toInt()
    val toY = (displayHeight * if (up) 0.38 else 0.72).toInt()
    swipe(x, fromY, x, toY, 12)
    waitForIdle()
}
