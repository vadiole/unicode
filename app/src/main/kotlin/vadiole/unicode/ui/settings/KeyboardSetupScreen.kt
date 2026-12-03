package vadiole.unicode.ui.settings

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService

class KeyboardSetupScreen(context: Context, onBack: () -> Unit) : Screen(context) {
    private val inputMethodManager = context.getSystemService(InputMethodManager::class.java)
    private val enableCell = ActionCell(context, context.getString(R.string.keyboard_setup_enable)).apply {
        setChevron()
        onClick = { UnicodeKeyboardService.openSetup(context) }
    }
    private val switchCell = ActionCell(context, context.getString(R.string.keyboard_setup_switch)).apply {
        setChevron()
        onClick = {
            if (isEnabled) {
                tryField.requestFocus()
                showKeyboard()
                inputMethodManager.showInputMethodPicker()
            }
        }
    }
    private val tryField = KeyboardTryField(context).apply {
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top > oldBottom - oldTop) list.revealFocused()
        }
    }
    private val list: SettingsList = SettingsList(context).apply {
        add(SettingsGroup(context, listOf(enableCell, switchCell)))
        add(tryField)
        addFootnote(context.getString(R.string.keyboard_setup_note))
        addFootnote(context.getString(R.string.keyboard_setup_return))
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer0))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.settings_keyboard)) {
                tryField.hideKeyboard()
                onBack()
            }, linearParams(matchParent, wrapContent))
            addView(list, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        UnicodeKeyboardService.enable(context)
        updateState()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) updateState()
    }

    private fun showKeyboard() {
        val activity = context as? Activity
        if (activity != null) {
            WindowCompat.getInsetsController(activity.window, tryField).show(WindowInsetsCompat.Type.ime())
        } else {
            inputMethodManager.showSoftInput(tryField, 0)
        }
    }

    private fun updateState() {
        val id = ComponentName(context, UnicodeKeyboardService::class.java).flattenToShortString()
        val isOn = inputMethodManager.enabledInputMethodList.any { it.id == id }
        enableCell.value = if (isOn) context.getString(R.string.keyboard_setup_on) else null
        switchCell.isEnabled = isOn
        switchCell.alpha = if (isOn) 1f else DISABLED_ALPHA
    }

    private companion object {
        const val DISABLED_ALPHA = 0.4f
    }
}
