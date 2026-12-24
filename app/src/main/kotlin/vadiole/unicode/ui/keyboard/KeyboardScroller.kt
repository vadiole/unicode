package vadiole.unicode.ui.keyboard

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.table.TableView
import kotlin.math.abs

class KeyboardScroller(private val list: TableView, private val host: Host) : RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {
    interface Host {
        fun canScrub(): Boolean
        fun canGrab(): Boolean
        fun toThumb(listProgress: Float): Float
        fun toList(thumbProgress: Float): Float
        fun onScrubLanded()
    }

    private val context = list.context
    private val thumbWidth = THUMB_WIDTH.dp(context)
    private val thumbHeight = THUMB_HEIGHT.dp(context)
    private val edgeInset = EDGE_INSET.dp(context)
    private val trackInset = TRACK_INSET.dp(context)
    private val grabWidth = GRAB_WIDTH.dp(context)
    private val grabHeight = GRAB_HEIGHT.dp(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.windowTextPrimary) }
    private val debugPaint by lazy(LazyThreadSafetyMode.NONE) { Paint().apply { color = DEBUG_COLOR } }
    private val thumb = RectF()
    private val exclusion = Rect()
    private val exclusions = listOf(exclusion)
    private var isExcluding = false
    private var progress = 0f
    private var shown = 0f
    private var grip = 0f
    private var isWatching = false
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var grabOffset = 0f
    private var isScrollPending = false
    private val applyScroll = Runnable {
        isScrollPending = false
        list.scrollToProgress(host.toList(progress), precisionLevel = 2)
        if (!isDragging) list.doOnPreDraw { host.onScrubLanded() }
    }
    private val hide = Runnable { fade(shownAnimator, shown, 0f, HIDE_MS) }
    private val shownAnimator = animator { shown = it }
    private val gripAnimator = animator { grip = it }

    var isEnabled = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) reset()
        }

    var isDragging = false
        private set

    init {
        list.addItemDecoration(this)
        list.addOnItemTouchListener(this)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (!isEnabled || isDragging || !host.canScrub()) return
                val isMoving = dy != 0 && recyclerView.scrollState != RecyclerView.SCROLL_STATE_IDLE
                if (!isMoving && shown == 0f) return
                progress = host.toThumb(list.getScrollProgress())
                if (isMoving) show()
                updateExclusion()
                list.invalidate()
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE && !isDragging && shown > 0f) hideLater()
            }
        })
    }

    fun reset() {
        list.removeCallbacks(hide)
        list.removeCallbacks(applyScroll)
        isScrollPending = false
        shownAnimator.cancel()
        gripAnimator.cancel()
        isWatching = false
        isDragging = false
        shown = 0f
        grip = 0f
        updateExclusion()
        list.invalidate()
    }

    private fun animator(set: (Float) -> Unit) = ValueAnimator().apply {
        interpolator = LinearInterpolator()
        addUpdateListener {
            set(it.animatedValue as Float)
            updateExclusion()
            list.invalidate()
        }
    }

    private fun fade(animator: ValueAnimator, from: Float, to: Float, duration: Long) {
        animator.cancel()
        if (from == to) return
        animator.setFloatValues(from, to)
        animator.duration = (duration * abs(to - from)).toLong()
        animator.start()
    }

    private fun show() {
        list.removeCallbacks(hide)
        shownAnimator.cancel()
        shown = 1f
    }

    private fun hideLater() {
        list.removeCallbacks(hide)
        list.postDelayed(hide, HIDE_DELAY_MS)
    }

    private fun trackTop(): Int = list.paddingTop + trackInset

    private fun travel(): Int = list.height - list.paddingBottom - trackInset - trackTop() - thumbHeight

    private fun placeThumb(): Boolean {
        val travel = travel()
        if (travel <= 0) return false
        val right = (list.width - edgeInset).toFloat()
        val top = trackTop() + travel * progress
        thumb.set(right - thumbWidth, top, right, top + thumbHeight)
        return true
    }

    private fun isOnThumb(x: Float, y: Float): Boolean =
        placeThumb() && x >= list.width - grabWidth && abs(y - thumb.centerY()) <= grabHeight / 2f

    private fun updateExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val isGrabbable = shown >= GRABBABLE && placeThumb()
        if (!isGrabbable) {
            if (!isExcluding) return
            isExcluding = false
            list.systemGestureExclusionRects = emptyList()
            return
        }
        val top = thumb.centerY().toInt() - grabHeight / 2
        val left = list.width - grabWidth
        if (isExcluding && exclusion.top == top && exclusion.left == left) return
        exclusion.set(left, top, list.width, top + grabHeight)
        isExcluding = true
        list.systemGestureExclusionRects = exclusions
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (shown <= 0f || !placeThumb()) return
        paint.alpha = (255 * shown * (IDLE_ALPHA + (ACTIVE_ALPHA - IDLE_ALPHA) * grip)).toInt()
        canvas.drawRoundRect(thumb, thumbWidth / 2f, thumbWidth / 2f, paint)
        if (!list.showsLayoutBounds) return
        val center = thumb.centerY()
        canvas.drawRect((list.width - grabWidth).toFloat(), center - grabHeight / 2f, list.width.toFloat(), center + grabHeight / 2f, debugPaint)
    }

    override fun onInterceptTouchEvent(recyclerView: RecyclerView, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isWatching = shown >= GRABBABLE && host.canGrab() && isOnThumb(event.x, event.y)
                pointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> if (isWatching) {
                val index = event.findPointerIndex(pointerId)
                if (index < 0) return false
                val dx = event.getX(index) - downX
                val dy = event.getY(index) - downY
                if (dx * dx + dy * dy <= touchSlop.toFloat() * touchSlop) return false
                isWatching = false
                if (abs(dy) <= abs(dx)) return false
                isDragging = true
                grabOffset = event.getY(index) - thumb.centerY()
                show()
                fade(gripAnimator, grip, 1f, GRIP_MS)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isWatching = false
        }
        return false
    }

    override fun onTouchEvent(recyclerView: RecyclerView, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointerId)
                if (index >= 0) dragTo(event.getY(index) - grabOffset)
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) endDrag()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) isWatching = false
    }

    private fun dragTo(centerY: Float) {
        val travel = travel()
        if (!isDragging || travel <= 0) return
        progress = ((centerY - thumbHeight / 2f - trackTop()) / travel).coerceIn(0f, 1f)
        if (!isScrollPending) {
            isScrollPending = true
            list.postOnAnimation(applyScroll)
        }
        updateExclusion()
        list.invalidate()
    }

    private fun endDrag() {
        if (!isDragging) return
        isDragging = false
        fade(gripAnimator, grip, 0f, GRIP_MS)
        hideLater()
    }

    private companion object {
        const val THUMB_WIDTH = 4
        const val THUMB_HEIGHT = 36
        const val EDGE_INSET = 2
        const val TRACK_INSET = 4
        const val GRAB_WIDTH = 24
        const val GRAB_HEIGHT = 48
        const val IDLE_ALPHA = 0.3f
        const val ACTIVE_ALPHA = 0.55f
        const val GRABBABLE = 0.5f
        const val GRIP_MS = 120L
        const val HIDE_MS = 250L
        const val HIDE_DELAY_MS = 1500L
        const val DEBUG_COLOR = 0x4000C853
    }
}
