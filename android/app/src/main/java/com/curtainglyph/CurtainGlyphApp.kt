package com.curtainglyph

import android.app.Application
import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application class for CurtainGlyph.
 * Sets up global crash handling to capture and display crashes.
 */
class CurtainGlyphApp : Application() {

    override fun onCreate() {
        super.onCreate()
        setupCrashHandler()
    }

    private fun setupCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception in thread ${thread.name}", throwable)
            
            try {
                saveCrashLog(throwable)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save crash log", e)
            }
            
            // Call the default handler to let the system handle the crash
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun saveCrashLog(throwable: Throwable) {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        val stackTrace = sw.toString()

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val crashInfo = buildString {
            appendLine("=== CRASH REPORT ===")
            appendLine("Time: $timestamp")
            appendLine("Thread: ${Thread.currentThread().name}")
            appendLine()
            appendLine("Exception: ${throwable.javaClass.simpleName}")
            appendLine("Message: ${throwable.message}")
            appendLine()
            appendLine("Stack Trace:")
            appendLine(stackTrace)
            appendLine()
            appendLine("Device Info:")
            appendLine("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("App Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        }

        getCrashLogFile().writeText(crashInfo)
        Log.i(TAG, "Crash log saved")
    }

    companion object {
        private const val TAG = "CurtainGlyphApp"
        private const val CRASH_LOG_FILE = "last_crash.txt"

        fun getCrashLogFile(context: Context): File {
            return File(context.filesDir, CRASH_LOG_FILE)
        }

        fun getCrashLogFile(): File {
            throw IllegalStateException("Use getCrashLogFile(context) instead")
        }

        fun hasCrashLog(context: Context): Boolean {
            return getCrashLogFile(context).exists()
        }

        fun getCrashLog(context: Context): String? {
            val file = getCrashLogFile(context)
            return if (file.exists()) file.readText() else null
        }

        fun clearCrashLog(context: Context) {
            getCrashLogFile(context).delete()
        }
    }

    private fun getCrashLogFile(): File {
        return File(filesDir, CRASH_LOG_FILE)
    }
}
