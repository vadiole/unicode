package vadiole.unicode.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.core.os.ConfigurationCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.ui.UnicodeActivity
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.InlineIconSpan
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.SliderCell
import vadiole.unicode.ui.common.StepMark
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.KeyFeedback
import vadiole.unicode.ui.keyboard.KeyVariants
import vadiole.unicode.ui.keyboard.KeyboardVibration
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService

class KeyboardSetupScreen(context: Context, private val isBackInProgress: () -> Boolean, onBack: () -> Unit) : Screen(context) {
    private val userConfig = UnicodeApp.userConfig.also(KeyVariants::load)
    private val inputMethodManager = context.getSystemService(InputMethodManager::class.java)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val numberFormat = NumberFormat.getInstance(ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault())
    private var enableWatch: Job? = null
    private var shown: SetupState? = null
    private var isPickerArmed = false
    private val pickerRunnable = Runnable {
        if (hasWindowFocus() && isAttachedToWindow && !KeyboardStatus.isSelected(context) && !isBackInProgress()) openPicker()
    }
    private val enableMark = StepMark(context, numberFormat.format(1))
    private val switchMark = StepMark(context, numberFormat.format(2)).apply { onFillUpdate = { updateSwitchAlpha() } }
    private val enableCell = ActionCell(context, context.getString(R.string.keyboard_setup_enable)).apply {
        setChevron()
        onClick = {
            val wasEnabled = KeyboardStatus.isEnabled(context)
            isPickerArmed = !wasEnabled && userConfig.prototype(Prototype.PickerAfterEnable) == 0 && !accessibility.isTouchExplorationEnabled
            UnicodeKeyboardService.openSetup(context)
            if (!wasEnabled) returnWhenEnabled()
        }
    }
    private val switchCell = ActionCell(context, context.getString(R.string.keyboard_setup_switch)).apply {
        setChevron()
        onClick = { if (isEnabled) openPicker() }
    }
    private val list = SettingsList(context)
    private val tryField = KeyboardTryField(context).apply {
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top > oldBottom - oldTop || top != oldTop) list.revealFocused()
        }
    }
    private val variantsGroup = if (BuildConfig.PROTOTYPES) {
        KeyboardVariantsGroup(context, userConfig) { prototype ->
            if (prototype == Prototype.VibrationDefault) resetStrength()
            if (tryField.hasFocus()) inputMethodManager.restartInput(tryField)
        }
    } else {
        null
    }
    private var isAdjustingStrength = false
    private val percent = NumberFormat.getPercentInstance(
        Locale.Builder().setLocale(ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()).setUnicodeLocaleKeyword("nu", "latn").build(),
    )
    private val strengthCell = SliderCell(
        context,
        context.getString(R.string.keyboard_vibration_strength),
        KeyboardVibration.MIN_STRENGTH..KeyboardVibration.MAX_STRENGTH,
        KeyFeedback.strength(userConfig),
        formatValue = { percent.format(it) },
    ).apply {
        slider.onValueChanged = { value ->
            setValue(value)
            if (!isAdjustingStrength) saveStrength(value)
        }
        slider.onInteractionChanged = { active ->
            isAdjustingStrength = active
            if (!active) saveStrength(slider.value)
        }
    }
    private val vibrationCell = ToggleCell(context, context.getString(R.string.keyboard_vibration), userConfig.keyboardVibration) { checked ->
        userConfig.keyboardVibration = checked
        KeyFeedback.load(context, userConfig)
        updateStrength()
    }
    private val vibrationGroup = SettingsGroup(context, listOfNotNull(vibrationCell, strengthCell.takeIf { KeyFeedback.canScale(context) }))
    private val vibrationNote = list.makeFootnote(context.getString(R.string.keyboard_vibration_note))
    private val previewBox = FoldBox(context, 16.dp(context))
    private val upperNoteBox = FoldBox(context, 8.dp(context)).apply {
        addView(list.makeFootnote(context.getString(R.string.keyboard_setup_note)), frameParams(matchParent, wrapContent))
    }
    private val readyContent = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(list.makeFootnote(switchNote()), linearParams(matchParent, wrapContent))
    }
    private val readyBox = FoldBox(context, 8.dp(context)).apply {
        addView(readyContent, frameParams(matchParent, wrapContent))
    }
    private val lowerNote = list.makeFootnote(context.getString(R.string.keyboard_setup_note))
    private val selectionObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = updateState()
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
        list.add(previewBox, marginTop = 0)
        list.add(SettingsGroup(context, listOf(enableCell, switchCell)))
        list.add(upperNoteBox, marginTop = 0)
        updateState()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        for (setting in arrayOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS)) {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(setting), false, selectionObserver)
        }
        updateState()
    }

    override fun onDetachedFromWindow() {
        cancelPicker()
        context.contentResolver.unregisterContentObserver(selectionObserver)
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            cancelPicker()
            return
        }
        enableWatch?.cancel()
        updateState()
        if (isPickerArmed) {
            isPickerArmed = false
            if (shown != SetupState.Off && !KeyboardStatus.isSelected(context)) {
                postDelayed(pickerRunnable, if (animatorsEnabled) PICKER_DELAY else 0L)
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelPicker()
        return super.dispatchTouchEvent(event)
    }

    override fun onBackStarted() = cancelPicker()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val showsPreview = previewBox.childCount > 0 && shown != SetupState.Ready &&
            MeasureSpec.getSize(heightMeasureSpec) >= MIN_PREVIEW_HEIGHT.dp(context)
        val visibility = if (showsPreview) VISIBLE else GONE
        if (previewBox.visibility != visibility) previewBox.visibility = visibility
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun cancelPicker() {
        removeCallbacks(pickerRunnable)
    }

    private fun openPicker() {
        tryField.requestFocus()
        showKeyboard()
        inputMethodManager.showInputMethodPicker()
    }

    private fun returnWhenEnabled() {
        enableWatch?.cancel()
        enableWatch = launch {
            val enabled = withTimeoutOrNull(ENABLE_WATCH_TIMEOUT) {
                while (!KeyboardStatus.isEnabled(context)) delay(ENABLE_POLL_INTERVAL)
            }
            if (enabled == null || hasWindowFocus()) return@launch
            updateState()
            val intent = Intent(context, UnicodeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
        }
    }

    private fun showKeyboard() {
        val activity = context as? Activity
        if (activity != null) {
            WindowCompat.getInsetsController(activity.window, tryField).show(WindowInsetsCompat.Type.ime())
        } else {
            inputMethodManager.showSoftInput(tryField, 0)
        }
    }

    private fun switchNote(): CharSequence {
        val key = context.getString(R.string.keyboard_previous)
        val note = context.getString(R.string.keyboard_setup_switch_note, key)
        val start = note.indexOf(key)
        val icon = context.getDrawable(R.drawable.ic_keyboard)?.mutate()
        if (start < 0 || icon == null) return note
        icon.setTint(context.getColor(R.color.windowTextSecondary))
        return SpannableString(note).apply { setSpan(InlineIconSpan(icon), start, start + key.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    private fun updateState() {
        val enabled = KeyboardStatus.isEnabled(context)
        val selected = enabled && KeyboardStatus.isSelected(context)
        if (selected && !userConfig.keyboardUsed) userConfig.keyboardUsed = true
        val state = SetupState.of(enabled, selected, userConfig.keyboardUsed)
        val hasFocus = hasWindowFocus()
        if (shown != null && !hasFocus && state != SetupState.Off) return
        present(state, enabled, selected, animate = hasFocus && shown != null && state != SetupState.Off)
    }

    private fun present(state: SetupState, enabled: Boolean, selected: Boolean, animate: Boolean) {
        val steps = state != SetupState.Ready
        enableCell.text = context.getString(if (enabled) R.string.keyboard_setup_manage else R.string.keyboard_setup_enable)
        enableCell.value = if (enabled) context.getString(R.string.keyboard_setup_on) else null
        switchCell.value = if (selected) context.getString(R.string.keyboard_setup_selected) else null
        switchCell.isEnabled = enabled
        enableMark.setState(if (enabled) StepMark.State.Done else StepMark.State.Current, animate && steps)
        switchMark.setState(if (enabled) StepMark.State.Current else StepMark.State.Locked, animate && steps)
        updateSwitchAlpha()
        enableCell.setLeadingMark(if (steps) enableMark else null)
        switchCell.setLeadingMark(if (steps) switchMark else null)
        enableCell.contentDescription = if (steps) stepDescription(enableCell, 1) else null
        switchCell.contentDescription = if (steps) stepDescription(switchCell, 2) else null
        if (state != shown) applySections(state)
        shown = state
        updateStrength()
    }

    private fun stepDescription(cell: ActionCell, step: Int): String =
        context.getString(R.string.keyboard_setup_step, step, STEP_COUNT, cell.text)

    private fun updateSwitchAlpha() {
        switchCell.alpha = DISABLED_ALPHA + (1f - DISABLED_ALPHA) * switchMark.fill
    }

    private fun applySections(state: SetupState) {
        val ready = state == SetupState.Ready
        if (state == SetupState.Off && tryField.hasFocus()) {
            tryField.hideKeyboard()
            tryField.clearFocus()
        }
        upperNoteBox.setOpen(!ready)
        attach(vibrationGroup, state != SetupState.Off, 24.dp(context))
        attach(vibrationNote, state != SetupState.Off, 8.dp(context))
        attach(tryField, state != SetupState.Off, 16.dp(context), before = vibrationGroup)
        variantsGroup?.let { attach(it, state != SetupState.Off, 16.dp(context), before = tryField) }
        attach(readyBox, ready, 0, before = variantsGroup ?: tryField)
        attach(lowerNote, ready, 8.dp(context), before = vibrationGroup)
    }

    private fun attach(view: View, attached: Boolean, marginTop: Int, before: View? = null) {
        if (attached == (view.parent != null)) return
        if (attached) list.add(view, marginTop, index = before?.let(list::indexOf) ?: -1) else list.remove(view)
    }

    private fun updateStrength() {
        val isOn = userConfig.keyboardVibration && !KeyVariants.vibrationSystem
        strengthCell.slider.isEnabled = isOn
        strengthCell.alpha = if (isOn) 1f else DISABLED_ALPHA
    }

    private fun resetStrength() {
        KeyVariants.load(userConfig)
        userConfig.keyboardVibrationStrength = -1f
        KeyFeedback.load(context, userConfig)
        val strength = KeyFeedback.strength(userConfig)
        strengthCell.slider.value = strength
        strengthCell.setValue(strength)
        updateStrength()
    }

    private fun saveStrength(value: Float) {
        if (value == KeyFeedback.strength(userConfig)) return
        userConfig.keyboardVibrationStrength = value
        KeyFeedback.load(context, userConfig)
        KeyFeedback.press(strengthCell.slider)
    }

    private companion object {
        const val DISABLED_ALPHA = 0.4f
        const val STEP_COUNT = 2
        const val PICKER_DELAY = 450L
        const val MIN_PREVIEW_HEIGHT = 480
        const val ENABLE_POLL_INTERVAL = 200L
        const val ENABLE_WATCH_TIMEOUT = 180_000L
    }
}
