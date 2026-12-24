package vadiole.unicode

import android.content.Context
import android.os.Build

object InstallSource {
    private const val GOOGLE_PLAY = "com.android.vending"

    fun isGooglePlay(context: Context): Boolean = runCatching { installer(context) }.getOrNull() == GOOGLE_PLAY

    private fun installer(context: Context): String? {
        val manager = context.packageManager
        if (Build.VERSION.SDK_INT >= 30) return manager.getInstallSourceInfo(context.packageName).installingPackageName
        @Suppress("DEPRECATION")
        return manager.getInstallerPackageName(context.packageName)
    }
}
