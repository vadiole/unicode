package vadiole.unicode.ui.table.selector

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.animation.addListener
import androidx.core.graphics.withClip
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.exactly
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.mirrorX
import vadiole.unicode.ui.common.setBoundsRelative
import vadiole.unicode.ui.common.strongEaseOut
import vadiole.unicode.ui.table.FastScrollGestureRouter
import vadiole.unicode.ui.table.FastScrollView

internal object BlockSelectorGeometry {
    const val CORNER_RADIUS_DP = 16
    const val FLOATING_INSET_DP = 8f
    const val CONTENT_VERTICAL_PADDING_DP = 10
    const val ARROW_WIDTH_DP = 24f
    const val ARROW_HEIGHT_DP = 11f
    const val ARROW_OVERLAP_DP = 4f
    const val ARROW_TIP_RADIUS_DP = 2f
}

internal class BlockSelectorSurfaceView(
    context: Context,
    private val listView: BlockSelectorView,
    private val hasSearch: Boolean,
) : FrameLayout(context) {

    private val floatingInset = BlockSelectorGeometry.FLOATING_INSET_DP.dp(context)
    private val arrowWidth = BlockSelectorGeometry.ARROW_WIDTH_DP.dp(context)
    private val arrowHeight = BlockSelectorGeometry.ARROW_HEIGHT_DP.dp(context)
    private val arrowOverlap = BlockSelectorGeometry.ARROW_OVERLAP_DP.dp(context)
    private val topMargin = (arrowHeight - arrowOverlap).toInt()
    var anchorX = Float.NaN
    private val surfaceDrawable = FloatingSurfaceDrawable(
        context = context,
        pathProvider = FloatingSurfaceDrawable.squircleWithTopArrow(
            cornerRadius = BlockSelectorGeometry.CORNER_RADIUS_DP.dp(context),
            arrowWidth = arrowWidth,
            arrowHeight = arrowHeight,
            arrowOverlap = arrowOverlap,
            arrowTipRadius = BlockSelectorGeometry.ARROW_TIP_RADIUS_DP.dp(context),
            arrowCenterX = { mirrorX(anchorX) },
        ),
    )
    private val fastScrollView = FastScrollView(context, object : FastScrollView.Delegate {
        override fun onFastScrollStart() = listView.stopScroll()
        override fun onFastScroll(progress: Float, precisionLevel: Int) = listView.scrollToProgress(progress)
    }).apply {
        visibility = INVISIBLE
    }
    private val scrollerInset = 8.dp(context)
    private val header = BlockSearchHeader(
        context = context,
        topInset = topMargin + floatingInset.toInt(),
        onQueryChanged = { query ->
            listView.filter(query)
            emptyView.visibility = if (listView.isEmpty) VISIBLE else GONE
        },
        onSubmit = { listView.selectFirst() },
    )
    private val emptyView = TextView(context).apply {
        text = context.getString(R.string.search_no_results)
        setTextColor(context.getColor(R.color.windowTextSecondary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        gravity = Gravity.CENTER
        includeFontPadding = false
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = GONE
    }
    private val visibleFrame = Rect()
    private val location = IntArray(2)
    private val fitToKeyboard = ViewTreeObserver.OnGlobalLayoutListener { updateHeightLimit() }
    var onOverflowChanged: ((Int) -> Unit)? = null
    private var overflow = 0
    private var restingTop = 0
    var keyboardTop = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            updateHeightLimit()
        }
    private val fastScrollGestureRouter = FastScrollGestureRouter(this)
    private val endTouchInset: Int
        get() = ((context.resources.displayMetrics.widthPixels - listView.calculateWidth()) / 2).coerceIn(0, 16.dp(context))
    val windowWidth: Int
        get() = listView.calculateWidth() + endTouchInset
    private val clipPath = Path()
    private var showAnimator: ValueAnimator? = null
    private var showProgress = 0f
    private var isDismissAnimation = false

    init {
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(false)
        alpha = 0f
        addView(listView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(fastScrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        placeListUnderHeader()
        if (hasSearch) {
            if (listView.id == NO_ID) listView.id = generateViewId()
            header.traverseBefore(listView.id)
            addView(header)
            addView(emptyView)
            isFocusableInTouchMode = true
            descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        }
        listView.onScrollProgressChanged = { progress, canScroll ->
            fastScrollView.visibility = if (canScroll) VISIBLE else INVISIBLE
            fastScrollView.setScrollProgress(progress)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val surfaceOutline = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    surfaceDrawable.getOutline(outline)
                    outline.offset(-view.left, 0)
                }
            }
            listView.outlineProvider = surfaceOutline
            listView.clipToOutline = true
            fastScrollView.outlineProvider = surfaceOutline
            fastScrollView.clipToOutline = true
            header.outlineProvider = surfaceOutline
            header.clipToOutline = true
        }
    }

    fun resetSearch() = header.reset()

    private fun placeListUnderHeader() {
        val inset = floatingInset.toInt()
        header.measure(exactly(listView.calculateWidth() - 2 * inset), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        listView.setHeaderHeight(if (hasSearch) header.measuredHeight else topMargin + inset + BlockSelectorGeometry.CONTENT_VERTICAL_PADDING_DP.dp(context))
    }

    fun hideKeyboard() = header.hideKeyboard()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isFocusable = false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (hasSearch && event.action == KeyEvent.ACTION_DOWN && header.type(event)) || super.dispatchKeyEvent(event)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(fitToKeyboard)
    }

    private fun updateHeightLimit() {
        if (height == 0) return
        getWindowVisibleDisplayFrame(visibleFrame)
        getLocationOnScreen(location)
        if (overflow == 0) restingTop = location[1]
        val available = if (keyboardTop == Int.MAX_VALUE) Int.MAX_VALUE else keyboardTop - restingTop
        val overflow = (listView.minHeight - available).coerceIn(0, (restingTop - visibleFrame.top).coerceAtLeast(0))
        listView.heightLimit = if (available == Int.MAX_VALUE) available else available + overflow
        if (this.overflow != overflow) {
            this.overflow = overflow
            onOverflowChanged?.invoke(overflow)
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        fastScrollGestureRouter.onInterceptTouchEvent(event, fastScrollView)

    override fun onTouchEvent(event: MotionEvent): Boolean =
        fastScrollGestureRouter.onTouchEvent(event) || super.onTouchEvent(event)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val listWidth = listView.calculateWidth()
        val inset = floatingInset.toInt()
        placeListUnderHeader()
        listView.measure(widthMeasureSpec, heightMeasureSpec)
        val endTouchInset = endTouchInset
        val width = listView.measuredWidth + endTouchInset
        val height = listView.measuredHeight
        fastScrollView.setPaddingRelative(0, listView.paddingTop + scrollerInset, endTouchInset + inset, listView.paddingBottom + scrollerInset)
        fastScrollView.measure(exactly(width), exactly(height))
        emptyView.measure(exactly(listWidth - 2 * inset), exactly((height - listView.paddingTop - listView.paddingBottom).coerceAtLeast(0)))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val inset = floatingInset.toInt()
        val start = listView.left + inset
        header.layout(start, 0, start + header.measuredWidth, header.measuredHeight)
        emptyView.layout(start, listView.paddingTop, start + emptyView.measuredWidth, listView.paddingTop + emptyView.measuredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        setShowProgress(showProgress, isDismissAnimation)
    }

    override fun onDraw(canvas: Canvas) = surfaceDrawable.draw(canvas)

    override fun dispatchDraw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            super.dispatchDraw(canvas)
            return
        }

        if (clipPath.isEmpty) return
        canvas.withClip(clipPath) {
            super.dispatchDraw(canvas)
        }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(fitToKeyboard)
        fastScrollGestureRouter.cancel()
        cancelShowAnimator()
        super.onDetachedFromWindow()
    }

    fun show() = animateShow(1f, dismiss = false)

    fun dismiss(onEnd: () -> Unit) = animateShow(0f, dismiss = true, onEnd)

    private fun animateShow(target: Float, dismiss: Boolean, onEnd: () -> Unit = {}) {
        cancelShowAnimator()
        setShowProgress(showProgress, dismiss)

        val animator = ValueAnimator.ofFloat(showProgress, target)
        showAnimator = animator
        animator.apply {
            duration = 300
            interpolator = strongEaseOut
            addUpdateListener { animator ->
                setShowProgress(animator.animatedValue as Float, dismiss)
            }
            addListener(onEnd = {
                if (showAnimator === animator) {
                    showAnimator = null
                    onEnd()
                }
            })
            start()
        }
    }

    private fun cancelShowAnimator() {
        showAnimator?.let { animator ->
            animator.removeAllListeners()
            animator.removeAllUpdateListeners()
            animator.cancel()
        }
        showAnimator = null
    }

    private fun setShowProgress(progress: Float, dismiss: Boolean) {
        showProgress = progress
        isDismissAnimation = dismiss

        val actualProgress = 1f - progress
        alpha = progress
        translationY = -8.dp(context).toFloat() * actualProgress

        if (width <= 0 || height <= 0) {
            surfaceDrawable.setBounds(0, 0, 0, 0)
            invalidateClipOutline()
            invalidate()
            return
        }

        val clipModifier = if (dismiss) 0.1f else 1f
        val surfaceWidth = listView.measuredWidth.toFloat()
        val originX = if (anchorX.isNaN()) surfaceWidth / 2f else anchorX.coerceIn(floatingInset, surfaceWidth - floatingInset)
        val horizontalShrink = 0.8f * actualProgress * clipModifier
        val topOffset = 12.dp(context).toFloat() * actualProgress
        val bottomOffset = height * 0.9f * actualProgress * clipModifier
        val start = floatingInset + (originX - floatingInset) * horizontalShrink
        val end = surfaceWidth - floatingInset - (surfaceWidth - floatingInset - originX) * horizontalShrink
        val top = topMargin + floatingInset + topOffset
        val bottom = height - floatingInset - bottomOffset

        surfaceDrawable.setBoundsRelative(
            this,
            start.toInt(),
            top.toInt(),
            end.toInt(),
            bottom.toInt()
        )
        invalidateClipOutline()
        invalidate()
    }

    private fun invalidateClipOutline() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listView.invalidateOutline()
            fastScrollView.invalidateOutline()
            header.invalidateOutline()
        } else {
            surfaceDrawable.copySurfacePath(clipPath)
        }
    }
}
