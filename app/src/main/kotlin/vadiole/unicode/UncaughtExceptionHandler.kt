package vadiole.unicode

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.os.ConfigurationCompat
import vadiole.unicode.ui.SendCrashActivity
import vadiole.unicode.ui.UnicodeActivity
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService
import java.io.File
import java.lang.Thread.UncaughtExceptionHandler

class UncaughtExceptionHandler(private val context: Context) : UncaughtExceptionHandler {

    private val stackTraceDir = File(context.cacheDir, "stacktrace").also { it.mkdirs() }

    override fun uncaughtException(t: Thread, e: Throwable) {
        val mainLooper = Looper.getMainLooper()
        val isUiThread = mainLooper.thread == Thread.currentThread()
        if (isUiThread) {
            handleException(e)
        } else {
            Handler(mainLooper).post {
                handleException(e)
            }
        }
    }

    private fun handleException(e: Throwable) {
        val isKeyboard = isKeyboardCrash()
        val outputText = e.stackTraceToString() + "\n\n\n" + getDebugInfo(isKeyboard)
        val stackTraceFile = File(stackTraceDir, if (isKeyboard) KEYBOARD_TRACE else APP_TRACE).apply {
            createNewFile()
            writeText(outputText)
        }
        if (isKeyboard) {
            android.os.Process.killProcess(android.os.Process.myPid())
            return
        }
        val intent = Intent(context, SendCrashActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_TASK_ON_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(SendCrashActivity.STACKTRACE_FILE_PATH, stackTraceFile.canonicalPath)
            .putExtra(SendCrashActivity.MAIN_PROCESS_PID, android.os.Process.myPid())
        context.startActivity(intent)
    }

    companion object {
        private const val APP_TRACE = "stacktrace.log"
        private const val KEYBOARD_TRACE = "keyboard.log"

        private const val FRESH_CRASH_MS = 60_000L

        fun takeFreshKeyboardCrash(context: Context): Boolean {
            val trace = File(context.cacheDir, "stacktrace/$KEYBOARD_TRACE")
            val modified = trace.lastModified()
            val isFresh = modified > 0 && System.currentTimeMillis() - modified < FRESH_CRASH_MS
            if (isFresh) trace.setLastModified(1)
            return isFresh
        }

        fun isKeyboardCrash() = UnicodeKeyboardService.isShown && !UnicodeActivity.isForeground

        fun reportKeyboardCrash(context: Context, reportsDisabled: Boolean) {
            val pending = File(context.cacheDir, "stacktrace/$KEYBOARD_TRACE")
            if (!pending.exists()) return
            val stackTraceFile = File(pending.parentFile, APP_TRACE)
            if (reportsDisabled || !pending.renameTo(stackTraceFile)) {
                pending.delete()
                return
            }
            val intent = Intent(context, SendCrashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY)
                .putExtra(SendCrashActivity.STACKTRACE_FILE_PATH, stackTraceFile.canonicalPath)
            context.startActivity(intent)
        }
    }

    private fun getDebugInfo(isKeyboard: Boolean): String {
        return "+------------------------------------------------------------+\n" +
                "| Timestamp: ${System.currentTimeMillis()}\n" +
                "| Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                "| Keyboard: $isKeyboard\n" +
                "| Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.PRODUCT})\n" +
                "| Android: ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT})\n" +
                "| Locales: ${ConfigurationCompat.getLocales(context.resources.configuration).toLanguageTags()}\n" +
                "+------------------------------------------------------------+"
    }
}