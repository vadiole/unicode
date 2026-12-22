package vadiole.unicode.ui.settings

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import kotlin.reflect.KMutableProperty0
import vadiole.unicode.R
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.HoldActionCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sliderPercent
import vadiole.unicode.ui.common.wrapContent

class AdvancedScreen(
    context: Context,
    private val userConfig: UserConfig,
    private val delegate: Delegate,
) : Screen(context) {
    interface Delegate {
        fun onBack()
        fun onWideCharacterScaleChanged()
    }

    private class Toggle(val cell: ToggleCell, val setting: KMutableProperty0<Boolean>, val onChanged: () -> Unit)

    private val toggles = ArrayList<Toggle>()
    private val resetCell = HoldActionCell(context, context.getString(R.string.advanced_reset)) { reset() }
    private val list = SettingsList(context).apply {
        addGroup(
            R.string.advanced_table, 16,
            toggle(R.string.advanced_wide_size, userConfig::wideCharacterScale, wideSizeNote()) { delegate.onWideCharacterScaleChanged() },
        )
        add(SettingsGroup(context, listOf(resetCell)), marginTop = 24.dp(context))
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer0))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.advanced_title)) { delegate.onBack() }, linearParams(matchParent, wrapContent))
            addView(list, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        updateReset()
    }

    private fun SettingsList.addGroup(title: Int, marginTop: Int, vararg cells: View) {
        add(makeHeader(context.getString(title)), marginTop = marginTop.dp(context), marginBottom = 8.dp(context))
        add(SettingsGroup(context, cells.asList()), marginTop = 0)
    }

    private fun toggle(label: Int, setting: KMutableProperty0<Boolean>, note: String? = null, onChanged: () -> Unit): ToggleCell =
        ToggleCell(context, context.getString(label), setting.get(), note) { checked ->
            setting.set(checked)
            onChanged()
            updateReset()
        }.also { toggles.add(Toggle(it, setting, onChanged)) }

    private fun wideSizeNote(): String {
        val range = UserConfig.wideCharacterScales
        return context.getString(R.string.advanced_wide_size_note, sliderPercent(range.start), sliderPercent(range.endInclusive))
    }

    private fun reset() {
        userConfig.resetAdvanced()
        for (toggle in toggles) {
            val checked = toggle.setting.get()
            if (toggle.cell.switch.isChecked == checked) continue
            toggle.cell.switch.setState(checked, animate = true)
            toggle.onChanged()
        }
        updateReset()
        announceStatus(context.getString(R.string.advanced_reset_done))
    }

    private fun updateReset() {
        resetCell.isEnabled = !userConfig.isAdvancedDefault
    }

    override fun saveScreenState(out: Bundle) {
        val anchor = list.scrollAnchor()
        out.putInt(KEY_SCROLL_CHILD, anchor[0])
        out.putInt(KEY_SCROLL_OFFSET, anchor[1])
    }

    override fun restoreScreenState(state: Bundle) {
        val child = state.getInt(KEY_SCROLL_CHILD, -1)
        if (child >= 0) list.doOnPreDraw { list.scrollToAnchor(child, state.getInt(KEY_SCROLL_OFFSET)) }
    }

    private companion object {
        const val KEY_SCROLL_CHILD = "scroll.child"
        const val KEY_SCROLL_OFFSET = "scroll.offset"
    }
}
