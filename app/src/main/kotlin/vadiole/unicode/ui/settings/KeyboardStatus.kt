package vadiole.unicode.ui.settings

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService

object KeyboardStatus {
    fun isOffered(context: Context): Boolean = userConfig.keyboardEnabled && isEnabled(context)

    fun isEnabled(context: Context): Boolean {
        val id = id(context)
        return context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.id == id }
    }

    fun isSelected(context: Context): Boolean {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == id(context)
    }

    private fun id(context: Context) = ComponentName(context, UnicodeKeyboardService::class.java).flattenToShortString()
}
