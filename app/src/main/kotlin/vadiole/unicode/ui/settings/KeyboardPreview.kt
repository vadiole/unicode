package vadiole.unicode.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.ceil
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.Tasks
import vadiole.unicode.data.Threads
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.keyboard.KeyboardSurfaces
import vadiole.unicode.ui.settings.PreviewScript.ALMOST_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.NOT_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.STILL_T

@SuppressLint("ViewConstructor")
class KeyboardPreview(context: Context, private val tasks: Tasks, hasStar: Boolean) : FrameLayout(context) {
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val screen = PreviewScreen(context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = 1f }), hasStar)
    private val bezel = BEZEL.dp(context)
    private val fadeHeight = FADE.dp(context).toFloat()
    private val clipPath = Path()
    private val ringPath = Path()
    private val ringInner = Path()
    private val pathRect = RectF()
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.deviceFrame) }
    private val fadePaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = LinearGradient(0f, 0f, 0f, fadeHeight, FADE_ALPHAS, FADE_STOPS, Shader.TileMode.CLAMP)
    }
    private val frame = screen.frame
    private var shownDotAlpha = 0f
    private var rampFrom = 0f
    private var rampStart = 0L
    private var t = 0f
    private var wrapsLeft = WRAPS
    private var sentCount = 0
    private var isLast = false
    private var isFinished = false
    private var isImeVisible = false
    private val hasNames: Boolean
        get() = screen.names[NOT_EQUAL] != null && screen.names[ALMOST_EQUAL] != null
    private var namesTask: Tasks.Task? = null
    private var passFrom = 0f
    private var passStart = 0L
    private var isCanceling = false
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = PreviewScript.DURATION
        interpolator = LinearInterpolator()
        addUpdateListener { onTime(it.animatedFraction * PreviewScript.DURATION) }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (isCanceling) return
                onPassEnd()
            }
        })
    }
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener {
        if (isStillForced) finish() else updatePlayback()
    }

    private val isStillForced: Boolean
        get() = !animatorsEnabled || accessibility.isTouchExplorationEnabled

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        setWillNotDraw(false)
        addView(screen, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        screen.pivotX = 0f
        screen.pivotY = 0f
        contentDescription = context.getString(R.string.keyboard_setup_intro)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = ImageView::class.java.name
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (visible != isImeVisible) {
                isImeVisible = visible
                updatePlayback()
            }
            insets
        }
        if (isStillForced) finish()
    }

    private val visibleRect = Rect()
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { updatePlayback() }
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { updatePlayback() }

    fun saveState(out: Bundle) {
        out.putBoolean(KEY_FINISHED, isFinished)
        out.putFloat(KEY_TIME, t)
        out.putInt(KEY_WRAPS, wrapsLeft)
        out.putBoolean(KEY_LAST, isLast)
        out.putInt(KEY_SENT, sentCount)
    }

    fun restoreState(state: Bundle) {
        if (!state.containsKey(KEY_FINISHED)) return
        sentCount = state.getInt(KEY_SENT)
        if (state.getBoolean(KEY_FINISHED)) {
            finish()
            return
        }
        t = state.getFloat(KEY_TIME)
        wrapsLeft = state.getInt(KEY_WRAPS, WRAPS)
        isLast = state.getBoolean(KEY_LAST)
    }

    fun replay() {
        if (isStillForced) return
        wrapsLeft = WRAPS
        isLast = false
        rampFrom = shownDotAlpha
        rampStart = SystemClock.uptimeMillis()
        if (isFinished) {
            isFinished = false
            t = STILL_T
        }
        updatePlayback()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setLayerType(LAYER_TYPE_HARDWARE, null)
        KeyboardSurfaces.load(context)
        screen.refreshSurfaces()
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        if (!hasNames) loadNames()
        if (isStillForced) finish() else updatePlayback()
    }

    override fun onDetachedFromWindow() {
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        namesTask?.cancel()
        stop()
        setLayerType(LAYER_TYPE_NONE, null)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updatePlayback()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        updatePlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) updatePlayback()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val scale = screenWidth(context, width) / PreviewScreen.WIDTH.dp(context).toFloat()
        screen.scaleX = scale
        screen.scaleY = scale
        measureChild(screen, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, ceil(screen.measuredHeight * scale).toInt() + bezel)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val screenWidth = screenWidth(context, width)
        val screenLeft = (width - screenWidth) / 2
        screen.layout(screenLeft, 0, screenLeft + screen.measuredWidth, screen.measuredHeight)
        val screenBottom = (height - bezel).toFloat()
        val outer = OUTER_RADIUS.dp(context).toFloat()
        val inner = outer - bezel
        clipPath.rewind()
        pathRect.set(screenLeft.toFloat(), -inner, (screenLeft + screenWidth).toFloat(), screenBottom)
        clipPath.addSquircle(pathRect, inner)
        ringPath.rewind()
        pathRect.set((screenLeft - bezel).toFloat(), -outer, (screenLeft + screenWidth + bezel).toFloat(), height.toFloat())
        ringPath.addSquircle(pathRect, outer)
        val overlap = OVERLAP.dp(context)
        ringInner.rewind()
        pathRect.set(screenLeft + overlap, -inner, screenLeft + screenWidth - overlap, screenBottom - overlap)
        ringInner.addSquircle(pathRect, inner - overlap)
        ringPath.op(ringInner, Path.Op.DIFFERENCE)
        render(t, isLast || isFinished)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onInterceptHoverEvent(event: MotionEvent): Boolean = true

    override fun dispatchDraw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
        canvas.drawPath(ringPath, ringPaint)
        canvas.drawRect(0f, 0f, width.toFloat(), fadeHeight, fadePaint)
    }

    private fun loadNames() {
        val storage = UnicodeApp.unicodeStorage
        val targets = intArrayOf(NOT_EQUAL, ALMOST_EQUAL)
        namesTask = tasks.start(Threads.storage, {
            Array(targets.size) { storage.getCharObj(CodePoint(PreviewScript.CODE_POINTS[targets[it]])) }
        }) { names ->
            for (index in targets.indices) screen.names[targets[index]] = names[index]
            if (!hasNames) return@start
            screen.resetBeat()
            render(t, isLast || isFinished)
            updatePlayback()
        }
    }

    private fun updatePlayback() {
        val canPlay = isAttachedToWindow && windowVisibility == VISIBLE && hasWindowFocus() && isShown && !isImeVisible &&
            hasNames && !isFinished && !isFolding() && !isStillForced && getLocalVisibleRect(visibleRect)
        if (canPlay && !animator.isStarted) {
            startPass(t)
        } else if (!canPlay && animator.isStarted) {
            stop()
        }
    }

    private fun isFolding(): Boolean = ((parent as? FoldBox)?.fraction ?: 1f) < 1f

    private fun startPass(from: Float) {
        rampFrom = shownDotAlpha
        rampStart = SystemClock.uptimeMillis()
        passFrom = from
        passStart = rampStart
        animator.setCurrentFraction(from / PreviewScript.DURATION)
        if (!isFinished && !isFolding()) animator.start()
    }

    private fun stop() {
        if (!animator.isStarted) return
        isCanceling = true
        animator.cancel()
        isCanceling = false
    }

    private fun onTime(value: Float) {
        if (isLast && value >= STILL_T) {
            finish()
            return
        }
        if (isFolding()) {
            stop()
            return
        }
        t = value
        render(t, isLast)
    }

    private fun onPassEnd() {
        sentCount = minOf(sentCount + 1, MAX_SENT)
        val elapsed = SystemClock.uptimeMillis() - passStart
        if (isLast || elapsed < (PreviewScript.DURATION - passFrom) / MIN_PASS_SHARE) {
            finish()
            return
        }
        wrapsLeft--
        if (wrapsLeft <= 0) isLast = true
        t = 0f
        startPass(0f)
    }

    private fun finish() {
        stop()
        isFinished = true
        t = STILL_T
        render(STILL_T, true)
    }

    private fun render(time: Float, last: Boolean) {
        PreviewScript.frame(time, last, screen.targets, frame)
        val ramp = PreviewScript.decelerate(((SystemClock.uptimeMillis() - rampStart) / RAMP.toFloat()).coerceIn(0f, 1f))
        shownDotAlpha = rampFrom + (frame.dotAlpha - rampFrom) * ramp
        screen.show(shownDotAlpha, sentCount, animateMenu = animatorsEnabled && !isFinished)
    }

    companion object {
        private const val WRAPS = 2
        private const val MAX_SENT = 3
        private const val KEY_FINISHED = "preview.finished"
        private const val KEY_TIME = "preview.time"
        private const val KEY_WRAPS = "preview.wraps"
        private const val KEY_LAST = "preview.last"
        private const val KEY_SENT = "preview.sent"
        private const val SCREEN_WIDTH = 244
        private const val MIN_SCREEN_WIDTH = 180
        private const val BEZEL = 3
        private const val OUTER_RADIUS = 30
        private const val OVERLAP = 0.5f
        private const val FADE = 38
        private const val RAMP = 120L
        private const val MIN_PASS_SHARE = 4
        private val FADE_ALPHAS = intArrayOf(0x00000000, 0x0F000000, 0x33000000, 0x6B000000, 0xA8000000.toInt(), 0xD9000000.toInt(), 0xFF000000.toInt())
        private val FADE_STOPS = floatArrayOf(0f, 0.17f, 0.33f, 0.5f, 0.67f, 0.83f, 1f)

        private fun screenWidth(context: Context, stageWidth: Int): Int = minOf(SCREEN_WIDTH.dp(context), stageWidth - 2 * BEZEL.dp(context))

        fun fits(context: Context, stageWidth: Int): Boolean = screenWidth(context, stageWidth) >= MIN_SCREEN_WIDTH.dp(context)
    }
}
