package vadiole.unicode.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ScrollView
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.doOnNextLayout
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.fontRepository
import vadiole.unicode.data.config.FontMessage
import vadiole.unicode.data.config.FontRepository
import vadiole.unicode.data.font.FontList
import vadiole.unicode.ui.common.GroupItem
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TickHaptic
import vadiole.unicode.ui.common.addRawMovement
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.exactly
import vadiole.unicode.ui.common.formatNumber
import vadiole.unicode.ui.common.frequentTickInterval
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.navigationBars
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.playHaptic

class FontsCell(context: Context, private val delegate: Delegate) : ViewGroup(context), GroupItem, Choreographer.FrameCallback {
    interface Delegate {
        fun onAddFont()
        fun onFontHeld(isHeld: Boolean, isToggled: Boolean)
        fun onFontToggled()
        fun onFontRemoved(name: String)
    }

    private inner class Slot(val view: View) {
        var top = 0
        var isPlaced = false
        var offset = 0f
            set(value) {
                field = value
                view.translationY = value
            }
        val spring = SpringAnimator(SETTLE_STIFFNESS, onUpdate = {
            offset = it
            if (view === action) requestLayout()
        })
        val y: Float
            get() = top + offset
        val height: Int
            get() = view.measuredHeight
        val center: Float
            get() = y + height / 2f

        fun place(top: Int, animate: Boolean) {
            if (isPlaced && this.top == top) return
            val from = y - top
            this.top = top
            if (drag?.slot === this) {
                offset = from
            } else if (isPlaced && animate && animatorsEnabled) {
                offset = from
                spring.value = from
                spring.animateTo(0f)
            } else {
                spring.cancel()
                offset = 0f
            }
            isPlaced = true
        }

        fun align() = view.offsetTopAndBottom(top - view.top)
    }

    private class Drag(val slot: Slot, val row: FontRow, val from: List<Slot>, val grab: Float)

    private val repository = fontRepository
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val lineHeight = hairline(context)
    private val lineInset = LINE_INSET.dp(context).toFloat()
    private val linePaint = Paint().apply { color = context.getColor(R.color.layer0) }
    private val cardPaint = Paint().apply { color = context.getColor(R.color.layer1) }
    private val scrollZone = SCROLL_ZONE.dp(context)
    private val scrollSpeed = SCROLL_SPEED.dp(context)
    private val disarmGap = DISARM_GAP.dp(context)
    private val settleOmega = sqrt(SETTLE_STIFFNESS)
    private val maxSettleExtra = MAX_SETTLE_EXTRA.dp(context)
    private val exclusionLimit = MAX_GESTURE_EXCLUSION.dp(context).toInt()
    private val exclusionRects = ArrayList<Rect>()
    private val visibleRect = Rect()
    private val location = IntArray(2)
    private val tick = TickHaptic(this, 0.8f)

    private val action = FontActionCell(context).apply {
        onClick = { if (drag == null) addFont() }
    }
    private val actionSlot = Slot(action)
    private var rows: List<Slot> = emptyList()
    private var animatesPlaces = false
    private var drag: Drag? = null
    private var pressed: Slot? = null
    private var isHandlePress = false
    private var isIgnoringTouch = false
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var pressY = 0f
    private var fingerY = 0f
    private var velocityTracker: VelocityTracker? = null
    private var lastTick = 0L
    private var lastFrame = 0L
    private var isScrolling = false
    private var addingSince = 0L
    private var held: FontRow? = null
    private var wasToggled = false
    private val showAdding = Runnable {
        addingSince = SystemClock.uptimeMillis()
        updateAction(animate = true)
    }
    private val hideAdding = Runnable {
        addingSince = 0L
        updateAction(animate = true)
    }
    private val hold = Runnable { pressed?.let(::lift) }
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { updateHandleExclusion() }

    private val listener = object : FontRepository.Listener {
        override fun onFontListChanged() {
            if (drag != null && rebindDragged()) {
                updateImporting()
                return
            }
            cancelDrag()
            updateRows(animate = isLaidOut)
            updateImporting()
        }

        override fun onImportChanged() = updateAction(animate = true)
    }

