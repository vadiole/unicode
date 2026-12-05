package vadiole.unicode.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.core.os.ConfigurationCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.keyboard.BlockRoll
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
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
import vadiole.unicode.ui.common.SpringAnimator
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
import vadiole.unicode.ui.keyboard.KeyboardLessons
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
            KeyVariants.load(userConfig)
            if (prototype == Prototype.VibrationDefault) resetStrength()
            if (prototype == Prototype.BlockRoll) updateLessons()
            if (prototype == Prototype.BottomLeftKey) switchNote.text = switchNoteText()
            preview?.refreshVariants()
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
    private val preview = if (userConfig.prototype(Prototype.SetupPreview) == PREVIEW_NONE) null else KeyboardPreview(context, this)
    private val previewBox = FoldBox(context, 16.dp(context)).apply {
        preview?.let { addView(it, frameParams(matchParent, wrapContent)) }
    }
    private val upperNoteBox = FoldBox(context, 8.dp(context)).apply {
        addView(list.makeFootnote(context.getString(R.string.keyboard_setup_note)), frameParams(matchParent, wrapContent))
    }
    private val lessons = UnicodeApp.keyboardLessons
    private val lessonCells = listOf(
        lessonCell(KeyboardLessons.HOLD, LessonCell.Leading.glyph(context, "\u2260", R.drawable.ic_keyboard), R.string.keyboard_lesson_hold),
        lessonCell(KeyboardLessons.SLIDE, LessonCell.Leading.icon(context, R.drawable.ic_slide), R.string.keyboard_lesson_slide),
        lessonCell(KeyboardLessons.STAR, LessonCell.Leading.icon(context, R.drawable.ic_star), R.string.keyboard_lesson_star),
        lessonCell(KeyboardLessons.SPACE, LessonCell.Leading.icon(context, R.drawable.ic_space_bar), R.string.keyboard_lesson_space),
        lessonCell(KeyboardLessons.STYLES, LessonCell.Leading.icon(context, R.drawable.ic_letter_styles), R.string.keyboard_lesson_styles, R.string.keyboard_lesson_styles_note),
        lessonCell(KeyboardLessons.ROLL, LessonCell.Leading.icon(context, R.drawable.ic_roll), R.string.keyboard_lesson_roll),
    )
    private val starLesson = lessonCells.first { it.lesson == KeyboardLessons.STAR }
    private val stylesLesson = lessonCells.first { it.lesson == KeyboardLessons.STYLES }
    private var shownLessons = emptyList<LessonCell>()
    private var lessonsForTalkBack = false
    private val lessonsBox = FrameLayout(context)
    private val lessonListener = KeyboardLessons.Listener { lesson ->
        lessonCells.firstOrNull { it.lesson == lesson }?.setDone(true, animate = hasWindowFocus() && isShown)
    }
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener { updateLessons() }
    private val switchNote = list.makeFootnote(switchNoteText())
    private val readyContent = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(switchNote, linearParams(matchParent, wrapContent))
        addView(
            list.makeHeader(context.getString(R.string.keyboard_lessons_title)),
            linearParams(matchParent, wrapContent, marginTop = 24.dp(context), marginBottom = 8.dp(context)),
        )
        addView(lessonsBox, linearParams(matchParent, wrapContent))
    }
    private val readyBox = FoldBox(context, 8.dp(context)).apply {
        addView(readyContent, frameParams(matchParent, wrapContent))
    }
    private val lowerNote = list.makeFootnote(context.getString(R.string.keyboard_setup_note))
    private var slidesBadges = false
    private val foldSpring = SpringAnimator(
        FOLD_STIFFNESS,
        minVisibleChange = FOLD_MIN_VISIBLE_CHANGE,
        onUpdate = { applyFold(it) },
        onEnd = { canceled -> if (!canceled) endFold() },
    )
    private val isFolding: Boolean
        get() = foldSpring.isRunning
    private var anchorObserver: ViewTreeObserver? = null
    private var anchorY = NO_ANCHOR
    private val anchor = ViewTreeObserver.OnPreDrawListener {
        if (tryField.parent != null) {
            if (anchorY != NO_ANCHOR) {
                val targetY = if (list.isImeShown) minOf(anchorY, list.revealBottom - tryField.height) else anchorY
                if (tryField.top - list.scrollY != targetY) list.scrollTo(0, (tryField.top - targetY).coerceIn(0, list.maxScrollY))
            }
            anchorY = tryField.top - list.scrollY
        }
        if (!isFolding) removeAnchor()
        true
    }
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

    override fun saveScreenState(out: Bundle) {
        val anchor = list.scrollAnchor()
        out.putInt(KEY_SCROLL_CHILD, anchor[0])
        out.putInt(KEY_SCROLL_OFFSET, anchor[1])
        preview?.saveState(out)
    }

    override fun restoreScreenState(state: Bundle) {
        preview?.restoreState(state)
        val child = state.getInt(KEY_SCROLL_CHILD, -1)
        if (child >= 0) list.doOnPreDraw { list.scrollToAnchor(child, state.getInt(KEY_SCROLL_OFFSET)) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        for (setting in arrayOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS)) {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(setting), false, selectionObserver)
        }
        lessons.addListener(lessonListener)
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        for (cell in lessonCells) cell.setDone(lessons.isDone(cell.lesson), animate = false)
        updateLessons()
        updateState()
    }

    override fun onDetachedFromWindow() {
        cancelPicker()
        if (isFolding) settleFold(ready = true)
        context.contentResolver.unregisterContentObserver(selectionObserver)
        lessons.removeListener(lessonListener)
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            cancelPicker()
            return
        }
        enableWatch?.cancel()
        updateLessons()
        updateState()
        if (isPickerArmed) {
            isPickerArmed = false
            if (shown != SetupState.Off && !KeyboardStatus.isSelected(context)) {
                postDelayed(pickerRunnable, if (animatorsEnabled) PICKER_DELAY else 0L)
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelPicker()
            if (isFolding) removeAnchor()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onBackStarted() = cancelPicker()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val showsPreview = previewBox.childCount > 0 && previewBox.fraction > 0f &&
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

    private fun lessonCell(lesson: Int, leading: LessonCell.Leading, @StringRes label: Int, @StringRes note: Int? = null) =
        LessonCell(context, lesson, leading).apply {
            setLabel(context.getString(label), note?.let(context::getString))
            onClick = {
                if (KeyboardStatus.isSelected(context)) {
                    tryField.requestFocus()
                    showKeyboard()
                    list.revealFocused()
                } else {
                    openPicker()
                }
            }
        }

    private fun updateLessons() {
        val talkBack = accessibility.isTouchExplorationEnabled
        val rolls = KeyVariants.blockRoll != BlockRoll.OFF
        val shown = lessonCells.filter { cell ->
            when (cell.lesson) {
                KeyboardLessons.STAR, KeyboardLessons.STYLES -> true
                KeyboardLessons.ROLL -> rolls && !talkBack
                else -> !talkBack
            }
        }
        if (talkBack != lessonsForTalkBack) {
            lessonsForTalkBack = talkBack
            starLesson.setLabel(context.getString(if (talkBack) R.string.keyboard_lesson_star_talkback else R.string.keyboard_lesson_star))
            stylesLesson.setLabel(
                context.getString(if (talkBack) R.string.keyboard_lesson_styles_talkback else R.string.keyboard_lesson_styles),
                context.getString(R.string.keyboard_lesson_styles_note),
            )
        }
        if (shown == shownLessons) return
        shownLessons = shown
        (lessonsBox.getChildAt(0) as? SettingsGroup)?.removeAllViews()
        lessonsBox.removeAllViews()
        lessonsBox.addView(SettingsGroup(context, shown), frameParams(matchParent, wrapContent))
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

    private fun switchNoteText(): CharSequence {
        val inMenu = KeyVariants.bottomLeftMenu
        val key = context.getString(if (inMenu) R.string.keyboard_more_options else R.string.keyboard_previous)
        val template = context.getString(if (inMenu) R.string.keyboard_setup_switch_note_menu else R.string.keyboard_setup_switch_note, ICON_SLOT)
        val start = template.indexOf(ICON_SLOT)
        if (start < 0) return template
        val note = SpannableStringBuilder(template).replace(start, start + ICON_SLOT.length, key)
        val icon = context.getDrawable(if (inMenu) R.drawable.ic_more_horiz else R.drawable.ic_keyboard)?.mutate() ?: return note
        icon.setTint(context.getColor(R.color.windowTextSecondary))
        note.setSpan(InlineIconSpan(icon), start, start + key.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return note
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
        enableCell.contentDescription = if (steps) stepDescription(enableCell, 1) else null
        switchCell.contentDescription = if (steps) stepDescription(switchCell, 2) else null
        if (state != shown) {
            applySections(state, fold = animate && shown != SetupState.Ready && !steps && animatorsEnabled)
            if (animate && steps) preview?.replay()
        }
        val marksShown = steps || isFolding
        enableMark.setState(if (enabled) StepMark.State.Done else StepMark.State.Current, animate && marksShown)
        val switchStep = when {
            selected -> StepMark.State.Done
            enabled -> StepMark.State.Current
            else -> StepMark.State.Locked
        }
        switchMark.setState(switchStep, animate && marksShown)
        updateSwitchAlpha()
        shown = state
        updateStrength()
    }

    private fun stepDescription(cell: ActionCell, step: Int): String =
        context.getString(R.string.keyboard_setup_step, step, STEP_COUNT, cell.text)

    private fun updateSwitchAlpha() {
        switchCell.alpha = DISABLED_ALPHA + (1f - DISABLED_ALPHA) * switchMark.fill
    }

    private fun applySections(state: SetupState, fold: Boolean) {
        val ready = state == SetupState.Ready
        if (state == SetupState.Off && tryField.hasFocus()) {
            tryField.hideKeyboard()
            tryField.clearFocus()
        }
        val tries = state != SetupState.Off
        attach(vibrationGroup, tries, 24.dp(context))
        attach(vibrationNote, tries, 8.dp(context))
        attach(tryField, tries, 16.dp(context), before = vibrationGroup)
        variantsGroup?.let { attach(it, tries, 16.dp(context), before = tryField) }
        attach(readyBox, ready, 0, before = variantsGroup ?: tryField)
        attach(lowerNote, ready, 8.dp(context), before = vibrationGroup)
        if (fold) startFold() else settleFold(ready)
    }

    private fun startFold() {
        slidesBadges = enableCell.wrapsSameWithoutLeading() && switchCell.wrapsSameWithoutLeading()
        list.suppressReveal = true
        list.stopScroll()
        anchorY = if (tryField.isLaidOut) tryField.top - list.scrollY else NO_ANCHOR
        if (anchorObserver == null) anchorObserver = viewTreeObserver.apply { addOnPreDrawListener(anchor) }
        foldSpring.animateTo(1f)
    }

    private fun applyFold(progress: Float) {
        val outAlpha = 1f - phase(progress, 0f, FOLD_MIDPOINT)
        previewBox.fraction = 1f - progress
        previewBox.alpha = outAlpha
        upperNoteBox.fraction = 1f - progress
        upperNoteBox.alpha = outAlpha
        readyBox.fraction = progress
        readyBox.alpha = phase(progress, FOLD_MIDPOINT, 1f)
        val badgeAlpha = ((1f - progress) * 255).roundToInt()
        enableMark.alpha = badgeAlpha
        switchMark.alpha = badgeAlpha
        if (slidesBadges) {
            enableCell.leadingFraction = 1f - progress
            switchCell.leadingFraction = 1f - progress
        }
    }

    private fun endFold() {
        applyFoldEnd(ready = true)
        list.suppressReveal = false
        list.revealFocused()
    }

    private fun settleFold(ready: Boolean) {
        foldSpring.cancel()
        removeAnchor()
        list.suppressReveal = false
        applyFoldEnd(ready)
    }

    private fun applyFoldEnd(ready: Boolean) {
        val progress = if (ready) 1f else 0f
        foldSpring.value = progress
        applyFold(progress)
        upperNoteBox.visibility = if (ready) GONE else VISIBLE
        enableCell.leadingFraction = 1f
        switchCell.leadingFraction = 1f
        enableCell.setLeadingMark(if (ready) null else enableMark)
        switchCell.setLeadingMark(if (ready) null else switchMark)
    }

    private fun removeAnchor() {
        anchorObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(anchor)
        anchorObserver = null
    }

    private fun phase(progress: Float, from: Float, to: Float): Float = ((progress - from) / (to - from)).coerceIn(0f, 1f)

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
        const val FOLD_STIFFNESS = 500f
        const val FOLD_MIN_VISIBLE_CHANGE = 0.001f
        const val FOLD_MIDPOINT = 0.5f
        const val NO_ANCHOR = Int.MIN_VALUE
        const val ICON_SLOT = "\u0000"
        const val KEY_SCROLL_CHILD = "scroll.child"
        const val KEY_SCROLL_OFFSET = "scroll.offset"
        const val PREVIEW_NONE = 2
        const val STEP_COUNT = 2
        const val PICKER_DELAY = 450L
        const val MIN_PREVIEW_HEIGHT = 480
        const val ENABLE_POLL_INTERVAL = 200L
        const val ENABLE_WATCH_TIMEOUT = 180_000L
    }
}
