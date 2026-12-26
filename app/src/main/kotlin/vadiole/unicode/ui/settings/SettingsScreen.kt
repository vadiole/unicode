package vadiole.unicode.ui.settings

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.fontRepository
import vadiole.unicode.UnicodeApp.Companion.recentRepository
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.SliderCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.HoldActionCell
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.TableReveal
import vadiole.unicode.ui.common.UndoBar
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.wrapBidi
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.common.onClick

class SettingsScreen(
    context: Context,
    private val userConfig: UserConfig,
    private val delegate: Delegate,
) : Screen(context) {
    interface Delegate : TableReveal.Delegate {
        fun onBack()
        fun onDockEnabledChanged()
        fun onCharacterScaleChanged(value: Float)
        fun onCharacterScaleAdjusting(adjusting: Boolean)
        fun onEnlargeSmallCharsChanged(enabled: Boolean)
        fun onAddFont()
        fun onAdvanced()
        fun onAbout()
        fun onKeyboard()
    }

    private val reveal: TableReveal = TableReveal(context, delegate) {
        fontsCell.heldRow?.let(::listOf) ?: listOf(enlargeSmallCharsCell, characterSizeCell)
    }.apply {
        setBackgroundColor(context.getColor(R.color.layer0))
    }
    private var adjustingSize = false
    private var enlargeShown = false
    private val characterSizeCell: SliderCell = SliderCell(
        context,
        context.getString(R.string.settings_character_size_in_table),
        UserConfig.characterScales,
        userConfig.tableCharacterScale,
    ).apply {
        slider.detent = 1f
        slider.onValueChanged = { value ->
            setValue(value)
            delegate.onCharacterScaleChanged(value)
            if (!adjustingSize) userConfig.tableCharacterScale = value
        }
        slider.onInteractionChanged = { active ->
            adjustingSize = active
            delegate.onCharacterScaleAdjusting(active)
            if (!active) userConfig.tableCharacterScale = slider.value
            reveal.hold(active)
        }
    }
    private val enlargeSmallCharsCell: ToggleCell = ToggleCell(
        context,
        context.getString(R.string.settings_enlarge_small_chars),
        userConfig.enlargeSmallChars,
    ) { checked ->
        userConfig.enlargeSmallChars = checked
        reveal.flash { delegate.onEnlargeSmallCharsChanged(checked) }
    }.apply {
        switch.onPreview = { checked ->
            enlargeShown = checked
            delegate.onEnlargeSmallCharsChanged(checked)
        }
        switch.onInteractionChanged = { active ->
            val enlarge = userConfig.enlargeSmallChars
            val toggled = !active && enlarge != enlargeShown
            enlargeShown = enlarge
            if (toggled) delegate.onEnlargeSmallCharsChanged(enlarge)
            reveal.hold(active, linger = toggled)
        }
    }

    private val fontsCell: FontsCell = FontsCell(context, object : FontsCell.Delegate {
        override fun onAddFont() {
            undoBar.dismiss()
            delegate.onAddFont()
        }

        override fun onFontRemoved(name: String) = undoBar.show(
            context.getString(R.string.fonts_deleted_status, context.wrapBidi(name)),
            onUndo = { fontRepository.undoRemoval()?.let(fontsCell::focusFont) },
            onEnd = { fontRepository.finishRemoval() },
        )

        override fun onFontHeld(isHeld: Boolean, isToggled: Boolean) = reveal.hold(isHeld, linger = isToggled)
        override fun onFontToggled(deferred: (() -> Unit)?) {
            if (deferred == null) reveal.lingerIfShown() else reveal.flash(deferred)
        }
    })

    private val undoBar = UndoBar(context)
    private val fontSources = FontSources(context)

    private val searchAtTopCell = if (userConfig.topSearchEligible) {
        ToggleCell(context, context.getString(R.string.settings_search_at_top), userConfig.searchAtTop) { checked ->
            userConfig.searchAtTop = checked
        }
    } else {
        null
    }

    private val clearRecentsCell = HoldActionCell(context, context.getString(R.string.settings_clear_recents)) {
        recentRepository.clear()
        Toast.makeText(context, R.string.toast_recents_cleared, Toast.LENGTH_SHORT).show()
    }

    private val keyboardCell = ActionCell(context, context.getString(R.string.settings_keyboard)).apply {
        setChevron()
        onClick = { delegate.onKeyboard() }
    }

    private val dockCell = ToggleCell(context, context.getString(R.string.settings_dock), userConfig.dockEnabled) { checked ->
        userConfig.dockEnabled = checked
        delegate.onDockEnabledChanged()
    }

    private val keyboardGroup = SettingsGroup(context, listOf(keyboardCell))
    private val tableGroup = SettingsGroup(context, ArrayList<View>().apply {
        add(dockCell)
        searchAtTopCell?.let(::add)
        add(enlargeSmallCharsCell)
        add(characterSizeCell)
        add(fontsCell)
        if (BuildConfig.DEBUG) {
            add(ToggleCell(context, "Debug: far block jumps splice in (off: swap, short scroll)", userConfig.spliceFarJumps) { checked ->
                userConfig.spliceFarJumps = checked
            })
        }
    })
    private val recentsGroup = SettingsGroup(context, listOf(
        ToggleCell(context, context.getString(R.string.settings_save_recents), userConfig.recentsEnabled) { checked ->
            userConfig.recentsEnabled = checked
        },
        clearRecentsCell,
    ))

    private val list = SettingsList(context).apply {
        add(keyboardGroup)
        add(tableGroup)
        add(fontSources, marginTop = 0, marginBottom = -fontSources.gapBelowPx)
        add(recentsGroup)
        add(SettingsGroup(context, listOf(
            ActionCell(context, context.getString(R.string.advanced_title)).apply {
                setChevron()
                onClick = { delegate.onAdvanced() }
            },
            ActionCell(context, context.getString(R.string.about_title)).apply {
                setChevron()
                onClick = { delegate.onAbout() }
            },
        )))
    }

    init {
        addView(reveal, frameParams(matchParent, matchParent))
        reveal.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.settings_title)) { delegate.onBack() }, linearParams(matchParent, wrapContent))
            addView(list, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        addView(undoBar, frameParams(wrapContent, wrapContent, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
    }

    fun showMessage(text: CharSequence) = undoBar.showMessage(text)

    fun revealFonts() = fontsCell.revealAction()

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) refresh()
        if (visibility != VISIBLE) undoBar.dismiss()
    }

    private fun refresh() {
        updateKeyboardState()
        keyboardGroup.visibility = if (userConfig.keyboardEnabled) VISIBLE else GONE
        recentsGroup.visibility = if (userConfig.recentsShown) VISIBLE else GONE
        searchAtTopCell?.let { tableGroup.setMiddleItemShown(it, userConfig.searchEnabled) }
        dockCell.switch.setState(userConfig.dockEnabled, animate = false)
        if (!adjustingSize) characterSizeCell.show(userConfig.tableCharacterScale)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) updateKeyboardState()
    }

    private fun updateKeyboardState() {
        keyboardCell.value = context.getString(if (KeyboardStatus.isEnabled(context)) R.string.keyboard_setup_on else R.string.keyboard_setup_off)
    }

    override fun onDetachedFromWindow() {
        if (adjustingSize) userConfig.tableCharacterScale = characterSizeCell.slider.value
        super.onDetachedFromWindow()
    }
}
