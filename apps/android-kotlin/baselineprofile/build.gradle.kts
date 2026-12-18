// Baseline Profile producer + Macrobenchmark module for :app.
//
// This is an android.test (self-instrumenting) module: it is never
// shipped to players. It drives the installed :app APK
// (applicationId com.gameverse.app.kotlin) from a connected device:
//
//   gradle :app:generateReleaseBaselineProfile   (device required)
//   gradle :baselineprofile:connectedNonMinifiedReleaseAndroidTest
//
// Versions are pinned to the set compatible with the app module:
// AGP 8.7.3, Kotlin 2.0.21, compileSdk 35 (benchmark/baselineprofile
// 1.3.3, profileinstaller 1.4.1 in :app, UiAutomator 2.3.0).
plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
    id("androidx.baselineprofile")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

android {
    namespace = "com.gameverse.app.baselineprofile"
    compileSdk = 35

    defaultConfig {
        // Baseline Profile generation needs API 28+ (API 33+ on an
        // unrooted device); Macrobenchmark itself needs API 23+.
        minSdk = 28
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // Benchmarks/profile generation run against the app's
        // non-minified release variant so profiles map to real code
        // paths and startup is measured without R8 noise; the
        // generated profile is then merged into the minified release.
        maybeCreate("nonMinifiedRelease").apply {
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // The module under test.
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

baselineProfile {
    // Only generate when a device is explicitly connected for it;
    // ordinary assemble/CI builds must not require a device.
    useConnectedDevices = true
}

ktlint {
    android = true
    ignoreFailures = false
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    ignoreFailures = false
    parallel = true
    config.setFrom(rootProject.file("detekt.yml"))
    source.setFrom(file("src/main/java"))
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test.espresso:espresso-core:3.6.1")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.3.3")
}