    private val rowDelegate = object : FontRow.Delegate {
        override fun onToggle(row: FontRow, isOn: Boolean) {
            wasToggled = true
            val wasSystemOn = repository.list.isSystemOn
            if (row.id == null) repository.setSystemOn(isOn) else repository.setOn(row.id, isOn)
            val isSystemForced = repository.list.isSystemOn && if (row.id == null) !isOn else !wasSystemOn
            if (isSystemForced) announceStatus(context.getString(R.string.fonts_system_on_status))
            delegate.onFontToggled()
        }

        override fun onPreview(row: FontRow, isOn: Boolean) {
            repository.preview(if (row.id == null) repository.withSystem(isOn) else repository.list.with(row.id, isOn))
        }

        override fun onHeld(row: FontRow, isHeld: Boolean) {
            if (isHeld) {
                held = row
                wasToggled = false
                delegate.onFontHeld(isHeld = true, isToggled = false)
            } else {
                repository.preview(null)
                delegate.onFontHeld(isHeld = false, isToggled = wasToggled)
                held = null
            }
        }

        override fun canMove(row: FontRow, up: Boolean): Boolean {
            val index = repository.list.indexOf(row.id ?: return false)
            return if (up) index > 0 else index in 0 until repository.list.fonts.lastIndex
        }

        override fun onMove(row: FontRow, up: Boolean) {
            val id = row.id ?: return
            val target = repository.list.indexOf(id) + if (up) -1 else 1
            repository.move(id, target)
            announceStatus(context.getString(R.string.favorites_position, resources.formatNumber(target + 1), resources.formatNumber(repository.list.fonts.size)))
            reveal(row)
        }

        override fun onDelete(row: FontRow) {
            row.id?.let { delete(it, row.label) }
        }
    }

    fun keptRows(): List<View>? {
        if (drag != null) return rows.map { it.view } + action
        val held = held ?: return null
        return rows.map { it.view }.filter { it === held || (it as FontRow).isOn }
    }

    init {
        clipChildren = false
        setWillNotDraw(false)
        addView(action)
        updateRows(animate = false)
    }

    override fun setCorners(top: Boolean, bottom: Boolean) = action.setBottom(bottom)

    private fun addFont() {
        if (repository.list.fonts.size >= FontList.MAX_SIZE) {
            repository.show(FontMessage(R.string.fonts_limit))
        } else {
            delegate.onAddFont()
        }
    }

    private fun delete(id: String, label: String) {
        repository.remove(id)
        delegate.onFontRemoved(label)
    }

