package vadiole.unicode.ui.keyboard

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.updatePadding
import vadiole.unicode.FRESH_CRASH_MS
import vadiole.unicode.R
import vadiole.unicode.UncaughtExceptionHandler
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.CodePoint
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.isDarkMode
import vadiole.unicode.ui.common.navigationBars
import vadiole.unicode.ui.table.TableController

class UnicodeKeyboardService : InputMethodService(), KeyboardView.Delegate {
    private var keyboardView: KeyboardView? = null
    private var isPrivateField = false
    private var needsShow = false
    private var fallbackShownAt = 0L
    private var isBackConsumed = false

    override fun onCreate() {
        super.onCreate()
        isAlive = true
    }

    override fun onCreateInputView(): View {
        keyboardView = null
        fallbackShownAt = 0L
        window.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.navigationBarColor = getColor(R.color.layer0)
            }
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !resources.configuration.isDarkMode
        }
        if (UncaughtExceptionHandler.takeFreshKeyboardCrash(this)) {
            if (switchAway()) return View(this)
            fallbackShownAt = SystemClock.elapsedRealtime()
            return fallbackView()
        }
        needsShow = true
        val controller = TableController(UnicodeApp.unicodeStorage, UnicodeApp.userConfig)
        return KeyboardView(this, UnicodeApp.unicodeStorage, UnicodeApp.userConfig, UnicodeApp.recentRepository, controller, this).also { keyboardView = it }
    }

    private fun fallbackView(): View = FrameLayout(this).apply {
        setBackgroundColor(getColor(R.color.layer0))
        val key = KeyView(context, icon = getDrawable(R.drawable.ic_keyboard), onPress = { chooseKeyboard() })
        key.contentDescription = getString(R.string.keyboard_choose)
        val gap = 8.dp(context)
        addView(key, frameParams(52.dp(context), 46.dp(context), Gravity.START or Gravity.BOTTOM, gap, gap, gap, gap))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            view.updatePadding(bottom = insets.navigationBars.bottom)
            insets
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (fallbackShownAt > 0 && SystemClock.elapsedRealtime() - fallbackShownAt > FRESH_CRASH_MS) setInputView(onCreateInputView())
        val isIncognito = Build.VERSION.SDK_INT >= 26 && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        isPrivateField = isIncognito || isPassword(info.inputType)
        val view = keyboardView ?: return
        if (!restarting || needsShow) {
            needsShow = false
            view.show(UnicodeApp.recentRepository.getRecents())
        }
        view.setEnterAction(enterDescription(info))
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        UnicodeApp.recentRepository.flush()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        UnicodeApp.recentRepository.flush()
    }

    override fun onDestroy() {
        isAlive = false
        keyboardView = null
        UnicodeApp.recentRepository.flush()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val offset = keyboardView?.takeIf { isInputViewShown }?.restingInsetOffset() ?: return
        outInsets.contentTopInsets += offset
        outInsets.visibleTopInsets += offset
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0 && isInputViewShown && keyboardView?.handleBack() == true) {
            isBackConsumed = true
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && isBackConsumed) {
            isBackConsumed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onChar(codePoint: CodePoint) {
        if (codePoint.value == 0) return
        if (isLineBreak(codePoint.value)) {
            onEnter()
            return
        }
        val isCommitted = currentInputConnection?.commitText(codePoint.char, 1) == true
        if (isCommitted && !isPrivateField) UnicodeApp.recentRepository.record(codePoint)
    }

    override fun onSpace() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun onDelete() {
        val connection = currentInputConnection ?: return
        if (currentInputEditorInfo?.inputType == InputType.TYPE_NULL) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        if (!connection.getSelectedText(0).isNullOrEmpty()) {
            connection.commitText("", 1)
            return
        }
        val before = connection.getTextBeforeCursor(2, 0)
        val length = if (before == null) 0 else lastCodePointLength(before)
        when {
            length == 0 -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            Build.VERSION.SDK_INT >= 24 -> connection.deleteSurroundingTextInCodePoints(1, 0)
            else -> connection.deleteSurroundingText(length, 0)
        }
    }

    override fun onEnter() {
        val info = currentInputEditorInfo
        val action = info?.let { enterAction(it.imeOptions, it.actionId, !it.actionLabel.isNullOrEmpty()) }
        if (action == null) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(action)
        }
    }

    private fun enterDescription(info: EditorInfo): CharSequence {
        val action = enterAction(info.imeOptions, info.actionId, !info.actionLabel.isNullOrEmpty())
        if (action != null && !info.actionLabel.isNullOrEmpty()) return info.actionLabel
        return getString(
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

    override fun onPreviousKeyboard() {
        if (!switchToPrevious()) chooseKeyboard()
    }

    override fun onKeyboardPicker() {
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    private fun chooseKeyboard() {
        val others = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName != packageName }
        if (others) {
            onKeyboardPicker()
            return
        }
        requestHideSelf(0)
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.e("Keyboard", "No input method settings", e)
            onKeyboardPicker()
        }
    }

    private fun switchToPrevious(): Boolean {
        if (Build.VERSION.SDK_INT >= 28) return switchToPreviousInputMethod()
        val token = window.window?.attributes?.token ?: return false
        @Suppress("DEPRECATION")
        return getSystemService(InputMethodManager::class.java).switchToLastInputMethod(token)
    }

    private fun switchAway(): Boolean {
        if (switchToPrevious()) return true
        if (Build.VERSION.SDK_INT >= 28) return switchToNextInputMethod(false)
        val token = window.window?.attributes?.token ?: return false
        @Suppress("DEPRECATION")
        return getSystemService(InputMethodManager::class.java).switchToNextInputMethod(token, false)
    }

    private fun isPassword(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD

            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    companion object {
        @Volatile
        var isAlive = false
            private set

        fun enable(context: Context) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, UnicodeKeyboardService::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }

        fun openSetup(context: Context) {
            try {
                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                Log.e("Keyboard", "No input method settings", e)
            }
        }
    }
}
