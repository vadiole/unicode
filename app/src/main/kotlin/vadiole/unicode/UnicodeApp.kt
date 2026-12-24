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
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FontRepository
import vadiole.unicode.data.config.RecentRepository
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.AppHaptics
import vadiole.unicode.ui.common.watchAnimatorScale
import vadiole.unicode.ui.keyboard.KeyboardLessons
import vadiole.unicode.ui.table.EmojiAtlas
import vadiole.unicode.ui.table.TableController

@SuppressLint("StaticFieldLeak")
class UnicodeApp : Application() {

    override fun onCreate() {
        isStarting = true
        super.onCreate()
        val isMainProcess = !processName().contains(':')
        if (isMainProcess) {
            val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler(
                UncaughtExceptionHandler(
                    this,
                    defaultHandler,
                    reportsEnabled = { userConfigInternal?.reportsCrashes == true },
                    hasReporter = { userConfigInternal?.canReportCrashes != false },
                ),
            )
        }
        registerActivityLifecycleCallbacks(activityCallbacks)
        watchAnimatorScale(this)
        userConfigInternal = UserConfig(this)
        AppHaptics.isOn = userConfig.hapticsEnabled
        if (isMainProcess) {
            unicodeStorageInternal = UnicodeStorage(this)
            fontRepositoryInternal = FontRepository(this, userConfig).apply { preload() }
            TableController.preload(unicodeStorage, userConfig.showUnsupportedChars)
            recentRepositoryInternal = RecentRepository(this, userConfig)
            favoriteRepositoryInternal = FavoriteRepository(this)
            Handler(Looper.getMainLooper()).postDelayed({
                recentRepository.load()
                favoriteRepository.load()
            }, 1000)
        }
        isStarting = false
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) EmojiAtlas.clear()
    }

    private val activityCallbacks = object : ActivityLifecycleCallbacks {
        override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = enter(activity)
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = enter(activity)
        override fun onActivityPreStarted(activity: Activity) = enter(activity)
        override fun onActivityStarted(activity: Activity) = enter(activity)

        override fun onActivityStopped(activity: Activity) {
            if (Build.VERSION.SDK_INT < 29) leave(activity)
            recentRepositoryInternal?.flush()
        }

        override fun onActivityPostStopped(activity: Activity) = leave(activity)
        override fun onActivityDestroyed(activity: Activity) = leave(activity)
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    private fun enter(activity: Activity) {
        if (visibleActivities.add(activity)) visibleCount = visibleActivities.size
    }

    private fun leave(activity: Activity) {
        if (visibleActivities.remove(activity)) visibleCount = visibleActivities.size
    }

    private fun processName(): String = if (Build.VERSION.SDK_INT >= 28) {
        getProcessName()
    } else {
        File("/proc/self/cmdline").readText().substringBefore('\u0000')
    }

    companion object {
        private val visibleActivities = HashSet<Activity>()

        @Volatile
        private var visibleCount = 0

        @Volatile
        private var isStarting = false
        val isAppVisible: Boolean
            get() = isStarting || visibleCount > 0

        private var unicodeStorageInternal: UnicodeStorage? = null
        val unicodeStorage: UnicodeStorage
            get() = requireNotNull(unicodeStorageInternal)

        private var userConfigInternal: UserConfig? = null
        val userConfig: UserConfig
            get() = requireNotNull(userConfigInternal)

        private var recentRepositoryInternal: RecentRepository? = null
        val recentRepository: RecentRepository
            get() = requireNotNull(recentRepositoryInternal)

        private var favoriteRepositoryInternal: FavoriteRepository? = null
        val favoriteRepository: FavoriteRepository
            get() = requireNotNull(favoriteRepositoryInternal)

        private var fontRepositoryInternal: FontRepository? = null
        val fontRepository: FontRepository
            get() = requireNotNull(fontRepositoryInternal)

        val keyboardLessons: KeyboardLessons by lazy(LazyThreadSafetyMode.NONE) {
            KeyboardLessons(userConfig.keyboardLessons) { userConfig.keyboardLessons = it }
        }
    }
}