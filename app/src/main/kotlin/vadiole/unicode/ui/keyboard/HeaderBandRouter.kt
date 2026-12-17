package vadiole.unicode.ui.keyboard

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

internal class HeaderBandRouter(private val root: View, private val touchSlop: Int, private val host: Host) {
    interface Host {
        fun routesHeaderBand(x: Float, y: Float): Boolean
        fun headerBandList(): RecyclerView
        fun isTitleClaimed(): Boolean
        fun dispatchNormally(event: MotionEvent): Boolean
    }

    private var route = NONE
    private var list: RecyclerView? = null
    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var pointerId = 0
    private var source = 0
    private var offsetX = 0f
    private var offsetY = 0f
    private val properties = arrayOf(MotionEvent.PointerProperties())
    private val coords = arrayOf(MotionEvent.PointerCoords())

    fun dispatch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) start(event)
        val handled = when (route) {
            WATCH -> watch(event)
            HELD -> hold(event)
            HEADER -> toHeader(event)
            LIST -> forward(event)
            else -> host.dispatchNormally(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) end()
        return handled
    }

    val isCatchingMotion: Boolean
        get() = route == HEADER

    val holdsGesture: Boolean
        get() = route == HELD || route == LIST

    fun cancel() {
        val target = list
        if (route == LIST && target != null) {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            target.onTouchEvent(event)
            event.recycle()
        }
        end()
    }

    private fun start(event: MotionEvent) {
        end()
        if (!host.routesHeaderBand(event.x, event.y)) return
        val target = host.headerBandList()
        list = target
        downTime = event.downTime
        downX = event.x
        downY = event.y
        pointerId = event.getPointerId(0)
        source = event.source
        if (target.scrollState != RecyclerView.SCROLL_STATE_IDLE) {
            target.stopScroll()
            route = HELD
        } else {
            route = WATCH
        }
    }

    private fun end() {
        route = NONE
        list = null
    }

    private fun watch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> route = NONE
            MotionEvent.ACTION_MOVE -> when (direction(event)) {
                VERTICAL -> if (!host.isTitleClaimed()) {
                    cancelHeader(event)
                    return toList(event)
                } else {
                    route = NONE
                }
                HORIZONTAL -> route = NONE
            }
        }
        return host.dispatchNormally(event)
    }

    private fun hold(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return true
        when (direction(event)) {
            VERTICAL -> return toList(event)
            HORIZONTAL -> {
                route = HEADER
                val down = obtainDown(0f, 0f)
                host.dispatchNormally(down)
                down.recycle()
                host.dispatchNormally(event)
            }
        }
        return true
    }

    private fun toHeader(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP || host.isTitleClaimed()) return host.dispatchNormally(event)
        cancelHeader(event)
        return true
    }

    private fun cancelHeader(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        host.dispatchNormally(cancel)
        cancel.recycle()
    }

    private fun toList(event: MotionEvent): Boolean {
        val target = list ?: return host.dispatchNormally(event)
        route = LIST
        offsetX = 0f
        offsetY = 0f
        var view: View = target
        while (view !== root) {
            val parent = view.parent as? View ?: break
            offsetX += view.left + view.translationX - parent.scrollX
            offsetY += view.top + view.translationY - parent.scrollY
            view = parent
        }
        val down = obtainDown(offsetX, offsetY)
        target.onTouchEvent(down)
        down.recycle()
        return forward(event)
    }

    private fun forward(event: MotionEvent): Boolean {
        val target = list ?: return true
        val copy = MotionEvent.obtain(event)
        copy.offsetLocation(-offsetX, -offsetY)
        target.onTouchEvent(copy)
        copy.recycle()
        return true
    }

    private fun obtainDown(shiftX: Float, shiftY: Float): MotionEvent =
        obtainFingerDown(downTime, pointerId, downX - shiftX, downY - shiftY, source, properties, coords)

    private fun direction(event: MotionEvent): Int {
        val index = event.findPointerIndex(pointerId)
        if (index < 0) return STILL
        return direction(event.getX(index) - downX, event.getY(index) - downY, touchSlop)
    }

    companion object {
        private const val NONE = 0
        private const val WATCH = 1
        private const val HELD = 2
        private const val HEADER = 3
        private const val LIST = 4

        const val STILL = 0
        const val VERTICAL = 1
        const val HORIZONTAL = 2

        fun direction(dx: Float, dy: Float, slop: Int): Int = when {
            dx * dx + dy * dy <= slop.toFloat() * slop -> STILL
            abs(dy) > abs(dx) -> VERTICAL
            else -> HORIZONTAL
        }
    }
}

internal fun obtainFingerDown(
    downTime: Long,
    pointerId: Int,
    x: Float,
    y: Float,
    source: Int,
    properties: Array<MotionEvent.PointerProperties> = arrayOf(MotionEvent.PointerProperties()),
    coords: Array<MotionEvent.PointerCoords> = arrayOf(MotionEvent.PointerCoords()),
): MotionEvent {
    properties[0].clear()
    properties[0].id = pointerId
    properties[0].toolType = MotionEvent.TOOL_TYPE_FINGER
    coords[0].clear()
    coords[0].x = x
    coords[0].y = y
    coords[0].pressure = 1f
    coords[0].size = 1f
    return MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 1, properties, coords, 0, 0, 1f, 1f, 0, 0, source, 0)
}
