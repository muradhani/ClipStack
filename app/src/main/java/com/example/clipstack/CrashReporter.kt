package com.example.clipstack

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Captures uncaught exceptions to on-device log files.
 *
 * ClipStack has no crash-reporting backend yet, which means a crash on a user's
 * device leaves no trace once the process dies. This is the minimum viable
 * substitute: the stack trace is written to the app's private files directory so
 * it can be attached to a bug report, and the platform's default handler still
 * runs afterwards so the crash dialog and ANR/tombstone behaviour are unchanged.
 *
 * Replace [report] with a real SDK call (Crashlytics, Sentry, Bugsnag) when one
 * is adopted — the capture point does not need to change.
 */
object CrashReporter {

    private const val TAG = "CrashReporter"
    private const val CRASH_DIR = "crashes"
    private const val MAX_RETAINED = 10

    private lateinit var appContext: Context

    fun install(context: Context) {
        appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { report(thread, throwable) }
            // Always let the platform finish the job: swallowing this would
            // leave the process alive in a broken state.
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Crash logs recorded so far, newest first. */
    fun collectReports(): List<File> =
        crashDir().listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun clearReports() {
        crashDir().listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun report(thread: Thread, throwable: Throwable) {
        Log.e(TAG, "Uncaught exception on ${thread.name}", throwable)

        val stackTrace = StringWriter().also { writer ->
            PrintWriter(writer).use { throwable.printStackTrace(it) }
        }.toString()

        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val body = buildString {
            appendLine("time: $timestamp")
            appendLine("thread: ${thread.name}")
            appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine()
            append(stackTrace)
        }

        val dir = crashDir()
        File(dir, "crash_$timestamp.txt").writeText(body)
        prune(dir)
    }

    private fun crashDir(): File =
        File(appContext.filesDir, CRASH_DIR).apply { mkdirs() }

    private fun prune(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size <= MAX_RETAINED) return
        files.sortedByDescending { it.lastModified() }
            .drop(MAX_RETAINED)
            .forEach { runCatching { it.delete() } }
    }
}
