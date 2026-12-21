package vadiole.unicode.ui.keyboard

import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import vadiole.unicode.ui.common.SpringAnimator
import kotlin.math.abs

internal class ResizeController(private val view: View, private val touchSlop: Int, private val host: Host) {
    interface Host {
        fun onLiveRowsChanged()
        fun onShownRowsChanged(rows: Int)
        fun onCommittedRowsChanged()
        fun storeRows(rows: Int)
        fun onDraggingChanged(dragging: Boolean)
        fun onResizeSettled()
    }

    var model = KeyboardRows(KeyboardRows.MIN_ROWS, KeyboardRows.MIN_ROWS, 0)
        private set
    var isResizing = false
        private set
    private var isSettling = false
    val isActive: Boolean
        get() = isResizing || isSettling
    val isDragging: Boolean
        get() = gesture == DRAGGING
    var committedRows = 0
        private set
    var liveRows = 0f
        private set
    var shownRows = 0
        private set
    private var storedTarget = 0
    private var isGrowPending = false

    private val rowsSpring = SpringAnimator(
        ROWS_STIFFNESS,
        minVisibleChange = 0.01f,
        onUpdate = { moveTo(it) },
        onEnd = { canceled -> if (!canceled) onRowsSettled() },
    )

    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var gesture = IDLE
    private var downX = 0f
    private var downY = 0f
    private var claimY = 0f
    private var startRows = 0f
    private var caughtSpring = false
    private var velocityTracker: VelocityTracker? = null

    fun enter(model: KeyboardRows, rows: Int) {
        if (isSettling) {
            isSettling = false
            isResizing = true
            return
        }
        this.model = model
        val start = rows.coerceIn(model.min, model.max)
        committedRows = start
        shownRows = start
        storedTarget = start
        liveRows = start.toFloat()
        isGrowPending = false
        rowsSpring.cancel()
        rowsSpring.value = liveRows
        rowsSpring.target = liveRows
        isResizing = true
    }

    fun exit(animate: Boolean) {
        if (!isActive) return
        if (gesture != IDLE) release(null)
        if (!animate) {
            rowsSpring.cancel()
            store(shownRows)
            val committed = committedRows != shownRows
            committedRows = shownRows
            liveRows = shownRows.toFloat()
            isGrowPending = false
            isResizing = false
            isSettling = false
            if (committed) host.onCommittedRowsChanged()
            host.onResizeSettled()
            return
        }
        if (!isResizing) return
        commit(shownRows)
        isResizing = false
        if (rowsSpring.isRunning) {
            isSettling = true
        } else {
            settleCommit()
            host.onResizeSettled()
        }
    }

    fun stepTo(rows: Int): Boolean {
        if (!isResizing || gesture == DRAGGING) return false
        val target = rows.coerceIn(model.min, model.max)
        if (target == shownRows) return false
        show(target)
        if (!rowsSpring.isRunning) rowsSpring.value = liveRows
        rowsSpring.animateTo(target.toFloat())
        commit(target)
        return true
    }

    fun step(direction: Int): Boolean {
        if (!stepTo(shownRows + direction)) return false
        KeyFeedback.step(view)
        return true
    }

    fun touchLift(): Float = model.touchLift(liveRows, committedRows)

    fun onTouchEvent(event: MotionEvent) {
        if (!isResizing && gesture == IDLE) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event)
            MotionEvent.ACTION_MOVE -> move(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) lift(event)
            MotionEvent.ACTION_UP -> lift(event)
            MotionEvent.ACTION_CANCEL -> release(event)
        }
    }

    private fun down(event: MotionEvent) {
        if (!isResizing) return
        pointerId = event.getPointerId(0)
        downX = rawX(event, 0)
        downY = rawY(event, 0)
        gesture = PENDING
        caughtSpring = rowsSpring.isRunning
        if (caughtSpring) rowsSpring.cancel()
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
    }

    private fun move(event: MotionEvent) {
        val index = event.findPointerIndex(pointerId)
        if (index < 0 || gesture == REJECTED) return
        velocityTracker?.addMovement(event)
        val y = rawY(event, index)
        if (gesture == PENDING) {
            val dx = abs(rawX(event, index) - downX)
            val dy = abs(y - downY)
            if (dx <= touchSlop && dy <= touchSlop) return
            if (dy <= dx) {
                gesture = REJECTED
                return
            }
            gesture = DRAGGING
            claimY = y
            startRows = liveRows
            host.onDraggingChanged(true)
            return
        }
        drag(startRows + (claimY - y) / model.rowHeight)
    }

    private fun drag(raw: Float) {
        val live = model.soften(raw)
        moveTo(live)
        val target = model.snapTarget(live, shownRows)
        if (target == shownRows) return
        show(target)
        KeyFeedback.step(view)
    }

    private fun lift(event: MotionEvent) {
        velocityTracker?.addMovement(event)
        release(event)
    }

    private fun release(event: MotionEvent?) {
        val wasDragging = gesture == DRAGGING
        val tracker = velocityTracker
        var velocity = 0f
        if (wasDragging && tracker != null && event != null && model.rowHeight > 0) {
            tracker.computeCurrentVelocity(1000)
            velocity = -tracker.getYVelocity(pointerId) / model.rowHeight
        }
        tracker?.recycle()
        velocityTracker = null
        pointerId = MotionEvent.INVALID_POINTER_ID
        gesture = IDLE
        if (wasDragging) {
            host.onDraggingChanged(false)
            settle(velocity)
            commit(shownRows)
        } else if (caughtSpring) {
            settle(0f)
        }
        caughtSpring = false
    }

    private fun settle(velocity: Float) {
        val target = shownRows.toFloat()
        rowsSpring.value = liveRows
        rowsSpring.velocity = KeyboardRows.settleVelocity(liveRows, target, velocity, ROWS_STIFFNESS)
        rowsSpring.animateTo(target)
    }

    private fun show(rows: Int) {
        shownRows = rows
        host.onShownRowsChanged(rows)
    }

    private fun moveTo(rows: Float) {
        if (rows == liveRows) return
        liveRows = rows
        host.onLiveRowsChanged()
    }

    private fun commit(target: Int) {
        store(target)
        isGrowPending = target > committedRows
        if (isGrowPending || target == committedRows) return
        committedRows = target
        host.onCommittedRowsChanged()
    }

    private fun store(target: Int) {
        if (target == storedTarget) return
        storedTarget = target
        host.storeRows(target)
    }

    private fun settleCommit() {
        if (!isGrowPending) return
        isGrowPending = false
        committedRows = shownRows
        host.onCommittedRowsChanged()
    }

    private fun onRowsSettled() {
        settleCommit()
        if (!isSettling) return
        isSettling = false
        host.onResizeSettled()
    }

    private fun rawX(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= 29) event.getRawX(index) else event.getX(index) + event.rawX - event.x

    private fun rawY(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= 29) event.getRawY(index) else event.getY(index) + event.rawY - event.y

    private companion object {
        const val ROWS_STIFFNESS = 700f
        const val IDLE = 0
        const val PENDING = 1
        const val DRAGGING = 2
        const val REJECTED = 3
    }
}
