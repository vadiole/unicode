package vadiole.unicode

enum class CrashKind { App, Keyboard, Background }

class KeyboardFailure(cause: Throwable) : RuntimeException(cause)

const val FRESH_CRASH_MS = 60_000L

private const val KEYBOARD_PACKAGE = "vadiole.unicode.ui.keyboard."

fun classifyCrash(isKeyboardAlive: Boolean, isAppVisible: Boolean, isKeyboardCrash: Boolean): CrashKind = when {
    isAppVisible -> CrashKind.App
    isKeyboardAlive && isKeyboardCrash -> CrashKind.Keyboard
    else -> CrashKind.Background
}

fun isKeyboardCrash(isMainThread: Boolean, isKeyboardShowing: Boolean, error: Throwable): Boolean =
    isMainThread && isKeyboardShowing || isFromKeyboard(error)

fun isFromKeyboard(error: Throwable): Boolean {
    val seen = HashSet<Throwable>()
    var cause: Throwable? = error
    while (cause != null && seen.add(cause)) {
        if (cause is KeyboardFailure || cause.stackTrace.any { it.className.startsWith(KEYBOARD_PACKAGE) }) return true
        cause = cause.cause
    }
    return false
}

fun isFreshCrash(crashedAt: Long, now: Long): Boolean = crashedAt > 0 && now - crashedAt in 0 until FRESH_CRASH_MS
