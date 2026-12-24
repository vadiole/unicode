package vadiole.unicode

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.core.os.ConfigurationCompat
import vadiole.unicode.ui.SendCrashActivity
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService
import java.io.File
import java.lang.Thread.UncaughtExceptionHandler

class UncaughtExceptionHandler(
    private val context: Context,
    private val defaultHandler: UncaughtExceptionHandler?,
    private val reportsEnabled: () -> Boolean,
    private val hasReporter: () -> Boolean,
) : UncaughtExceptionHandler {

    override fun uncaughtException(t: Thread, e: Throwable) {
        val isMainThread = t === Looper.getMainLooper().thread
        if (isMainThread) runCatching { UnicodeApp.recentRepository.flush(sync = true) }
        val isKeyboardCrash = isKeyboardCrash(isMainThread, UnicodeKeyboardService.isShowing, e)
        val kind = classifyCrash(UnicodeKeyboardService.isAlive, UnicodeApp.isAppVisible, isKeyboardCrash)
        val report = reportsEnabled()
        if (isKeyboardCrash) {
            runCatching {
                stackTraceDir(context).mkdirs()
                File(stackTraceDir(context), KEYBOARD_MARKER).writeText(System.currentTimeMillis().toString())
            }
        }
        when (kind) {
            CrashKind.Keyboard -> {
                if (!hasReporter()) {
                    defaultHandler?.uncaughtException(t, e)
                    return
                }
                if (report) runCatching { writeTrace(PENDING_TRACE, e, kind) }
                android.os.Process.killProcess(android.os.Process.myPid())
            }

            CrashKind.Background -> {
                if (report) runCatching { writeTrace(PENDING_TRACE, e, kind) }
                defaultHandler?.uncaughtException(t, e)
            }

            CrashKind.App -> {
                if (!report) {
                    defaultHandler?.uncaughtException(t, e)
                    return
                }
                val isDialogStarted = runCatching {
                    val stackTraceFile = writeTrace(APP_TRACE, e, kind)
                    val intent = Intent(context, SendCrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_TASK_ON_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        .putExtra(SendCrashActivity.STACKTRACE_FILE_PATH, stackTraceFile.canonicalPath)
                        .putExtra(SendCrashActivity.MAIN_PROCESS_PID, android.os.Process.myPid())
                    context.startActivity(intent)
                }.isSuccess
                if (isDialogStarted) {
                    runCatching { Thread.sleep(DIALOG_TAKEOVER_MS) }
                } else {
                    defaultHandler?.uncaughtException(t, e)
                }
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private fun writeTrace(name: String, e: Throwable, kind: CrashKind): File {
        val dir = stackTraceDir(context).also { it.mkdirs() }
        return File(dir, name).apply { writeText(e.stackTraceToString() + "\n\n\n" + getDebugInfo(kind)) }
    }

    companion object {
        private const val APP_TRACE = "stacktrace.log"
        private const val PENDING_TRACE = "pending.log"
        private const val KEYBOARD_MARKER = "keyboard.crash"
        private const val DIALOG_TAKEOVER_MS = 2000L

        private fun stackTraceDir(context: Context) = File(context.cacheDir, "stacktrace")

        fun takeFreshKeyboardCrash(context: Context): Boolean {
            val marker = File(stackTraceDir(context), KEYBOARD_MARKER)
            if (!marker.exists()) return false
            val crashedAt = runCatching { marker.readText().trim().toLong() }.getOrDefault(0L)
            marker.delete()
            return isFreshCrash(crashedAt, System.currentTimeMillis())
        }

        fun reportPendingCrash(context: Context, reportsEnabled: () -> Boolean) {
            val pending = File(stackTraceDir(context), PENDING_TRACE)
            if (!pending.exists()) return
            val stackTraceFile = File(pending.parentFile, APP_TRACE)
            if (!reportsEnabled() || !pending.renameTo(stackTraceFile)) {
                pending.delete()
                return
            }
            val intent = Intent(context, SendCrashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY)
                .putExtra(SendCrashActivity.STACKTRACE_FILE_PATH, stackTraceFile.canonicalPath)
            context.startActivity(intent)
        }
    }

    private fun getDebugInfo(kind: CrashKind): String {
        return "+------------------------------------------------------------+\n" +
                "| Timestamp: ${System.currentTimeMillis()}\n" +
                "| Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                "| Crash: $kind\n" +
                "| Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.PRODUCT})\n" +
                "| Android: ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT})\n" +
                "| Locales: ${ConfigurationCompat.getLocales(context.resources.configuration).toLanguageTags()}\n" +
                "+------------------------------------------------------------+"
    }
}