    fun focusFont(id: String) {
        post { rows.find { (it.view as FontRow).id == id }?.view?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    private fun updateRows(animate: Boolean) {
        val list = repository.list
        val known = rows
        val next = ArrayList<Slot>()
        if (list.fonts.isNotEmpty()) {
            val system = known.find { (it.view as FontRow).id == null } ?: createRow(null, animate)
            (system.view as FontRow).bind(context.getString(R.string.fonts_system), list.isSystemOn, isMissing = false, animate)
            next.add(system)
            for (font in list.fonts) {
                val slot = known.find { (it.view as FontRow).id == font.id } ?: createRow(font.id, animate)
                (slot.view as FontRow).bind(font.name, font.isOn, repository.isBroken(font.id), animate)
                next.add(slot)
            }
        }
        rows = next
        for (slot in known) if (slot !in next) leave(slot, animate)
        updateAction(animate)
        animatesPlaces = animate
        requestLayout()
        invalidate()
        val added = repository.takeAdded() ?: return
        val row = next.find { (it.view as FontRow).id == added }?.view ?: return
        doOnNextLayout { post { reveal(row) } }
    }

    private fun rebindDragged(): Boolean {
        val list = repository.list
        val fonts = rows.mapNotNull { (it.view as FontRow).id }
        if (fonts.size != list.fonts.size || fonts.any { list.indexOf(it) < 0 }) return false
        for (slot in rows) {
            val row = slot.view as FontRow
            val font = row.id?.let { list.fonts[list.indexOf(it)] }
            if (font == null) {
                row.bind(row.label, list.isSystemOn, isMissing = false, animate = true)
            } else {
                row.bind(font.name, font.isOn, repository.isBroken(font.id), animate = true)
            }
        }
        return true
    }

    private fun createRow(id: String?, animate: Boolean): Slot {
        val row = FontRow(context, id, rowDelegate)
        if (id != null) row.setOnLongClickListener { pressed?.takeIf { it.view === row }?.let(::lift) ?: false }
        addView(row, indexOfChild(action))
        if (animate && animatorsEnabled) {
            row.alpha = 0f
            row.animate().alpha(1f).setDuration(FADE).start()
        }
        return Slot(row)
    }

    private fun leave(slot: Slot, animate: Boolean) {
        val row = slot.view as FontRow
        slot.spring.cancel()
        row.stopSprings()
        row.isEnabled = false
        row.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (!animate || !animatorsEnabled) {
            removeView(row)
            return
        }
        val scale = if (row.id == null) 1f else LEAVE_SCALE
        row.animate().alpha(0f).scaleX(scale).scaleY(scale).setDuration(FADE).withEndAction { removeView(row) }.start()
    }

    fun revealAction() = doOnLayout {
        requestRectangleOnScreen(Rect(0, actionSlot.top, width, actionSlot.top + actionSlot.height), true)
    }

    private fun reveal(row: View) {
        val slot = rows.find { it.view === row } ?: return
        requestRectangleOnScreen(Rect(0, slot.top, width, slot.top + slot.height + actionSlot.height), false)
    }

    private fun updateImporting() {
        removeCallbacks(showAdding)
        removeCallbacks(hideAdding)
        if (repository.isImporting) {
            if (addingSince == 0L) postDelayed(showAdding, ADDING_DELAY)
        } else if (addingSince != 0L) {
            postDelayed(hideAdding, maxOf(0L, addingSince + ADDING_DURATION - SystemClock.uptimeMillis()))
        }
    }

    private fun updateAction(animate: Boolean) {
        val state = when {
            drag != null -> FontActionCell.State.DELETE
            addingSince != 0L -> if (repository.importsMany) FontActionCell.State.ADDING_MANY else FontActionCell.State.ADDING
            rows.isEmpty() -> FontActionCell.State.SINGLE
            else -> FontActionCell.State.ADD
        }
        if (state != action.state) action.show(state, animate)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (index in 0 until childCount) getChildAt(index).measure(exactly(width), unspecified)
        place(animate = animatesPlaces && width == measuredWidth)
        animatesPlaces = false
        setMeasuredDimension(width, (actionSlot.y + actionSlot.height).toInt())
    }

    private fun place(animate: Boolean) {
        var top = 0
        for (slot in rows) {
            slot.place(top, animate)
            top += slot.height + lineHeight
        }
        actionSlot.place(top, animate)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val top = slotOf(child)?.top ?: child.top
            child.layout(0, top, child.measuredWidth, top + child.measuredHeight)
        }
        updateHandleExclusion()
    }

    private fun slotOf(view: View): Slot? = if (view === action) actionSlot else rows.find { it.view === view }

    override fun onDraw(canvas: Canvas) {
        if (rows.isEmpty() && childCount == 1) return
        canvas.drawRect(0f, 0f, width.toFloat(), maxOf(0f, actionSlot.y), cardPaint)
        val lineLeft = if (isRtl) 0f else lineInset
        val lineRight = if (isRtl) width - lineInset else width.toFloat()
        for (slot in rows) {
            val top = slot.top + slot.height
            if (top < actionSlot.y) canvas.drawRect(lineLeft, top.toFloat(), lineRight, (top + lineHeight).toFloat(), linePaint)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) isIgnoringTouch = false
        if (isIgnoringTouch) return true
        track(event)
        if (drag != null) {
            onDragEvent(event)
            return true
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endPress()
        }
        return drag != null || super.dispatchTouchEvent(event)
    }

    private fun track(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) velocityTracker?.clear()
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.addRawMovement(event)
    }

    private fun onDown(event: MotionEvent) {
        pointerId = event.getPointerId(0)
        fingerY = event.rawY
        pressY = event.rawY
        pressed = rows.lastOrNull { event.y >= it.y && event.y < it.y + it.height && (it.view as FontRow).id != null }
        isHandlePress = pressed?.let { (it.view as FontRow).isOnHandle(event.x) } == true
        if (!isHandlePress) return
        parent?.requestDisallowInterceptTouchEvent(true)
        postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
    }

    private fun onMove(event: MotionEvent) {
        fingerY = rawY(event) ?: return
        if (isHandlePress && abs(fingerY - pressY) > touchSlop) pressed?.let(::lift)
    }

