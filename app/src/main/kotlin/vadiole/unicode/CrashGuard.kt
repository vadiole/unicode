package vadiole.unicode

enum class CrashKind { App, Keyboard, Background }

const val FRESH_CRASH_MS = 60_000L

fun classifyCrash(isKeyboardAlive: Boolean, isActivityStarted: Boolean): CrashKind = when {
    isActivityStarted -> CrashKind.App
    isKeyboardAlive -> CrashKind.Keyboard
    else -> CrashKind.Background
}

fun isFreshCrash(crashedAt: Long, now: Long): Boolean = crashedAt > 0 && now - crashedAt in 0 until FRESH_CRASH_MS
