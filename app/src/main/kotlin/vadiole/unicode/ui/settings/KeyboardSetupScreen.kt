package vadiole.unicode.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import vadiole.unicode.ui.common.DISABLED_ALPHA
import java.text.NumberFormat
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.ui.UnicodeActivity
import vadiole.unicode.ui.common.ActionCell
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
import vadiole.unicode.ui.common.formatNumber
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.common.latinDigitsLocale
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.KeyFeedback
import vadiole.unicode.ui.keyboard.KeyboardLessons
import vadiole.unicode.ui.keyboard.KeyboardVibration
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService

class KeyboardSetupScreen(context: Context, private val isBackInProgress: () -> Boolean, onBack: () -> Unit) : Screen(context) {
    private val userConfig = UnicodeApp.userConfig
    private val inputMethodManager = context.getSystemService(InputMethodManager::class.java)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private var enableWatch: Job? = null
    private var shown: SetupState? = null
    private var isPickerArmed = false
    private var isTryPending = false
    private val pickerRunnable = Runnable {
        if (hasWindowFocus() && isAttachedToWindow && !KeyboardStatus.isSelected(context) && !isBackInProgress()) openPicker()
    }
    private val enableMark = StepMark(context, resources.formatNumber(1))
    private val switchMark = StepMark(context, resources.formatNumber(2)).apply { onFillUpdate = { updateSwitchAlpha() } }
    private val enableCell = ActionCell(context, context.getString(R.string.keyboard_setup_enable)).apply {
        setChevron()
        onClick = {
            val wasEnabled = KeyboardStatus.isEnabled(context)
            isPickerArmed = !wasEnabled && !accessibility.isTouchExplorationEnabled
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
        setOnClickListener { if (!KeyboardStatus.isSelected(context)) openPicker() }
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top > oldBottom - oldTop || top != oldTop) list.revealFocused()
        }
    }
    private var isAdjustingStrength = false
    private var strengthStep = 0
    private val percent = NumberFormat.getPercentInstance(resources.configuration.latinDigitsLocale)
    private val strengthCell = SliderCell(
        context,
        context.getString(R.string.keyboard_vibration_strength),
        KeyboardVibration.MIN_STRENGTH..KeyboardVibration.MAX_STRENGTH,
        KeyFeedback.strength(userConfig),
        formatValue = { percent.format(it) },
    ).apply {
        slider.playsHaptics = false
        slider.onValueChanged = { value ->
            setValue(value)
            if (!isAdjustingStrength) saveStrength(value) else previewStrength(value)
        }
        slider.onInteractionChanged = { active ->
            isAdjustingStrength = active
            strengthStep = stepOf(slider.value)
            if (!active) saveStrength(slider.value)
        }
    }
    private val vibrationCell = ToggleCell(context, context.getString(R.string.keyboard_vibration), userConfig.keyboardVibration) { checked ->
        userConfig.keyboardVibration = checked
        KeyFeedback.load(context, userConfig)
        updateStrength()
        updateVibrationNote()
    }
    private val vibrationGroup = SettingsGroup(context, listOfNotNull(vibrationCell, strengthCell.takeIf { KeyFeedback.canScale(context) }))
    private val vibrationNote = list.makeFootnote(context.getString(R.string.keyboard_vibration_note))
    private val preview = KeyboardPreview(context, this)
    private val previewBox = FoldBox(context, 16.dp(context)).apply {
        addView(preview, frameParams(matchParent, wrapContent))
    }
    private val stepsBox = FoldBox(context, 16.dp(context)).apply {
        addView(SettingsGroup(context, listOf(enableCell, switchCell)), frameParams(matchParent, wrapContent))
    }
    private val lessons = UnicodeApp.keyboardLessons
    private val leadings = mapOf(
        KeyboardLessons.HOLD to LessonCell.Leading.glyph(context, "\u2260", R.drawable.ic_keyboard),
        KeyboardLessons.SLIDE to LessonCell.Leading.icon(context, R.drawable.ic_slide),
        KeyboardLessons.STAR to LessonCell.Leading.icon(context, R.drawable.ic_star),
        KeyboardLessons.STYLES to LessonCell.Leading.icon(context, R.drawable.ic_letter_styles),
        KeyboardLessons.ROLL to LessonCell.Leading.icon(context, R.drawable.ic_roll),
        KeyboardLessons.SPACE to LessonCell.Leading.icon(context, R.drawable.ic_space_bar),
    )
    private val slots = List(LESSON_SLOTS) { LessonSlot(lessonCell()) }
    private var activeSlots = emptyList<LessonSlot>()
    private var departingSlot: LessonSlot? = null
    private var lessonsForTalkBack = false
    private val lessonDivider = View(context).apply { setBackgroundColor(context.getColor(R.color.layer0)) }
    private val lessonsGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val advanceLessons = Runnable { advanceLessons() }
    private val lessonListener = KeyboardLessons.Listener { lesson ->
        val cell = activeSlots.firstOrNull { it.cell.lesson == lesson }?.cell ?: return@Listener
        val visible = hasWindowFocus() && isShown
        cell.setDone(true, animate = visible)
        if (visible && !lessonsForTalkBack) {
            removeCallbacks(advanceLessons)
            postDelayed(advanceLessons, LESSON_HOLD)
        }
    }
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener { presentLessons() }
    private val readyContent = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(
            list.makeHeader(context.getString(R.string.keyboard_lessons_title)),
            linearParams(matchParent, wrapContent, marginTop = 24.dp(context), marginBottom = 8.dp(context)),
        )
        addView(lessonsGroup, linearParams(matchParent, wrapContent))
    }
    private val readyBox = FoldBox(context, 8.dp(context)).apply {
        addView(readyContent, frameParams(matchParent, wrapContent))
    }
    private val lessonsSection = FoldBox(context, 0).apply {
        addView(readyBox, frameParams(matchParent, wrapContent))
    }
    private val foldSpring = SpringAnimator(
        FOLD_STIFFNESS,
        minVisibleChange = FOLD_MIN_VISIBLE_CHANGE,
        onUpdate = { applyFold(it) },
        onEnd = { canceled -> if (!canceled) endFold() },
    )
    private val rowFoldSpring = SpringAnimator(
        FOLD_STIFFNESS,
        minVisibleChange = FOLD_MIN_VISIBLE_CHANGE,
        onUpdate = { applyRowFold(it) },
        onEnd = { canceled -> if (!canceled) endRowFold() },
    )
    private val sectionFoldSpring = SpringAnimator(
        FOLD_STIFFNESS,
        minVisibleChange = FOLD_MIN_VISIBLE_CHANGE,
        onUpdate = { applySectionFold(it) },
        onEnd = { canceled -> if (!canceled) endSectionFold() },
    )
    private val isFolding: Boolean
        get() = foldSpring.isRunning
    private val isLessonMoving: Boolean
        get() = rowFoldSpring.isRunning || sectionFoldSpring.isRunning || slots.any { it.cell.isSwapping }
    private val isMoving: Boolean
        get() = isFolding || isLessonMoving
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
        if (!isMoving) removeAnchor()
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
        list.add(stepsBox, marginTop = 0)
        presentLessons()
        updateState()
    }

    override fun saveScreenState(out: Bundle) {
        val anchor = list.scrollAnchor()
        out.putInt(KEY_SCROLL_CHILD, anchor[0])
        out.putInt(KEY_SCROLL_OFFSET, anchor[1])
        preview.saveState(out)
    }

    override fun restoreScreenState(state: Bundle) {
        preview.restoreState(state)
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
        presentLessons()
        updateState()
    }

    override fun onDetachedFromWindow() {
        cancelPicker()
        if (isFolding) settleFold(ready = true)
        presentLessons()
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
        if (!accessibility.isTouchExplorationEnabled) presentLessons()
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
            isTryPending = false
            if (isMoving) removeAnchor()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onBackStarted() = cancelPicker()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val stageWidth = minOf(MeasureSpec.getSize(widthMeasureSpec), maxContentWidth(context)) - 32.dp(context)
        val showsPreview = previewBox.childCount > 0 && previewBox.fraction > 0f &&
            MeasureSpec.getSize(heightMeasureSpec) >= MIN_PREVIEW_HEIGHT.dp(context) && KeyboardPreview.fits(context, stageWidth)
        val visibility = if (showsPreview) VISIBLE else GONE
        if (previewBox.visibility != visibility) previewBox.visibility = visibility
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun cancelPicker() {
        removeCallbacks(pickerRunnable)
    }

    private fun openPicker() {
        isTryPending = true
        inputMethodManager.showInputMethodPicker()
    }

    private fun focusTryField() {
        tryField.requestFocus()
        showKeyboard()
        list.revealFocused()
    }

    private fun lessonCell() = LessonCell(context).apply {
        onClick = {
            if (KeyboardStatus.isSelected(context)) {
                focusTryField()
            } else {
                openPicker()
            }
        }
    }

    private fun lessonLabel(lesson: Int): String = context.getString(
        when (lesson) {
            KeyboardLessons.HOLD -> R.string.keyboard_lesson_hold
            KeyboardLessons.SLIDE -> R.string.keyboard_lesson_slide
            KeyboardLessons.STAR -> if (lessonsForTalkBack) R.string.keyboard_lesson_star_talkback else R.string.keyboard_lesson_star
            KeyboardLessons.STYLES -> if (lessonsForTalkBack) R.string.keyboard_lesson_styles_talkback else R.string.keyboard_lesson_styles
            KeyboardLessons.ROLL -> R.string.keyboard_lesson_roll
            else -> R.string.keyboard_lesson_space
        },
    )

    private fun presentLessons() {
        removeCallbacks(advanceLessons)
        val talkBack = accessibility.isTouchExplorationEnabled
        val next = LessonOrder.upNext(lessons::isDone, talkBack)
        if (isLessonMoving || talkBack != lessonsForTalkBack || next != activeSlots.map { it.cell.lesson }) {
            rowFoldSpring.cancel()
            sectionFoldSpring.cancel()
            departingSlot = null
            lessonsForTalkBack = talkBack
            activeSlots = slots.take(next.size)
            activeSlots.forEachIndexed { index, slot ->
                val lesson = next[index]
                slot.cell.bind(lesson, leadings.getValue(lesson), lessonLabel(lesson))
            }
            buildLessonsGroup()
            lessonsSection.fraction = 1f
            lessonsSection.alpha = 1f
        }
        attach(lessonsSection, shown == SetupState.Ready && activeSlots.isNotEmpty(), 0, before = tryField)
    }

    private fun buildLessonsGroup() {
        for (slot in slots) {
            slot.box.fraction = 1f
            slot.box.alpha = 1f
        }
        lessonDivider.alpha = 1f
        lessonsGroup.removeAllViews()
        activeSlots.forEachIndexed { index, slot ->
            if (index > 0) lessonsGroup.addView(lessonDivider, linearParams(matchParent, hairline(context)))
            slot.cell.setCorners(top = index == 0, bottom = index == activeSlots.lastIndex)
            lessonsGroup.addView(slot.box, linearParams(matchParent, wrapContent))
        }
    }

    private fun advanceLessons() {
        if (!isAttachedToWindow || activeSlots.isEmpty()) return
        val next = LessonOrder.upNext(lessons::isDone, lessonsForTalkBack)
        holdTryField()
        if (next.isEmpty()) {
            activeSlots = emptyList()
            sectionFoldSpring.value = 0f
            if (animatorsEnabled) sectionFoldSpring.animateTo(1f) else endSectionFold()
            return
        }
        val fresh = next.filter { lesson -> activeSlots.none { it.cell.lesson == lesson } }.iterator()
        val remaining = ArrayList<LessonSlot>()
        var departing: LessonSlot? = null
        for (slot in activeSlots) {
            val cell = slot.cell
            when {
                !lessons.isDone(cell.lesson) -> remaining.add(slot)
                fresh.hasNext() -> {
                    val lesson = fresh.next()
                    cell.swapTo(lesson, leadings.getValue(lesson), lessonLabel(lesson))
                    remaining.add(slot)
                }
                else -> departing = slot
            }
        }
        activeSlots = remaining
        departingSlot = departing ?: return
        for (slot in remaining) slot.cell.setCorners(top = true, bottom = true)
        rowFoldSpring.value = 0f
        if (animatorsEnabled) rowFoldSpring.animateTo(1f) else endRowFold()
    }

    private fun applyRowFold(progress: Float) {
        val box = departingSlot?.box ?: return
        val alpha = 1f - phase(progress, 0f, FOLD_MIDPOINT)
        box.fraction = 1f - progress
        box.alpha = alpha
        lessonDivider.alpha = alpha
    }

    private fun endRowFold() {
        val box = departingSlot?.box ?: return
        departingSlot = null
        lessonsGroup.removeView(box)
        lessonsGroup.removeView(lessonDivider)
        box.fraction = 1f
        box.alpha = 1f
        lessonDivider.alpha = 1f
    }

    private fun applySectionFold(progress: Float) {
        lessonsSection.fraction = 1f - progress
        lessonsSection.alpha = 1f - phase(progress, 0f, FOLD_MIDPOINT)
    }

    private fun endSectionFold() {
        rowFoldSpring.cancel()
        departingSlot = null
        attach(lessonsSection, false, 0)
        lessonsSection.fraction = 1f
        lessonsSection.alpha = 1f
    }

    private fun returnWhenEnabled() {
        enableWatch?.cancel()
        enableWatch = launch {
            val enabled = withTimeoutOrNull(ENABLE_WATCH_TIMEOUT) {
                while (!KeyboardStatus.isEnabled(context)) delay(ENABLE_POLL_INTERVAL)
            }
            if (enabled == null) isPickerArmed = false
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

    private fun updateState() {
        val enabled = KeyboardStatus.isEnabled(context)
        val selected = enabled && KeyboardStatus.isSelected(context)
        if (selected && !userConfig.keyboardUsed) userConfig.keyboardUsed = true
        updateTryField(selected)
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
            if (steps && (animate || shown == SetupState.Ready)) preview.replay()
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
        updateVibrationNote()
    }

    private fun stepDescription(cell: ActionCell, step: Int): String =
        context.getString(R.string.keyboard_setup_step, resources.formatNumber(step), resources.formatNumber(STEP_COUNT), cell.text)

    private fun updateTryField(selected: Boolean) {
        tryField.isFocusable = selected
        tryField.isFocusableInTouchMode = selected
        if (!selected && tryField.hasFocus()) {
            tryField.hideKeyboard()
            tryField.clearFocus()
        }
        if (selected && isTryPending && hasWindowFocus()) {
            isTryPending = false
            if (tryField.parent != null) focusTryField()
        }
    }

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
        attach(tryField, tries, 16.dp(context), before = vibrationGroup)
        attach(lessonsSection, ready && activeSlots.isNotEmpty(), 0, before = tryField)
        if (fold) startFold() else settleFold(ready)
    }

    private fun startFold() {
        list.suppressReveal = true
        list.stopScroll()
        holdTryField()
        foldSpring.animateTo(1f)
    }

    private fun holdTryField() {
        anchorY = if (tryField.isLaidOut) tryField.top - list.scrollY else NO_ANCHOR
        if (anchorObserver == null) anchorObserver = viewTreeObserver.apply { addOnPreDrawListener(anchor) }
    }

    private fun applyFold(progress: Float) {
        val outAlpha = 1f - phase(progress, 0f, FOLD_MIDPOINT)
        previewBox.fraction = 1f - progress
        previewBox.alpha = outAlpha
        readyBox.fraction = progress
        readyBox.alpha = phase(progress, FOLD_MIDPOINT, 1f)
        stepsBox.fraction = 1f - progress
        stepsBox.alpha = outAlpha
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
        stepsBox.visibility = if (ready) GONE else VISIBLE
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
        val isOn = userConfig.keyboardVibration
        strengthCell.slider.isEnabled = isOn
        strengthCell.alpha = if (isOn) 1f else DISABLED_ALPHA
    }

    private fun previewStrength(value: Float) {
        val step = stepOf(value)
        if (step == strengthStep) return
        strengthStep = step
        KeyFeedback.preview(value)
    }

    private fun stepOf(value: Float): Int = (value * STRENGTH_STEPS).roundToInt()

    private fun updateVibrationNote() {
        val mute = if (shown == SetupState.Off) null else KeyboardVibration.systemMute(context, userConfig.keyboardVibration)
        when (mute) {
            KeyboardVibration.SystemMute.TOUCH_FEEDBACK -> vibrationNote.setText(R.string.keyboard_vibration_note)
            KeyboardVibration.SystemMute.KEYBOARD_VIBRATION -> vibrationNote.setText(R.string.keyboard_vibration_note_keyboard)
            null -> Unit
        }
        attach(vibrationNote, mute != null, 8.dp(context))
    }

    private fun saveStrength(value: Float) {
        if (value == KeyFeedback.strength(userConfig)) return
        userConfig.keyboardVibrationStrength = value
        KeyFeedback.load(context, userConfig)
        KeyFeedback.press(strengthCell.slider)
    }

    private class LessonSlot(val cell: LessonCell) {
        val box = FoldBox(cell.context, 0).apply { addView(cell, frameParams(matchParent, wrapContent)) }
    }

    private companion object {
        const val STRENGTH_STEPS = 20
        const val LESSON_SLOTS = 2
        const val LESSON_HOLD = 900L
        const val FOLD_STIFFNESS = 500f
        const val FOLD_MIN_VISIBLE_CHANGE = 0.001f
        const val FOLD_MIDPOINT = 0.5f
        const val NO_ANCHOR = Int.MIN_VALUE
        const val KEY_SCROLL_CHILD = "scroll.child"
        const val KEY_SCROLL_OFFSET = "scroll.offset"
        const val STEP_COUNT = 2
        const val PICKER_DELAY = 450L
        const val MIN_PREVIEW_HEIGHT = 480
        const val ENABLE_POLL_INTERVAL = 200L
        const val ENABLE_WATCH_TIMEOUT = 60_000L
    }
}
