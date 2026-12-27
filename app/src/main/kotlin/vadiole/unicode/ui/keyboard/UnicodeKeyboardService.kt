package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.text.InputType
import android.util.Log
import android.util.SparseBooleanArray
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.os.ConfigurationCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.updatePadding
import java.util.Locale
import kotlin.math.abs
import vadiole.unicode.FRESH_CRASH_MS
import vadiole.unicode.R
import vadiole.unicode.UncaughtExceptionHandler
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.CodePoint
import vadiole.unicode.ui.UnicodeActivity
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.isDarkMode
import vadiole.unicode.ui.common.setRootDirection
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.table.TableController

class UnicodeKeyboardService : InputMethodService(), KeyboardView.Delegate {
    private var keyboardView: KeyboardView? = null
    private var ui: Context = this
    private var uiLocales: LocaleList? = null
    private val tableController = TableController(UnicodeApp.unicodeStorage, UnicodeApp.userConfig)
    private var isRecording = true
    private var needsShow = false
    private var rebuiltSearchQuery: String? = null
    private var fallbackShownAt = 0L
    private var isBackConsumed = false
    private val consumedKeys = SparseBooleanArray()
    private var backCallback: Any? = null
    private var isCursorRtl = false
    private var isWindowVisible = false
    private var resumePackage: String? = null
    private val cursorGate = CursorGate(CURSOR_SETTLE)
    private val typedStack = TypedStack()
    private val output = object : LetterStylesController.Output {
        override fun compose(text: String): Boolean {
            typedStack.clear()
            return wrote(text, currentInputConnection?.setComposingText(text, 1) == true)
        }
        override fun finish() {
            currentInputConnection?.finishComposingText()
        }

        override fun commit(text: String): Boolean {
            val cursor = if (stylesController.selectionStart == stylesController.selectionEnd) stylesController.selectionStart else -1
            val isWritten = wrote(text, currentInputConnection?.commitText(text, 1) == true)
            if (isWritten && text.codePointCount(0, text.length) == 1) typedStack.typed(text.length, cursor) else typedStack.clear()
            return isWritten
        }

        override fun restyle(map: IntArray, reversed: Boolean): Boolean {
            val connection = currentInputConnection ?: return false
            val start = stylesController.selectionStart
            val end = stylesController.selectionEnd
            if (start < 0 || end - start !in 1..MAX_RESTYLE) return false
            val original = connection.getSelectedText(0)?.toString() ?: return false
            val styled = LetterStyles.restyle(original, map, reversed) ?: return false
            typedStack.clear()
            connection.beginBatchEdit()
            var isWritten = connection.commitText(styled, 1)
            if (isWritten) {
                val kept = keptLength(connection.getTextBeforeCursor(styled.length, 0), styled)
                val written = if (kept < styled.length) writtenLength(connection, start) else kept
                if (written > kept) {
                    connection.setSelection(start, start + written)
                } else if (kept < styled.length) {
                    isWritten = false
                    if (connection.setSelection(start, start + kept)) connection.commitText(original, 1)
                    connection.setSelection(start, start + original.length)
                } else {
                    connection.setSelection(start, start + styled.length)
                }
            }
            connection.endBatchEdit()
            return isWritten
        }

        override fun deleteBefore() = deleteBeforeCursor()
        override fun enter() = performEnter()
        override fun capsFlags(): Int {
            val inputType = currentInputEditorInfo?.inputType ?: return 0
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return 0
            var flags = 0
            if (inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) flags = flags or LetterStylesController.CAPS_CHARACTERS
            if (inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0) flags = flags or LetterStylesController.CAPS_WORDS
            if (inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0) flags = flags or LetterStylesController.CAPS_SENTENCES
            return flags
        }

        override fun capsMode(): Boolean {
            val connection = currentInputConnection ?: return false
            val inputType = currentInputEditorInfo?.inputType ?: return false
            return connection.getCursorCapsMode(inputType) != 0
        }

        override fun beginBatch() {
            currentInputConnection?.beginBatchEdit()
        }

        override fun endBatch() {
            currentInputConnection?.endBatchEdit()
        }

        override fun now(): Long = SystemClock.uptimeMillis()
    }
    private val stylesController: LetterStylesController = LetterStylesController(output, ViewConfiguration.getDoubleTapTimeout().toLong())

