package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import vadiole.unicode.ui.keyboard.BlockRoll
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sign
import kotlin.math.sin

class TitleRoll(private val view: View, private val host: Host) {
    interface Delegate {
        fun canRoll(byTouch: Boolean): Boolean
        fun sectionCount(): Int
        fun startIndex(): Int
        fun nameAt(index: Int): String
        fun onRollStart(): Int
        fun onRollCommit(index: Int)
        fun onRollLand(index: Int)
    }

    interface Host {
        val rollDelegate: Delegate?
        val rollTitle: String
        fun canRollFrom(x: Float): Boolean
        fun pressTouch(event: MotionEvent): Boolean
        fun onRollClaimed()
        fun onRollRest()
        fun onRollTick()
        fun fitUnit(slot: Int, name: String)
        fun clipDrum(canvas: Canvas)
        fun drawUnit(canvas: Canvas, slot: Int, alpha: Int)
    }

    private val roll = BlockRoll()
    private var state = NONE
    private var activeId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var rollStart = 0
    private var rollStartTitle = ""
    private var shownPosition = 0f
    private var isSettling = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
    private val stepHeight = BlockRoll.STEP_DP.dp(view.context)
    private val unitIndex = intArrayOf(-1, -1)
    private var unitBase = Int.MIN_VALUE
    private val settleSpring by lazy(LazyThreadSafetyMode.NONE) {
        SpringAnimator(
            BlockRoll.SETTLE_STIFFNESS,
            minVisibleChange = SETTLE_VISIBLE_CHANGE,
            onUpdate = { setPosition(it) },
            onEnd = { canceled -> if (!canceled) rest() },
        )
    }

    val isRolling: Boolean
        get() = state == ACTIVE
    val showsDrum: Boolean
        get() = state == ACTIVE || isSettling || slideDirection != 0
    private var slideDirection = 0
    private var drift = 0f
    private var drawnPosition = 0f

    fun startSlide(from: String, to: String, direction: Int) {
        end()
        if (direction == 0 || from == to) return
        slideDirection = direction
        clearUnits()
        host.fitUnit(0, from)
        host.fitUnit(1, to)
        host.onRollClaimed()
        shownPosition = 0f
        view.invalidate()
    }

    fun slideTo(progress: Float) {
        if (slideDirection == 0) return
        shownPosition = progress * slideDirection
        view.invalidate()
    }

