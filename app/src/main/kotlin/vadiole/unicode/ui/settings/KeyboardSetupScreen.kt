package vadiole.unicode.ui.settings

import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import vadiole.unicode.R
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.frameParams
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
        onClick = { inputMethodManager.showInputMethodPicker() }
    }
    private val list = SettingsList(context).apply {
        add(SettingsGroup(context, listOf(enableCell, switchCell)))
        addFootnote(context.getString(R.string.keyboard_setup_note))
        addFootnote(context.getString(R.string.keyboard_setup_return))
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer0))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.settings_keyboard), onBack), linearParams(matchParent, wrapContent))
            addView(list, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        updateState()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) updateState()
    }

    private fun updateState() {
        val isOn = inputMethodManager.enabledInputMethodList.any { it.packageName == context.packageName }
        enableCell.value = if (isOn) context.getString(R.string.keyboard_setup_on) else null
    }
}
