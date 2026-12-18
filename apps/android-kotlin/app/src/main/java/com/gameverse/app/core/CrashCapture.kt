package com.gameverse.app.core

import android.content.Context
import com.gameverse.app.nativebridge.NativeRuntime
import java.io.File

/**
 * In-app crash/error capture so a launch failure shows its reason
 * instead of the app silently closing.
 *
 * Two channels, one file (filesDir/last_crash.txt):
 *  - Java/Kotlin uncaught exceptions: the handler below writes the
 *    exception + stack, then delegates to the previous handler (the
 *    process still dies, but the next launch shows why).
 *  - Native crashes: native breadcrumbs record the last launch
 *    stage into the same file and a signal handler appends
 *    "CRASH: native signal N at stage: ..." (crash_capture.hpp).
 * MainActivity reads the file on launch: a CRASH/Java entry is shown
 * in a dialog and cleared; a lone stage line (clean exit) is dropped.
 *
 * The uncaught-exception handler must never call into native code:
 * the crashing thread may already hold the native host mutex, so a
 * JNI status call from the handler could deadlock and lose the
 * crash record entirely. Instead [refreshSnapshot] samples the
 * native status strings during normal operation (install + the
 * GameActivity status tick) into volatile fields, and the handler
 * only reads those cached values — no JNI, no locks.
 */
object CrashCapture {
    @Volatile
    private var installed = false

    /** Last sampled native status; read lock-free by the handler. */
    @Volatile
    private var cachedRendererStatus: String = "native: not sampled yet"

    @Volatile
    private var cachedSessionStatus: String = "session: not sampled yet"

    fun file(context: Context): File = File(context.filesDir, "last_crash.txt")

    /**
     * Sample native renderer/session status into the cache the
     * crash handler reads. Call periodically from normal (non-crash)
     * code; cheap string reads, safe from any thread.
     */
    fun refreshSnapshot() {
        runCatching { cachedRendererStatus = NativeRuntime.rendererStatus() }
        runCatching { cachedSessionStatus = NativeRuntime.sessionStatus() }
    }

    fun install(context: Context) {
        // Native side first: arm breadcrumbs + signal handler even if
        // the Java handler was already installed by another activity.
        NativeRuntime.setCrashLogPath(file(context).absolutePath)
        refreshSnapshot()
        synchronized(this) {
            if (installed) return
            installed = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            val appContext = context.applicationContext
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    file(appContext).writeText(
                        buildString {
                            appendLine("CRASH: Java exception on thread ${thread.name}")
                            appendLine(error.toString())
                            appendLine(error.stackTraceToString())
                            // Cached snapshots only — never JNI here
                            // (deadlock risk, see class doc).
                            appendLine("native: $cachedRendererStatus")
                            appendLine("session: $cachedSessionStatus")
                        },
                    )
                } catch (e: Exception) {
                    // Recording must never mask the original crash.
                }
                previous?.uncaughtException(thread, error)
            }
        }
    }

    /**
     * Returns the recorded crash reason to show the user, or null
     * when the file only holds a clean-exit stage line. Clears the
     * file either way so it is shown once.
     */
    fun consumeLastCrash(context: Context): String? {
        val f = file(context)
        if (!f.exists()) return null
        val text = runCatching { f.readText() }.getOrDefault("")
        runCatching { f.delete() }
        if (!text.contains("CRASH")) return null
        // Keep the dialog readable: headline + first stack lines.
        return text.lines().take(14).joinToString("\n").trim()
    }
}
