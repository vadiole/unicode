package vadiole.unicode.ui.settings

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import kotlin.math.roundToInt
import kotlin.reflect.KMutableProperty0
import vadiole.unicode.R
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.AppHaptics
import vadiole.unicode.ui.common.HoldActionCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.SliderCell
import vadiole.unicode.ui.common.TableReveal
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.formatNumber
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sliderPercent
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.table.ZoomLadder

class AdvancedScreen(
    context: Context,
    private val userConfig: UserConfig,
    private val delegate: Delegate,
) : Screen(context) {
    interface Delegate : TableReveal.Delegate {
        fun onBack()
        fun onSearchEnabledChanged()
        fun onFavoritesEnabledChanged()
        fun onFastScrollEnabledChanged()
        fun onTableZoomEnabledChanged()
        fun onBlockDividersEnabledChanged()
        fun onZoomStepChanged(step: Int)
        fun onWideCharacterScaleChanged()
    }

    private class Toggle(val cell: ToggleCell, val setting: KMutableProperty0<Boolean>, val onChanged: () -> Unit)

    private val ladder = ZoomLadder(resources.configuration.isLandscape)
    private val reveal: TableReveal = TableReveal(context, delegate) { listOf(columnsCell) }.apply {
        setBackgroundColor(context.getColor(R.color.layer0))
    }
    private val columnsCell: SliderCell = SliderCell(
        context,
        context.getString(R.string.advanced_columns),
        0f..ladder.lastIndex.toFloat(),
        zoomIndex(),
        formatValue = { resources.formatNumber(ladder.steps[it.roundToInt()]) },
    ).apply {
        slider.stops = ladder.steps.size
        slider.onValueChanged = { value ->
            setValue(value)
            delegate.onZoomStepChanged(ladder.step(value.roundToInt()))
            updateReset()
        }
        slider.onInteractionChanged = { active -> reveal.hold(active) }
    }
    private val toggles = ArrayList<Toggle>()
    private val resetCell = HoldActionCell(context, context.getString(R.string.advanced_reset)) { reset() }
    private val copyCell = toggle(
        R.string.advanced_tap_to_copy, userConfig::tapCopies,
        context.getString(if (userConfig.dockEnabled) R.string.advanced_tap_to_copy_blocked else R.string.advanced_tap_to_copy_note),
    ).apply { setCellEnabled(!userConfig.dockEnabled) }
    private val list = SettingsList(context).apply {
        addGroup(
            R.string.advanced_features, 16,
            toggle(R.string.search_title, userConfig::searchEnabled, context.getString(R.string.advanced_search_note)) { delegate.onSearchEnabledChanged() },
            toggle(R.string.favorites_title, userConfig::favoritesEnabled, context.getString(R.string.advanced_favorites_note)) { delegate.onFavoritesEnabledChanged() },
        )
        addGroup(
            R.string.advanced_table, 24,
            toggle(R.string.advanced_fast_scroll, userConfig::fastScrollEnabled) { delegate.onFastScrollEnabledChanged() },
            toggle(R.string.advanced_pinch_to_zoom, userConfig::tableZoomEnabled) { delegate.onTableZoomEnabledChanged() },
            columnsCell,
            toggle(R.string.advanced_block_dividers, userConfig::blockDividersEnabled, context.getString(R.string.advanced_block_dividers_note)) { delegate.onBlockDividersEnabledChanged() },
            toggle(R.string.advanced_wide_size, userConfig::wideCharacterScale, wideSizeNote()) { delegate.onWideCharacterScaleChanged() },
        )
        addGroup(
            R.string.advanced_touch, 24,
            copyCell,
            toggle(R.string.advanced_details_zoom, userConfig::detailsZoomEnabled, context.getString(R.string.advanced_details_zoom_note)),
            toggle(R.string.keyboard_vibration, userConfig::hapticsEnabled, context.getString(R.string.advanced_vibration_note)) { AppHaptics.isOn = userConfig.hapticsEnabled },
        )
        addGroup(
            R.string.settings_keyboard, 24,
            toggle(R.string.advanced_suggested, userConfig::keyboardSuggestions, context.getString(R.string.advanced_suggested_note)),
            toggle(R.string.advanced_key_popup, userConfig::keyboardPopups),
            toggle(R.string.advanced_space_cursor, userConfig::keyboardSpaceCursor, context.getString(R.string.advanced_space_cursor_note)),
        )
        add(SettingsGroup(context, listOf(resetCell)), marginTop = 24.dp(context))
    }

    init {
        addView(reveal, frameParams(matchParent, matchParent))
        reveal.addView(LinearLayout(context).apply {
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

    private fun toggle(label: Int, setting: KMutableProperty0<Boolean>, note: String? = null, onChanged: () -> Unit = {}): ToggleCell =
        ToggleCell(context, context.getString(label), setting.get(), note) { checked ->
            setting.set(checked)
            onChanged()
            updateReset()
        }.also { toggles.add(Toggle(it, setting, onChanged)) }

    private fun zoomIndex() = ladder.index(userConfig.tableZoomStep).toFloat()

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
        val index = zoomIndex()
        if (columnsCell.slider.value != index) {
            columnsCell.slider.value = index
            columnsCell.setValue(index)
            delegate.onZoomStepChanged(userConfig.tableZoomStep)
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
