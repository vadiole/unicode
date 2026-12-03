package vadiole.unicode.ui.keyboard

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.view.WindowCompat
import vadiole.unicode.R
import vadiole.unicode.UncaughtExceptionHandler
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.CodePoint
import vadiole.unicode.ui.common.isDarkMode
import vadiole.unicode.ui.table.TableController

class UnicodeKeyboardService : InputMethodService(), KeyboardView.Delegate {
    private var keyboardView: KeyboardView? = null
    private var isPrivateField = false

    override fun onCreateInputView(): View {
        if (UncaughtExceptionHandler.takeFreshKeyboardCrash(this) && switchAway()) return View(this)
        isShown = true
        window.window?.let { window ->
            @Suppress("DEPRECATION")
            window.navigationBarColor = getColor(R.color.layer0)
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !resources.configuration.isDarkMode
        }
        val controller = TableController(UnicodeApp.unicodeStorage, UnicodeApp.userConfig)
        return KeyboardView(this, UnicodeApp.unicodeStorage, UnicodeApp.userConfig, UnicodeApp.recentRepository, controller, this).also { keyboardView = it }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val isIncognito = Build.VERSION.SDK_INT >= 26 && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        isPrivateField = isIncognito || isPassword(info.inputType)
        if (!restarting) keyboardView?.show(UnicodeApp.recentRepository.getRecents())
    }

    override fun onWindowShown() {
        isShown = true
        super.onWindowShown()
    }

    override fun onWindowHidden() {
        isShown = false
        super.onWindowHidden()
    }

    override fun onDestroy() {
        isShown = false
        keyboardView = null
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val offset = keyboardView?.takeIf { isInputViewShown }?.restingInsetOffset() ?: return
        outInsets.contentTopInsets += offset
        outInsets.visibleTopInsets += offset
    }

    override fun onChar(codePoint: CodePoint) {
        if (codePoint.value == 0) return
        currentInputConnection?.commitText(codePoint.char, 1)
        if (!isPrivateField) UnicodeApp.recentRepository.record(codePoint)
    }

    override fun onSpace() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun onDelete() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

    override fun onEnter() {
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        val isNewline = options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        if (isNewline) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(action)
        }
    }

    override fun onPreviousKeyboard() {
        if (!switchToPrevious()) onKeyboardPicker()
    }

    override fun onKeyboardPicker() {
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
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
        var isShown = false
            private set

        fun enable(context: Context) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, UnicodeKeyboardService::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }

        fun openSetup(context: Context) {
            enable(context)
            try {
                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                Log.e("Keyboard", "No input method settings", e)
            }
        }
    }
}
