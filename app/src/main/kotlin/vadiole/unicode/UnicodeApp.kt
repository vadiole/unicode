package vadiole.unicode

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.io.File
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.config.RecentRepository
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.table.TableController

@SuppressLint("StaticFieldLeak")
class UnicodeApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(
            UncaughtExceptionHandler(this, defaultHandler) { userConfigInternal?.crashReportDisabled == false },
        )
        registerActivityLifecycleCallbacks(activityCallbacks)
        userConfigInternal = UserConfig(this)
        if (!processName().contains(':')) {
            unicodeStorageInternal = UnicodeStorage(this)
            TableController.preload(unicodeStorage, userConfig.showUnsupportedChars)
            recentRepositoryInternal = RecentRepository(this, userConfig)
            Handler(Looper.getMainLooper()).postDelayed({ recentRepository.load() }, 1000)
        }
    }

    private val activityCallbacks = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            startedActivities++
        }

        override fun onActivityStopped(activity: Activity) {
            startedActivities--
            recentRepositoryInternal?.flush()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private fun processName(): String = if (Build.VERSION.SDK_INT >= 28) {
        getProcessName()
    } else {
        File("/proc/self/cmdline").readText().substringBefore('\u0000')
    }

    companion object {
        @Volatile
        private var startedActivities = 0
        val isActivityStarted: Boolean
            get() = startedActivities > 0

        private var unicodeStorageInternal: UnicodeStorage? = null
        val unicodeStorage: UnicodeStorage
            get() = requireNotNull(unicodeStorageInternal)

        private var userConfigInternal: UserConfig? = null
        val userConfig: UserConfig
            get() = requireNotNull(userConfigInternal)

        private var recentRepositoryInternal: RecentRepository? = null
        val recentRepository: RecentRepository
            get() = requireNotNull(recentRepositoryInternal)
    }
}