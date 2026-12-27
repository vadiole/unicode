package vadiole.unicode.ui.settings

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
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
        fun onBlockPickerEnabledChanged()
        fun onFavoritesEnabledChanged()
        fun onFavoritesInTableChanged()
        fun onFastScrollEnabledChanged()
        fun onTableZoomEnabledChanged()
        fun onBlockDividersEnabledChanged()
        fun onZoomStepChanged(step: Int)
        fun onCharacterScaleChanged(value: Float)
        fun onCharacterScaleAdjusting(adjusting: Boolean)
        fun onShowUnsupportedCharsChanged()
        fun onTapCopiesChanged()
        fun onKeyboardEnabledChanged()
    }

    private class Toggle(val cell: ToggleCell, val setting: KMutableProperty0<Boolean>, val onChanged: () -> Unit)

    private val ladder = ZoomLadder(resources.configuration.isLandscape)
    private val reveal: TableReveal = TableReveal(context, delegate) { listOf(columnsCell, characterSizeCell) }.apply {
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
    private var adjustingSize = false
    private val characterSizeCell: SliderCell = SliderCell(
        context,
        context.getString(R.string.settings_character_size_in_table),
        SIZE_START..SIZE_END,
        ln(userConfig.tableCharacterScale),
        formatValue = { sliderPercent(scaleAt(it)) },
    ).apply {
        slider.detent = SIZE_DEFAULT
        slider.onValueChanged = { value ->
            setValue(value)
            delegate.onCharacterScaleChanged(scaleAt(value))
            if (!adjustingSize) saveCharacterScale(value)
        }
        slider.onInteractionChanged = { active ->
            adjustingSize = active
            delegate.onCharacterScaleAdjusting(active)
            if (!active) saveCharacterScale(slider.value)
            reveal.hold(active)
        }
    }
    private val toggles = ArrayList<Toggle>()
    private val resetCell = HoldActionCell(context, context.getString(R.string.advanced_reset)) { reset() }
    private val favoritesCell = toggle(R.string.favorites_title, userConfig::favoritesEnabled) {
        delegate.onFavoritesEnabledChanged()
        favoritesFold.setOpen(userConfig.favoritesEnabled)
    }
    private val keyboardCell = toggle(R.string.settings_keyboard, userConfig::keyboardEnabled) {
        delegate.onKeyboardEnabledChanged()
        keyboardFold.setOpen(userConfig.keyboardEnabled)
    }
    private val blockPickerCell = toggle(R.string.advanced_block_picker, userConfig::blockPickerEnabled) {
        delegate.onBlockPickerEnabledChanged()
        blockPickerFold.setOpen(userConfig.blockPickerEnabled)
    }
    private val features = SettingsGroup(context, listOf(
        toggle(R.string.advanced_search, userConfig::searchEnabled) { delegate.onSearchEnabledChanged() },
        blockPickerCell,
    ))
    private val blockPickerFold: SettingsFold = SettingsFold(blockPickerCell, isHeadFirst = false, listOf(
        toggle(R.string.advanced_block_search, userConfig::blockSearchEnabled),
    ), userConfig.blockPickerEnabled, endsCard = false)
    private val moreFeatures = SettingsGroup(context, listOf(
        toggle(R.string.advanced_recents, userConfig::recentsShown),
        favoritesCell,
    ), continuesCard = true)
    private val keyboard = SettingsGroup(context, listOf(keyboardCell))
    private val favoritesFold: SettingsFold = SettingsFold(favoritesCell, isHeadFirst = false, listOf(
        toggle(R.string.advanced_favorites_in_table, userConfig::favoritesInTable) { delegate.onFavoritesInTableChanged() },
    ), userConfig.favoritesEnabled)
    private val keyboardFold: SettingsFold = SettingsFold(keyboardCell, isHeadFirst = true, listOf(
        toggle(R.string.advanced_suggested, userConfig::keyboardSuggestions),
        toggle(R.string.advanced_key_popup, userConfig::keyboardPopups),
        toggle(R.string.advanced_space_cursor, userConfig::keyboardSpaceCursor),
    ), userConfig.keyboardEnabled)
    private val list = SettingsList(context).apply {
        add(features.apply {
            addView(blockPickerFold, linearParams(matchParent, wrapContent))
            addView(moreFeatures, linearParams(matchParent, wrapContent))
            addView(favoritesFold, linearParams(matchParent, wrapContent))
        })
        add(SettingsGroup(context, listOf(
            toggle(R.string.advanced_pinch_to_zoom, userConfig::tableZoomEnabled) { delegate.onTableZoomEnabledChanged() },
            columnsCell,
            characterSizeCell,
            toggle(R.string.advanced_block_dividers, userConfig::blockDividersEnabled) { delegate.onBlockDividersEnabledChanged() },
            toggle(R.string.advanced_fast_scroll, userConfig::fastScrollEnabled) { delegate.onFastScrollEnabledChanged() },
            toggle(R.string.settings_show_unsupported, userConfig::showUnsupportedChars) { delegate.onShowUnsupportedCharsChanged() },
        )))
        add(SettingsGroup(context, listOf(
            toggle(R.string.advanced_tap_to_copy, userConfig::tapCopies) { delegate.onTapCopiesChanged() },
            toggle(R.string.advanced_details_zoom, userConfig::detailsZoomEnabled),
            toggle(R.string.advanced_vibration, userConfig::hapticsEnabled) { AppHaptics.isOn = userConfig.hapticsEnabled },
        )))
        add(keyboard.apply { addView(keyboardFold, linearParams(matchParent, wrapContent)) })
        if (userConfig.canReportCrashes) {
            add(SettingsGroup(context, listOf(toggle(R.string.settings_crash_reports, userConfig::crashReportsEnabled))))
        }
        add(SettingsGroup(context, listOf(resetCell)))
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

    private fun toggle(label: Int, setting: KMutableProperty0<Boolean>, onChanged: () -> Unit = {}): ToggleCell =
        ToggleCell(context, context.getString(label), setting.get()) { checked ->
            setting.set(checked)
            onChanged()
            updateReset()
        }.also { toggles.add(Toggle(it, setting, onChanged)) }

    private fun zoomIndex() = ladder.index(userConfig.tableZoomStep).toFloat()

    private fun scaleAt(value: Float): Float = when {
        value <= SIZE_START -> UserConfig.allCharacterScales.start
        value >= SIZE_END -> UserConfig.allCharacterScales.endInclusive
        abs(value - SIZE_DEFAULT) < SIZE_EPSILON -> 1f
        else -> exp(value)
    }

    private fun saveCharacterScale(value: Float) {
        val scale = scaleAt(value)
        if (scale == userConfig.tableCharacterScale) return
        userConfig.tableCharacterScale = scale
        updateReset()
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
            columnsCell.show(index)
            delegate.onZoomStepChanged(userConfig.tableZoomStep)
        }
        if (characterSizeCell.slider.value != SIZE_DEFAULT) {
            characterSizeCell.show(SIZE_DEFAULT)
            delegate.onCharacterScaleChanged(userConfig.tableCharacterScale)
        }
        updateReset()
        announceStatus(context.getString(R.string.advanced_reset_done))
    }

    private fun updateReset() {
        resetCell.isEnabled = !userConfig.isAdvancedDefault
    }

    override fun onDetachedFromWindow() {
        if (adjustingSize) saveCharacterScale(characterSizeCell.slider.value)
        super.onDetachedFromWindow()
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
        val SIZE_START = ln(UserConfig.allCharacterScales.start)
        val SIZE_END = ln(UserConfig.allCharacterScales.endInclusive)
        const val SIZE_DEFAULT = 0f
        const val SIZE_EPSILON = 1e-4f
        const val KEY_SCROLL_CHILD = "scroll.child"
        const val KEY_SCROLL_OFFSET = "scroll.offset"
    }
}
