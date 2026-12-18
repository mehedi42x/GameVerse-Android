// Native Kotlin/Compose app — the only Android version in this repo
// (old Capacitor app removed 2026-12-18).
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    // Baseline Profile / Macrobenchmark (benchmark 1.3.3 pairs with
    // AGP 8.7.3 + Kotlin 2.0.21; profileinstaller 1.4.1 in :app).
    id("com.android.test") version "8.7.3" apply false
    id("androidx.baselineprofile") version "1.3.3" apply false
    // Static analysis, run in CI (.github/workflows/kotlin.yml).
    id("org.jlleitschuh.gradle.ktlint") version "12.1.1" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.7" apply false
}