    private fun rawY(event: MotionEvent): Float? {
        val pointer = event.findPointerIndex(pointerId)
        return if (pointer < 0) null else event.rawY - event.y + event.getY(pointer)
    }

    private fun endPress() {
        removeCallbacks(hold)
        pressed = null
        isHandlePress = false
    }

    private fun onDragEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                fingerY = rawY(event) ?: return
                follow()
                startScrolling()
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) release()
            MotionEvent.ACTION_UP -> release()
            MotionEvent.ACTION_CANCEL -> cancelDrag()
        }
    }

    private fun fingerInCell(): Float {
        getLocationOnScreen(location)
        return fingerY - location[1]
    }

    private fun lift(slot: Slot): Boolean {
        if (drag != null || slot !in rows) return false
        endPress()
        val row = slot.view as FontRow
        slot.spring.cancel()
        drag = Drag(slot, row, rows, fingerInCell() - slot.y)
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        parent?.requestDisallowInterceptTouchEvent(true)
        setAncestorsClip(false)
        row.onLanded = { if (drag == null && rows.none { (it.view as FontRow).isLifted }) setAncestorsClip(true) }
        row.liftTo(1f)
        row.playHaptic(HapticFeedbackConstantsCompat.DRAG_START)
        updateAction(animate = true)
        delegate.onFontHeld(isHeld = true, isToggled = false)
        return true
    }

    private fun setAncestorsClip(clips: Boolean) {
        var parent = parent as? ViewGroup
        while (parent != null && parent !is ScrollView) {
            parent.clipChildren = clips
            parent = parent.parent as? ViewGroup
        }
    }

    private fun follow() {
        val drag = drag ?: return
        val slot = drag.slot
        val min = rows[1].top.toFloat()
        val max = actionSlot.top + maxOf(actionSlot.height - slot.height, (actionSlot.height - slot.height) / 2).toFloat()
        val wanted = fingerInCell() - drag.grab
        val pull = if (wanted > max) resist(wanted - max, slot.height) else 0f
        val y = when {
            wanted < min -> min - resist(min - wanted, slot.height)
            wanted > max -> max + pull * OVERPULL_TRAVEL
            else -> wanted
        }
        drag.row.squeezeTo(pull / slot.height)
        slot.offset = y - slot.top
        updateArmed(slot.center)
        if (!action.isArmed) reorder(slot)
    }

    private fun resist(distance: Float, dimension: Int) = (1f - 1f / (distance * RESISTANCE / dimension + 1f)) * dimension

    private fun updateArmed(center: Float) {
        val isArmed = if (action.isArmed) center >= actionSlot.top - disarmGap else center >= actionSlot.top
        if (isArmed == action.isArmed) return
        action.setArmed(isArmed)
        drag?.row?.shrink(isArmed)
        playHaptic(if (isArmed) HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_DEACTIVATE)
    }

    private fun reorder(slot: Slot) {
        val from = rows.indexOf(slot)
        var to = from
        while (to < rows.lastIndex && slot.y + slot.height > rows[to + 1].top + rows[to + 1].height / 2f) to++
        if (to == from) while (to > 1 && slot.y < rows[to - 1].top + rows[to - 1].height / 2f) to--
        if (to == from) return
        rows = ArrayList(rows).apply { add(to, removeAt(from)) }
        placeNow()
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < frequentTickInterval) return
        lastTick = now
        tick.perform()
    }

    private fun placeNow() {
        place(animate = true)
        for (slot in rows) slot.align()
        actionSlot.align()
        invalidate()
    }

    private fun release() {
        val drag = drag ?: return
        val id = drag.row.id ?: return
        val isDeleting = action.isArmed
        val velocity = velocityTracker?.let {
            it.computeCurrentVelocity(1000)
            it.getYVelocity(pointerId)
        } ?: 0f
        endDrag()
        if (isDeleting) {
            delete(id, drag.row.label)
            return
        }
        settle(drag.slot, velocity)
        repository.move(id, rows.indexOf(drag.slot) - 1)
    }

    private fun cancelDrag() {
        endPress()
        val drag = drag ?: return
        endDrag()
        isIgnoringTouch = true
        rows = drag.from
        placeNow()
        settle(drag.slot, 0f)
    }

    private fun endDrag() {
        val row = drag?.row ?: return
        delegate.onFontHeld(isHeld = false, isToggled = true)
        drag = null
        stopScrolling()
        action.setArmed(false)
        row.shrink(false)
        row.releaseSqueeze()
        row.liftTo(0f)
        updateAction(animate = true)
    }

    private fun settle(slot: Slot, velocity: Float) {
        val from = slot.offset
        val away = from == 0f || sign(velocity) == sign(from)
        val limit = if (away) settleOmega * E.toFloat() * maxSettleExtra else settleOmega * abs(from)
        slot.spring.value = from
        slot.spring.velocity = velocity.coerceIn(-limit, limit)
        slot.spring.animateTo(0f)
    }

    private fun scroller(): ScrollView? {
        var parent = parent
        while (parent != null && parent !is ScrollView) parent = parent.parent
        return parent as? ScrollView
    }

    private fun startScrolling() {
        if (isScrolling) return
        isScrolling = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopScrolling() {
        isScrolling = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val scroller = scroller()
        if (drag == null || scroller == null) return stopScrolling()
        val elapsed = if (lastFrame == 0L) 0f else ((frameTimeNanos - lastFrame) / 1e9f).coerceAtMost(MAX_FRAME)
        val speed = scrollSpeedAt(scroller)
        if (speed == 0f) return stopScrolling()
        lastFrame = frameTimeNanos
        val distance = (speed * elapsed).toInt()
        if (distance != 0) {
            val before = scroller.scrollY
            scroller.scrollBy(0, distance)
            if (scroller.scrollY == before) return stopScrolling()
            follow()
        } else if (elapsed > 0f) {
            lastFrame -= (elapsed * 1e9f).toLong()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun scrollSpeedAt(scroller: ScrollView): Float {
        scroller.getLocationOnScreen(location)
        val top = location[1]
        val bottom = top + scroller.height - (ViewCompat.getRootWindowInsets(this)?.navigationBars?.bottom ?: 0)
        getLocationOnScreen(location)
        val cellTop = location[1]
        val up = (top + scrollZone - fingerY) / scrollZone
        val down = (fingerY - bottom + scrollZone) / scrollZone
        return when {
            up > 0f && cellTop + rows[1].top < top + lineHeight -> -scrollSpeed * up.coerceAtMost(1f).let { it * it }
            down > 0f && cellTop + actionSlot.top + actionSlot.height > bottom - lineHeight -> scrollSpeed * down.coerceAtMost(1f).let { it * it }
            else -> 0f
        }
    }

    private fun updateHandleExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        exclusionRects.clear()
        val isRtl = isRtl
        val gestures = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.systemGestures())
        val gestureInset = (if (isRtl) gestures?.left else gestures?.right) ?: 0
        if (gestureInset > 0 && getLocalVisibleRect(visibleRect)) {
            getLocationOnScreen(location)
            val edge = (if (isRtl) gestureInset else rootView.width - gestureInset) - location[0]
            var remaining = exclusionLimit
            for (slot in rows.asReversed()) {
                val rect = Rect()
                if (remaining <= 0 || !(slot.view as FontRow).getHandleBounds(rect)) continue
                val isInside = if (isRtl) rect.left >= edge else rect.right <= edge
                if (isInside) continue
                rect.offset(0, slot.top)
                if (!rect.intersect(visibleRect)) continue
                if (rect.height() > remaining) rect.top = rect.bottom - remaining
                remaining -= rect.height()
                exclusionRects.add(rect)
            }
        }
        systemGestureExclusionRects = exclusionRects
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelDrag()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        repository.addListener(listener)
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        updateRows(animate = false)
        updateImporting()
    }

    override fun onDetachedFromWindow() {
        repository.removeListener(listener)
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        cancelDrag()
        repository.preview(null)
        removeCallbacks(showAdding)
        removeCallbacks(hideAdding)
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SETTLE_STIFFNESS = 700f
        const val MAX_SETTLE_EXTRA = 8f
        const val RESISTANCE = 0.15f
        const val OVERPULL_TRAVEL = 0.2f
        const val LINE_INSET = 16
        const val DISARM_GAP = 8f
        const val SCROLL_ZONE = 56f
        const val SCROLL_SPEED = 720f
        const val MAX_FRAME = 0.05f
        const val MAX_GESTURE_EXCLUSION = 200f
        const val FADE = 150L
        const val LEAVE_SCALE = 0.8f
        const val ADDING_DELAY = 100L
        const val ADDING_DURATION = 300L
    }
}