    fun endSlide() {
        if (slideDirection == 0) return
        slideDirection = 0
        rest()
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) startGesture(event)
        val handled = when (state) {
            NONE -> host.pressTouch(event)
            WATCH -> watch(event)
            ACTIVE -> rollWith(event)
            else -> {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) state = NONE
                true
            }
        }
        val isDeciding = state == WATCH && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
        if (state != ACTIVE && !isDeciding) resumeSettle()
        return handled
    }

    private fun startGesture(event: MotionEvent) {
        endSlide()
        if (isSettling) settleSpring.cancel()
        state = NONE
        val delegate = host.rollDelegate ?: return
        if (!host.canRollFrom(event.x) || !delegate.canRoll(byTouch = true)) return
        activeId = event.getPointerId(0)
        downX = event.x
        downY = event.y
        state = WATCH
    }

    private fun watch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelPress(event)
                state = IGNORED
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activeId)
                if (index < 0) return true
                val dx = event.getX(index) - downX
                val dy = event.getY(index) - downY
                if (dx * dx + dy * dy > touchSlop.toFloat() * touchSlop) {
                    if (abs(dy) > abs(dx) && claim(event, index)) return true
                    cancelPress(event)
                    state = IGNORED
                    return true
                }
            }
        }
        return host.pressTouch(event)
    }

    private fun claim(event: MotionEvent, index: Int): Boolean {
        val delegate = host.rollDelegate ?: return false
        if (!host.canRollFrom(downX) || !delegate.canRoll(byTouch = true)) return false
        val count = delegate.onRollStart()
        if (count < 2) return false
        cancelPress(event)
        view.jumpDrawablesToCurrentState()
        view.parent?.requestDisallowInterceptTouchEvent(true)
        host.onRollClaimed()
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.clear()
        tracker.addMovement(event)
        rollStart = delegate.startIndex().coerceIn(0, count - 1)
        rollStartTitle = host.rollTitle
        if (isSettling && count == roll.count && rollStart == roll.index) roll.start(count, rollStart, shownPosition) else roll.start(count, rollStart)
        isSettling = false
        lastY = event.getY(index)
        clearUnits()
        state = ACTIVE
        setPosition(roll.drawPosition)
        return true
    }

    private fun rollWith(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                end()
                return true
            }
            MotionEvent.ACTION_MOVE -> drag(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == activeId) lift(event, event.actionIndex)
            MotionEvent.ACTION_UP -> lift(event, event.actionIndex)
            MotionEvent.ACTION_CANCEL -> end()
        }
        return true
    }

    private fun drag(event: MotionEvent) {
        val index = event.findPointerIndex(activeId)
        if (index < 0) return
        val tracker = velocityTracker ?: return
        tracker.addMovement(event)
        val y = event.getY(index)
        val dy = y - lastY
        lastY = y
        if (roll.drag(BlockRoll.steps(dy, stepHeight))) {
            host.rollDelegate?.onRollCommit(roll.index)
            host.onRollTick()
        }
        setPosition(roll.drawPosition)
    }

    private fun lift(event: MotionEvent, index: Int) {
        val tracker = velocityTracker
        tracker?.addMovement(event)
        tracker?.computeCurrentVelocity(1000)
        val velocity = -(tracker?.getYVelocity(activeId) ?: 0f) / stepHeight
        val x = event.getX(index)
        val y = event.getY(index)
        val isTap = roll.isTap() && x >= 0f && x <= view.width && y >= 0f && y <= view.height
        val from = roll.drawPosition
        val settleVelocity = roll.releaseVelocity(velocity)
        roll.land()
        isSettling = true
        state = if (event.actionMasked == MotionEvent.ACTION_UP) NONE else IGNORED
        if (roll.committedThisGesture) host.rollDelegate?.onRollLand(roll.index)
        settle(from, settleVelocity)
        if (isTap) view.performClick()
    }

    private fun settle(from: Float, velocity: Float) {
        val target = roll.index.toFloat()
        if (from == target) {
            rest()
            return
        }
        val spring = settleSpring
        spring.value = from
        spring.velocity = velocity
        spring.animateTo(target)
    }

    private fun resumeSettle() {
        if (isSettling && !settleSpring.isRunning) settle(shownPosition, 0f)
    }

    fun finishSettle() {
        if (!isSettling) return
        settleSpring.cancel()
        rest()
    }

    fun end() {
        endSlide()
        finishSettle()
        if (state == WATCH) state = NONE
        if (state != ACTIVE) return
        state = IGNORED
        roll.land()
        if (roll.committedThisGesture) host.rollDelegate?.onRollLand(roll.index)
        rest()
    }

    private fun rest() {
        isSettling = false
        host.onRollRest()
        view.invalidate()
    }

    private fun cancelPress(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        host.pressTouch(cancel)
        cancel.recycle()
    }

    private fun setPosition(position: Float) {
        shownPosition = position
        refreshUnits()
        view.invalidate()
    }

    fun onSizeChanged() {
        clearUnits()
        if (slideDirection != 0) endSlide() else if (showsDrum) refreshUnits()
    }

    private fun refreshUnits() {
        val base = floor(shownPosition).toInt()
        if (base == unitBase) return
        unitBase = base
        fillUnit(base, base)
        fillUnit(base + 1, base)
    }

    private fun fillUnit(index: Int, base: Int) {
        if (index !in 0 until roll.count || slotOf(index) >= 0) return
        val slot = if (unitIndex[0] == base || unitIndex[0] == base + 1) 1 else 0
        unitIndex[slot] = index
        host.fitUnit(slot, if (index == rollStart) rollStartTitle else host.rollDelegate?.nameAt(index).orEmpty())
    }

    private fun clearUnits() {
        drift = 0f
        drawnPosition = shownPosition
        unitIndex.fill(-1)
        unitBase = Int.MIN_VALUE
    }

    private fun slotOf(index: Int): Int {
        for (slot in unitIndex.indices) if (unitIndex[slot] == index) return slot
        return -1
    }

    fun draw(canvas: Canvas) {
        drift = (drift + (shownPosition - drawnPosition) / DRIFT_STEPS).coerceIn(-1f, 1f)
        drawnPosition = shownPosition
        val save = canvas.save()
        host.clipDrum(canvas)
        if (slideDirection != 0) {
            drawSlot(canvas, 0, -shownPosition)
            drawSlot(canvas, 1, slideDirection - shownPosition)
        } else {
            val base = floor(shownPosition).toInt()
            drawUnit(canvas, base)
            drawUnit(canvas, base + 1)
        }
        canvas.restoreToCount(save)
    }

    private fun drawUnit(canvas: Canvas, index: Int) {
        val slot = if (index in 0 until roll.count) slotOf(index) else -1
        if (slot >= 0) drawSlot(canvas, slot, index - shownPosition)
    }

    private fun drawSlot(canvas: Canvas, slot: Int, offset: Float) {
        val radius = view.height / 2f
        val angle = BlockRoll.drumAngle(offset, stepHeight, radius)
        val facing = cos(angle)
        val leaving = (-sign(offset) * drift).coerceIn(0f, 1f)
        val gone = ((abs(offset) - LEAVE_START) / (LEAVE_END - LEAVE_START)).coerceIn(0f, 1f)
        val shown = (facing * facing * (1f - leaving * gone * gone * (3f - 2f * gone)) * 255).toInt()
        if (shown <= 0) return
        val save = canvas.save()
        canvas.translate(0f, radius + radius * sin(angle))
        canvas.scale(1f, facing)
        canvas.translate(0f, -radius)
        host.drawUnit(canvas, slot, shown)
        canvas.restoreToCount(save)
    }

    fun detach() {
        end()
        state = NONE
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private companion object {
        const val NONE = 0
        const val WATCH = 1
        const val ACTIVE = 2
        const val IGNORED = 3
        const val SETTLE_VISIBLE_CHANGE = 0.005f
        const val DRIFT_STEPS = 0.15f
        const val LEAVE_START = 0.1f
        const val LEAVE_END = 0.6f
    }
}