    override fun onCreate() {
        super.onCreate()
        isAlive = true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        rebuiltSearchQuery = if (isWindowVisible) keyboardView?.openSearchQuery else null
        super.onConfigurationChanged(newConfig)
        rebuiltSearchQuery = null
    }

    override fun onCreateInputView(): View {
        stylesController.finishRun()
        keyboardView?.cancelPopup()
        keyboardView?.finishResize(animate = false)
        if (isWindowVisible) saveResume()
        rebuiltSearchQuery = if (isWindowVisible) keyboardView?.openSearchQuery ?: rebuiltSearchQuery else null
        keyboardView = null
        setShowing(true)
        fallbackShownAt = 0L
        ui = localizedContext()
        window.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !resources.configuration.isDarkMode
        }
        if (UncaughtExceptionHandler.takeFreshKeyboardCrash(this)) {
            paintNavigationBar(getColor(R.color.keyboardSurface))
            if (switchAway()) return View(this)
            fallbackShownAt = SystemClock.elapsedRealtime()
            return fallbackView()
        }
        needsShow = true
        return KeyboardView(
            ui,
            UnicodeApp.unicodeStorage,
            UnicodeApp.userConfig,
            UnicodeApp.recentRepository,
            UnicodeApp.favoriteRepository,
            UnicodeApp.keyboardLessons,
            tableController,
            stylesController,
            this,
        ).also {
            keyboardView = it
            paintNavigationBar(KeyboardSurfaces.surface)
        }
    }

    private fun saveResume() {
        val view = keyboardView ?: return
        lastResume = view.resumeState(resumePackage, SystemClock.elapsedRealtime())
    }

    private fun paintNavigationBar(color: Int) {
        if (Build.VERSION.SDK_INT >= 35) return
        @Suppress("DEPRECATION")
        window.window?.navigationBarColor = color
    }

    private fun fallbackView(): View = FrameLayout(ui).apply {
        setRootDirection(mirrors = false)
        setBackgroundColor(context.getColor(R.color.keyboardSurface))
        val key = KeyView(context, icon = context.getDrawable(R.drawable.ic_keyboard), standalone = true, onPress = { chooseKeyboard() })
        key.contentDescription = context.getString(R.string.keyboard_choose)
        val gap = 8.dp(context)
        addView(key, frameParams(52.dp(context), 46.dp(context), Gravity.START or Gravity.BOTTOM, gap, gap, gap, gap))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bars = insets.systemBarsAndCutout
            view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            insets
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        stylesController.startSession(attribute.initialSelStart, attribute.initialSelEnd, restarting)
        isCursorRtl = TextUtils.getLayoutDirectionFromLocale(ConfigurationCompat.getLocales(Resources.getSystem().configuration)[0]) == View.LAYOUT_DIRECTION_RTL
        cursorGate.reset()
        typedStack.clear()
    }

    override fun onFinishInput() {
        stylesController.clearRun()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        stylesController.updateSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        cursorGate.onSelection(newSelStart, newSelEnd, SystemClock.uptimeMillis())
        typedStack.onSelection(newSelStart, newSelEnd)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        isShowing = true
        if (!UnicodeApp.userConfig.keyboardUsed) UnicodeApp.userConfig.keyboardUsed = true
        val isFallbackStale = fallbackShownAt > 0 && SystemClock.elapsedRealtime() - fallbackShownAt > FRESH_CRASH_MS
        if (isFallbackStale || !restarting && isLanguageChanged()) setInputView(onCreateInputView())
        val isIncognito = Build.VERSION.SDK_INT >= 26 && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        isRecording = !isIncognito && takesSymbols(info.inputType)
        val view = keyboardView ?: return
        resumePackage = info.packageName
        val action = enterAction(info)
        view.setEnterAction(enterDescription(info, action), enterIcon(action), animate = isWindowVisible)
        view.setStylesAvailable(allowsStyles(info.inputType), animate = isWindowVisible)
        view.setPasswordField(isPassword(info.inputType))
        if (restarting && !needsShow) {
            view.onInputRestarted()
        } else {
            needsShow = false
            view.show(UnicodeApp.recentRepository.getRecents(), typingLocale(info), lastResume, info.packageName, rebuiltSearchQuery, animate = isWindowVisible)
            rebuiltSearchQuery = null
        }
        paintNavigationBar(KeyboardSurfaces.surface)
        updateBackCallback()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stylesController.finishRun()
        keyboardView?.cancelPopup()
        keyboardView?.finishResize(animate = false)
        saveResume()
        super.onFinishInputView(finishingInput)
        setShowing(false)
        UnicodeApp.recentRepository.flush()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        isWindowVisible = true
    }

    override fun onWindowHidden() {
        isWindowVisible = false
        stylesController.finishRun()
        keyboardView?.cancelPopup()
        saveResume()
        keyboardView?.reset()
        keyboardView?.forgetSearch()
        rebuiltSearchQuery = null
        super.onWindowHidden()
        setShowing(false)
        UnicodeApp.recentRepository.flush()
    }

    override fun onDestroy() {
        isAlive = false
        keyboardView?.finishResize(animate = false)
        if (isShowing) saveResume()
        keyboardView = null
        setShowing(false)
        UnicodeApp.recentRepository.flush()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = keyboardView?.takeIf { isInputViewShown } ?: return
        val inputTop = outInsets.visibleTopInsets
        val offset = view.restingInsetOffset()
        outInsets.contentTopInsets += offset
        outInsets.visibleTopInsets += offset
        if (!view.isResizeActive) return
        val decor = window.window?.decorView ?: return
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, inputTop + offset - view.resizeTouchLift(), decor.width, decor.height)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0 && isInputViewShown && keyboardView?.handleBack() == true) {
            isBackConsumed = true
            return true
        }
        if (isInputViewShown && keyboardView?.onSearchKey(event) == true) {
            consumedKeys.put(keyCode, true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && isBackConsumed) {
            isBackConsumed = false
            return true
        }
        if (consumedKeys.get(keyCode)) {
            consumedKeys.delete(keyCode)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onBackTargetChanged() = updateBackCallback()

    private fun setShowing(showing: Boolean) {
        isShowing = showing
        updateBackCallback()
    }

    // API 35+: a predictive-back client swaps the IME's compat back callback for its hide animation, so onKeyDown may not see back
    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/core/java/android/window/ImeOnBackInvokedDispatcher.java
    private fun updateBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return
        val dispatcher = window.onBackInvokedDispatcher
        val callback = backCallback as OnBackInvokedCallback? ?: OnBackInvokedCallback { keyboardView?.handleBack() }.also { backCallback = it }
        if (isShowing && keyboardView?.hasBackTarget == true) {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        } else {
            dispatcher.unregisterOnBackInvokedCallback(callback)
        }
    }

    override fun onChar(codePoint: CodePoint): Boolean {
        if (codePoint.value == 0) return false
        if (isLineBreak(codePoint.value)) {
            if (isMultiLine(currentInputEditorInfo?.inputType ?: 0)) return stylesController.commitText("\n")
            onEnter()
            return true
        }
        val isCommitted = stylesController.commitText(codePoint.char)
        if (isCommitted && isRecording && !Character.isISOControl(codePoint.value)) UnicodeApp.recentRepository.record(codePoint)
        return isCommitted
    }

    override fun onText(text: String): Boolean = stylesController.commitText(text)

    override fun onSpace() {
        stylesController.commitText(" ")
    }

    override fun onDelete() = stylesController.deleteBefore()

    private fun wrote(text: String, isWritten: Boolean): Boolean {
        if (!isWritten) return false
        val rtl = CursorMath.endsRtl(text) ?: return true
        isCursorRtl = rtl
        cursorGate.onTyped(rtl)
        return true
    }

    // An arrow key moves a whole grapheme, and the app applies it in a message posted after our next read, so each step waits for the selection the last one caused
    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/core/java/android/view/ViewRootImpl.java (dispatchKeyFromIme)
    override fun onMoveCursor(steps: Int): Int {
        val connection = currentInputConnection ?: return CursorMath.edge(0)
        stylesController.finishRun()
        typedStack.clear()
        val now = SystemClock.uptimeMillis()
        val right = steps > 0
        var sent = 0
        while (sent < abs(steps)) {
            if (cursorGate.stalled(now)) return CursorMath.edge(sent)
            if (!cursorGate.canSend(now)) return sent
            val start = stylesController.selectionStart
            val end = stylesController.selectionEnd
            val after = charAfterCursor(connection)
            isCursorRtl = CursorMath.isRtl(after, isCursorRtl)
            if (!cursorGate.allows(right, after, start, end, isCursorRtl)) return CursorMath.edge(sent)
            sendDownUpKeyEvents(if (right) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            cursorGate.onSent(right, after, start, end, now)
            sent++
        }
        return sent
    }

    private fun charAfterCursor(connection: InputConnection): CharSequence? {
        val unit = connection.getTextAfterCursor(1, 0)
        if (unit.isNullOrEmpty() || !Character.isHighSurrogate(unit[0])) return unit
        return connection.getTextAfterCursor(2, 0) ?: unit
    }

    private fun deleteBeforeCursor() {
        val connection = currentInputConnection ?: return
        cursorGate.onDeleted()
        val start = stylesController.selectionStart
        val end = stylesController.selectionEnd
        val isEditable = Build.VERSION.SDK_INT >= 24 && currentInputEditorInfo?.inputType != InputType.TYPE_NULL && start >= 0 && end > 0
        if (isEditable && start == end && typedStack.deleted() && connection.deleteSurroundingTextInCodePoints(1, 0)) return
        typedStack.clear()
        if (isEditable && start != end) connection.commitText("", 1) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun onEnter() = stylesController.enter()

    private fun performEnter() {
        typedStack.clear()
        val info = currentInputEditorInfo
        val action = info?.let { enterAction(it) }
        if (action == null) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(action)
        }
    }

    private fun enterDescription(info: EditorInfo, action: Int?): CharSequence {
        if (action != null && !info.actionLabel.isNullOrEmpty()) return info.actionLabel
        return ui.getString(
            when (action) {
                EditorInfo.IME_ACTION_SEARCH -> R.string.keyboard_action_search
                EditorInfo.IME_ACTION_SEND -> R.string.keyboard_action_send
                EditorInfo.IME_ACTION_GO -> R.string.keyboard_action_go
                EditorInfo.IME_ACTION_NEXT -> R.string.keyboard_action_next
                EditorInfo.IME_ACTION_PREVIOUS -> R.string.keyboard_action_previous
                EditorInfo.IME_ACTION_DONE -> R.string.keyboard_action_done
                else -> R.string.keyboard_enter
            },
        )
    }

    private fun enterAction(info: EditorInfo): Int? = enterAction(info.imeOptions, info.actionId, !info.actionLabel.isNullOrEmpty())

    private fun chooseKeyboard() {
        val others = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName != packageName }
        if (others || isDeviceLocked) {
            showPicker()
            return
        }
        requestHideSelf(0)
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.e("Keyboard", "No input method settings", e)
            showPicker()
        }
    }

    private fun showPicker() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    override val isDeviceLocked: Boolean
        get() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    // An input method has no activity to ask for an unlock, so a start over the keyguard lands behind it with no prompt
    // https://developer.android.com/reference/android/app/KeyguardManager#requestDismissKeyguard(android.app.Activity,%20android.app.KeyguardManager.KeyguardDismissCallback)
    override fun onOpenApp(destination: KeyboardView.AppDestination) {
        if (isDeviceLocked) return
        val intent = when (destination) {
            KeyboardView.AppDestination.FAVORITES -> Intent(this, UnicodeActivity::class.java).setAction(UnicodeActivity.ACTION_FAVORITES)
            KeyboardView.AppDestination.KEYBOARD_SETTINGS -> Intent().setClassName(this, UnicodeActivity.KEYBOARD_SETTINGS)
            KeyboardView.AppDestination.TABLE -> Intent(this, UnicodeActivity::class.java).setAction(Intent.ACTION_MAIN)
        }
        requestHideSelf(0)
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (e: ActivityNotFoundException) {
            Log.e("Keyboard", "No app screen for $destination", e)
        }
    }

    private fun writtenLength(connection: InputConnection, start: Int): Int {
        val text = connection.getExtractedText(ExtractedTextRequest(), 0) ?: return -1
        if (text.selectionStart < 0) return -1
        return text.startOffset + text.selectionStart - start
    }

    private fun keptLength(before: CharSequence?, written: String): Int {
        if (before == null) return written.length
        for (length in minOf(written.length, before.length) downTo 1) {
            if (before.regionMatches(before.length - length, written, 0, length)) return length
        }
        return 0
    }

    private fun switchAway(): Boolean {
        if (Build.VERSION.SDK_INT >= 28) return switchToPreviousInputMethod() || switchToNextInputMethod(false)
        val token = window.window?.attributes?.token ?: return false
        val manager = getSystemService(InputMethodManager::class.java)
        @Suppress("DEPRECATION")
        return manager.switchToLastInputMethod(token) || manager.switchToNextInputMethod(token, false)
    }

    private fun typingLocale(info: EditorInfo): Locale {
        if (Build.VERSION.SDK_INT >= 24) info.hintLocales?.get(0)?.let { return it }
        return ConfigurationCompat.getLocales(Resources.getSystem().configuration)[0] ?: Locale.ROOT
    }

    private fun appLocales(): LocaleList? =
        if (Build.VERSION.SDK_INT >= 33) getSystemService(LocaleManager::class.java)?.applicationLocales else null

    private fun isLanguageChanged(): Boolean = Build.VERSION.SDK_INT >= 33 && appLocales() != uiLocales

    // API 33+: a per-app language reaches the app's activities but not the input method window, and changing it doesn't recreate the input view
    // https://developer.android.com/guide/topics/resources/app-languages
    @SuppressLint("AppBundleLocaleChanges")
    private fun localizedContext(): Context {
        val locales = appLocales()
        uiLocales = locales
        if (Build.VERSION.SDK_INT < 33 || locales == null || locales.isEmpty) return this
        val config = Configuration(resources.configuration).apply { setLocales(locales) }
        val localized = createConfigurationContext(config).resources
        return object : ContextWrapper(this) {
            override fun getResources(): Resources = localized
        }
    }

    private fun allowsStyles(inputType: Int): Boolean {
        if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            -> false

            else -> true
        }
    }

    companion object {
        private const val CURSOR_SETTLE = 150L
        private const val MAX_RESTYLE = 4000

        @Volatile
        var isAlive = false
            private set

        @Volatile
        var isShowing = false
            private set

        private var lastResume: KeyboardResume? = null

        fun enable(context: Context) = setComponentState(context, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

        fun setAvailable(context: Context, available: Boolean) {
            // Android 6.0 and 7.x ignore component-only changes and would keep a missing keyboard selected: https://cs.android.com/android/platform/superproject/+/android-7.1.1_r1:frameworks/base/services/core/java/com/android/server/InputMethodManagerService.java
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val enabled = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            val disabled = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            val state = context.packageManager.getComponentEnabledSetting(ComponentName(context, UnicodeKeyboardService::class.java))
            if (state == if (available) disabled else enabled) setComponentState(context, if (available) enabled else disabled)
        }

        private fun setComponentState(context: Context, state: Int) = context.packageManager.setComponentEnabledSetting(
            ComponentName(context, UnicodeKeyboardService::class.java),
            state,
            PackageManager.DONT_KILL_APP,
        )

        fun openSetup(context: Context) {
            try {
                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                Log.e("Keyboard", "No input method settings", e)
            }
        }
    }
}
