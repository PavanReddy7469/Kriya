package com.pavan.kriya.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs a global uncaught exception handler and stores the last 5 crash stack traces
 * locally so they can be inspected from the setup/settings screen.
 */
object CrashLogger {

    private const val TAG = "Kriya"
    private const val FILE_NAME = "kriya_crashes.log"
    private const val ENTRY_DELIMITER = "\n===KRIYA_CRASH===\n"
    private const val MAX_CRASHES = 5

    fun install(context: Context) {
        val appCtx = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            recordCrash(appCtx, "Uncaught in ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    fun recordCrash(context: Context, source: String, throwable: Throwable) {
        Log.e(TAG, "Crash [$source]: ${throwable.message}", throwable)
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(Date())
            val entry = buildString {
                appendLine("[$timestamp] $source")
                appendLine(throwable.stackTraceToString().take(3500))
            }
            val existing = if (file.exists()) {
                file.readText().split(ENTRY_DELIMITER).filter { it.isNotBlank() }
            } else {
                emptyList()
            }
            val updated = (listOf(entry) + existing).take(MAX_CRASHES)
            file.writeText(updated.joinToString(ENTRY_DELIMITER))
        }
    }

    fun getRecentCrashes(context: Context): List<String> {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return file.readText().split(ENTRY_DELIMITER).filter { it.isNotBlank() }
    }

    fun clearCrashes(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (file.exists()) file.delete()
    }
}
