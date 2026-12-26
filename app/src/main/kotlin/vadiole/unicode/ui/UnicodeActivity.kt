package vadiole.unicode.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowCompat.setDecorFitsSystemWindows
import androidx.core.view.doOnPreDraw
import vadiole.unicode.R
import vadiole.unicode.UncaughtExceptionHandler
import vadiole.unicode.UnicodeApp.Companion.fontRepository
import vadiole.unicode.UnicodeApp.Companion.unicodeStorage
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.config.OpenedFile
import vadiole.unicode.ui.common.isDarkMode
import vadiole.unicode.ui.common.setRootDirection

class UnicodeActivity : Activity() {
    private var navigationViewNullable: NavigationView? = null
    private var languageTag = ""
    private val packageReplacedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == packageName) ensureLanguage()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        languageTag = getString(R.string.lang_tag)
        setDecorFitsSystemWindows(window, false)
        window.decorView.setRootDirection()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            window.navigationBarColor = getColor(R.color.navigationBarScrim)
        }
        val navigationView = NavigationView(this)
        navigationViewNullable = navigationView
        setContentView(navigationView)
        navigationView.doOnPreDraw { it.post { unicodeStorage.search.start() } }
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) route(intent, isColdStart = true)
        if (savedInstanceState == null) UncaughtExceptionHandler.reportPendingCrash(this) { userConfig.reportsCrashes }
        savedInstanceState?.getIntArray(KEY_SCREENS)?.let { navigationView.restoreScreenStack(it, savedInstanceState.screenStates()) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                object : OnBackAnimationCallback {
                    override fun onBackInvoked() = navigationView.onBackInvoked()

                    override fun onBackStarted(backEvent: BackEvent) = navigationView.onBackStarted(backEvent)

                    override fun onBackProgressed(backEvent: BackEvent) = navigationView.onBackProgressed(backEvent)

                    override fun onBackCancelled() = navigationView.onBackCancelled()
                }
            } else {
                object : OnBackInvokedCallback {
                    override fun onBackInvoked() = navigationView.onBackInvoked()
                }
            }

            val updateBackCallback = { isEnabled: Boolean ->
                if (isEnabled) {
                    onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
                } else {
                    onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
                }
            }
            updateBackCallback(navigationView.isBackEnabled)
            navigationView.onBackEnabledChanged = updateBackCallback
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != NavigationView.REQUEST_FONT || resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        fontRepository.import(uris)
    }

    fun offerOtherApps(file: OpenedFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val type = file.type ?: ZIP_TYPE
            val target = if (file.isShared) {
                Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, file.uri)
            } else {
                Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, type)
            }
            target.clipData = ClipData.newRawUri(null, file.uri)
            target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(target, null)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, UnicodeActivity::class.java)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        moveTaskToBack(true)
    }

    private fun openedFonts(intent: Intent): List<Uri> {
        val uris = try {
            when (intent.action) {
                Intent.ACTION_VIEW -> listOfNotNull(intent.data)
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
        } catch (_: RuntimeException) {
            emptyList()
        }
        return uris.filterIsInstance<Uri>().filter { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    override fun onNewIntent(intent: Intent) {
        route(intent, isColdStart = false)
    }

    private fun route(intent: Intent, isColdStart: Boolean) {
        val navigationView = navigationViewNullable ?: return
        val fonts = openedFonts(intent)
        if (fonts.isNotEmpty()) {
            val opened = if (fonts.size == 1) OpenedFile(fonts[0], intent.type, isShared = intent.action != Intent.ACTION_VIEW) else null
            navigationView.importFonts(fonts, opened, isColdStart)
            return
        }
        val codePointValue = intent.data?.takeIf { it.isHierarchical }?.getQueryParameter("c")?.toIntOrNull()
        val isKeyboardSettings = intent.component?.className == KEYBOARD_SETTINGS
        val isFavorites = intent.action == ACTION_FAVORITES
        intent.data = null
        if (isColdStart) {
            if (isKeyboardSettings) navigationView.showKeyboardSetup(animate = false)
            if (isFavorites) navigationView.showFavorites(animate = false)
        }
        navigationView.post {
            if (!isColdStart && isKeyboardSettings) navigationView.showFromKeyboard(favorites = false)
            if (!isColdStart && isFavorites) navigationView.showFromKeyboard(favorites = true)
            if (codePointValue != null && codePointValue in 1..917999) {
                val codePoint = CodePoint(codePointValue)
                navigationView.showDetailsBottomSheet(codePoint, skipAnimation = true)
            }
        }
    }

    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            super.onBackPressed()
        } else {
            val navigationView = navigationViewNullable ?: return
            if (navigationView.isBackEnabled) {
                navigationView.onBackInvoked()
            } else {
                super.onBackPressed()
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return navigationViewNullable?.onUnhandledKey(event) == true || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        return navigationViewNullable?.onUnhandledKey(event) == true || super.onKeyUp(keyCode, event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus) {
            updateSystemBars(resources.configuration.isDarkMode)
        }
    }

    private fun updateSystemBars(isDarkMode: Boolean) {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = !isDarkMode
        insetsController.isAppearanceLightNavigationBars = !isDarkMode
    }

    private fun ensureLanguage() {
        if (getString(R.string.lang_tag) != languageTag) {
            recreate()
        } else {
            unicodeStorage.search.ensure(resources.openRawResource(R.raw.annotations))
        }
    }

    override fun onStart() {
        super.onStart()
        ensureLanguage()
        val filter = IntentFilter(Intent.ACTION_PACKAGE_REPLACED).apply { addDataScheme("package") }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReplacedReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(packageReplacedReceiver, filter)
        }
    }

    private fun Bundle.screenStates(): List<Bundle>? = BundleCompat.getParcelableArrayList(this, KEY_SCREEN_STATES, Bundle::class.java)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        navigationViewNullable?.let {
            outState.putIntArray(KEY_SCREENS, it.screenStack())
            outState.putParcelableArrayList(KEY_SCREEN_STATES, it.screenStates())
        }
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(packageReplacedReceiver)
        navigationViewNullable?.saveState()
    }

    override fun onDestroy() {
        super.onDestroy()
        navigationViewNullable?.onBackEnabledChanged = null
        navigationViewNullable = null
    }

    companion object {
        const val KEYBOARD_SETTINGS = "vadiole.unicode.ui.KeyboardSettingsActivity"
        const val ACTION_FAVORITES = "vadiole.unicode.action.FAVORITES"
        private const val ZIP_TYPE = "application/zip"
        private const val KEY_SCREENS = "screens"
        private const val KEY_SCREEN_STATES = "screenStates"
    }
}
