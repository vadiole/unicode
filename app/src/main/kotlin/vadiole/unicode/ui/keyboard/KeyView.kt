package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.PressFade
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.borderWidth
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.sp
import kotlin.math.roundToInt

class KeyView(
    context: Context,
    icon: Drawable? = null,
    label: String? = null,
    private val repeats: Boolean = false,
    private val letter: Boolean = false,
    private val labelSize: Float = TEXT_SECONDARY,
    @ColorRes labelColor: Int = R.color.windowTextSecondary,
    private val flat: Boolean = false,
    private val standalone: Boolean = false,
    private val insets: Rect = Rect(),
    private val extendLeft: Float = 0f,
    private val extendRight: Float = 0f,
    private val roll: KeyRoll? = null,
    private val preview: KeyPreview? = null,
    private val firesOnUp: Boolean = true,
    private val flushable: Boolean = true,
    private val holdDelay: Long = KeyTiming.hold(),
    private val holdHaptic: Boolean = true,
    private val firesAfterHold: Boolean = false,
    private val onPress: () -> Unit,
    private val onHold: (() -> Unit)? = null,
) : View(context), Rollable {
    var onDown: (() -> Unit)? = null
    var onRelease: (() -> Unit)? = null
    var onAccessibilityClick: (() -> Unit)? = null
    var onHoldEnd: (() -> Unit)? = null
    var onAccessibilityFocusCleared: (() -> Unit)? = null
    var dragTracker: DragTracker? = null
    var touchX = 0f
        private set
    var touchY = 0f
        private set
    val isHolding: Boolean
        get() = isHeld && isPressed
    private var tracker: HoldTracker? = null
    private val iconSize = 24.dp(context)
    private var icon: Drawable? = null
    private var iconRes = 0
    private var previousIcon: Drawable? = null
    private var previousIconRes = 0
    private val iconMorph = IconMorph()
    private var iconSpring: SpringAnimator? = null
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val inkBounds = Rect()
    private var inkTarget = -1f
    private var current = LabelSlot()
    private var previous = LabelSlot()
    private var morph = 1f
    private var currentFrom = 1f
    private var previousFrom = 0f
    val label: String?
        get() = current.text
    val currentTag: Int
        get() = current.tag
    val previousTag: Int
        get() = previous.tag
    val isCrossfading: Boolean
        get() = morph < 1f && previousFrom > 0f
    private val shapeRect = RectF()
    private val shapePath = Path()
    private val borderPath = Path()
    private var pressColor = 0
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressFade = if (BuildConfig.PROTOTYPES) PressFade(this, FILL_FADE) else null
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderWidth = borderWidth(context)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    private val shadeOffset = maxOf(1f, Math.round(1f.dp(context)).toFloat())
    private var radius = 0f
    private var edge = KeyboardSurfaces.FILL
    private var surfaceVersion = -1
    private val keyBounds = Rect()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var isDown = false
    private var isHeld = false
    private var isPending = false
    private var isDragging = false
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    var isRepeating = false
        private set
    private var repeatTick = 0
    private val holdRunnable = object : Runnable {
        override fun run() {
            if (repeats) {
                isRepeating = true
                repeat(KeyTiming.repeatCount(repeatTick++)) { onPress() }
                postDelayed(this, KeyTiming.REPEAT_INTERVAL)
            } else {
                isHeld = true
                val drag = dragTracker
                when {
                    drag != null -> drag.onHold()
                    holdHaptic -> performLongClick()
                    else -> onHold?.invoke()
                }
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        applySurface()
        if (icon != null) setIcon(icon)
        if (label != null) {
            setLabel(label, context.getColor(labelColor))
            contentDescription = label
        }
        if (onHold != null && holdHaptic) {
            isHapticFeedbackEnabled = false
            setOnLongClickListener {
                KeyFeedback.hold(this)
                onHold.invoke()
                true
            }
        }
    }

    fun setIcon(drawable: Drawable) {
        icon = prepareIcon(drawable)
        iconRes = 0
        snapIcon()
        invalidate()
    }

    fun setIcon(@DrawableRes res: Int, animate: Boolean) {
        if (res == iconRes) {
            if (!animate) snapIcon()
            return
        }
        val shown = icon
        if (!animate || shown == null || !isLaidOut) {
            icon = loadIcon(res)
            iconRes = res
            snapIcon()
            invalidate()
            return
        }
        val toPrevious = res == previousIconRes && previousIcon != null
        when (iconMorph.retarget(toPrevious)) {
            IconMorph.Swap.REVERSE -> {
                icon = previousIcon
                previousIcon = shown
                previousIconRes = iconRes
            }

            IconMorph.Swap.PUSH -> {
                previousIcon = shown
                previousIconRes = iconRes
                icon = loadIcon(res)
            }

            IconMorph.Swap.REPLACE -> icon = loadIcon(res)
        }
        iconRes = res
        val spring = iconSpring ?: SpringAnimator(
            ICON_STIFFNESS,
            minVisibleChange = ICON_MIN_CHANGE,
            onUpdate = {
                iconMorph.progress = it
                invalidate()
            },
            onEnd = { canceled -> if (!canceled) dropPreviousIcon() },
        ).also { iconSpring = it }
        spring.value = 0f
        spring.velocity = 0f
        spring.animateTo(1f)
        invalidate()
    }

    private fun loadIcon(@DrawableRes res: Int): Drawable = prepareIcon(checkNotNull(context.getDrawable(res)))

    private fun prepareIcon(drawable: Drawable): Drawable = drawable.mutate().apply {
        setTint(context.getColor(R.color.windowTextPrimary))
        layoutDirection = this@KeyView.layoutDirection
        placeIcon(this)
    }

    private fun snapIcon() {
        iconSpring?.cancel()
        iconMorph.snap()
        dropPreviousIcon()
    }

    private fun dropPreviousIcon() {
        if (previousIcon == null) return
        previousIcon = null
        previousIconRes = 0
        invalidate()
    }

    fun refreshSurface() {
        applySurface()
        buildShape()
        invalidate()
    }

    private fun applySurface() {
        if (standalone) {
            radius = STANDALONE_RADIUS.dp(context)
            keyPaint.color = context.getColor(R.color.keyboardKey)
            pressColor = context.getColor(R.color.keyboardKeyPress)
            edge = KeyboardSurfaces.FILL
            return
        }
        surfaceVersion = KeyboardSurfaces.version
        radius = (if (letter) KeyboardSurfaces.letterRadius else KeyboardSurfaces.keyRadius).dp(context)
        keyPaint.color = KeyboardSurfaces.key
        shadePaint.color = KeyboardSurfaces.keyShade
        pressColor = KeyboardSurfaces.keyPress
        borderPaint.color = KeyboardSurfaces.border
        edge = KeyboardSurfaces.keyEdge
    }

    private fun buildShape() {
        shapeRect.set(keyBounds)
        shapePath.rewind()
        shapePath.addSquircle(shapeRect, radius)
        borderPath.rewind()
        if (flat || edge != KeyboardSurfaces.BORDER) return
        val inset = borderWidth / 2f
        shapeRect.inset(inset, inset)
        borderPath.addSquircle(shapeRect, radius - inset)
    }

    fun setLabel(text: String?, @ColorInt color: Int, inkReference: String? = null, tag: Int = current.tag) {
        current.tag = tag
        if (current.matches(text, color, inkReference)) return
        current.set(text, color, inkReference)
        measure(current)
        invalidate()
    }

    fun setPreviousLabel(text: String?, @ColorInt color: Int, inkReference: String? = null) {
        if (!previous.matches(text, color, inkReference)) {
            previous.set(text, color, inkReference)
            measure(previous)
            invalidate()
        }
        if (isCrossfading && previous.matches(current.text, current.color, current.inkReference)) {
            val visible = minOf(1f, currentAlpha() + previousAlpha())
            currentFrom = (visible - morph) / (1f - morph)
            previousFrom = 0f
        }
    }

    fun crossfadeTo(tag: Int, text: String?, @ColorInt color: Int, inkReference: String?) {
        val currentVisible = currentAlpha()
        val previousVisible = previousAlpha()
        when {
            current.matches(text, color, inkReference) -> {
                currentFrom = currentVisible
                previousFrom = previousVisible
            }

            previous.matches(text, color, inkReference) -> {
                val swap = current
                current = previous
                previous = swap
                currentFrom = previousVisible
                previousFrom = currentVisible
            }

            else -> {
                if (currentVisible >= previousVisible) {
                    val swap = previous
                    previous = current
                    current = swap
                    previousFrom = currentVisible
                } else {
                    previousFrom = previousVisible
                }
                current.set(text, color, inkReference)
                measure(current)
                currentFrom = 0f
            }
        }
        current.tag = tag
        morph = 0f
        invalidate()
    }

    fun snapLabel() {
        if (morph == 1f && previousFrom == 0f) return
        morph = 1f
        currentFrom = 1f
        previousFrom = 0f
        previous.tag = current.tag
        invalidate()
    }

    private fun currentAlpha(): Float = currentFrom + (1f - currentFrom) * morph

    private fun previousAlpha(): Float = previousFrom * (1f - morph)

    fun startTracking(tracker: HoldTracker) {
        this.tracker = tracker
        isPending = false
        preview?.hide(this)
    }

    fun stopTracking() {
        tracker = null
    }

    fun getKeyBounds(out: Rect) {
        out.set(keyBounds)
    }

    fun setMorph(progress: Float) {
        if (morph == progress) return
        morph = progress
        invalidate()
    }

    private fun measure(slot: LabelSlot) {
        val text = slot.text ?: return
        val base = labelSize.sp(context)
        var size = base
        labelPaint.textSize = base
        val maxWidth = keyBounds.width() * MAX_LABEL_WIDTH
        val width = labelPaint.measureText(text)
        if (maxWidth > 0f && width > maxWidth) size = base * maxWidth / width
        val reference = slot.inkReference
        if (reference != null) {
            if (inkTarget < 0f) {
                labelPaint.getTextBounds(X_HEIGHT_SAMPLE, 0, 1, inkBounds)
                inkTarget = inkBounds.height() * INK_SHARE
            }
            val target = inkTarget
            labelPaint.textSize = size
            labelPaint.getTextBounds(reference, 0, reference.length, inkBounds)
            if (inkBounds.height() > 0) size = minOf(size, size * target / inkBounds.height())
            labelPaint.textSize = size
            labelPaint.getTextBounds(reference, 0, reference.length, inkBounds)
            slot.dy = -inkBounds.exactCenterY()
            labelPaint.getTextBounds(text, 0, text.length, inkBounds)
            slot.dx = labelPaint.measureText(text) / 2f - inkBounds.exactCenterX()
        } else {
            labelPaint.textSize = size
            slot.dx = 0f
            slot.dy = -(labelPaint.descent() + labelPaint.ascent()) / 2f
        }
        slot.size = size
    }

    private fun placeIcon(drawable: Drawable?) {
        val left = keyBounds.centerX() - iconSize / 2
        val top = keyBounds.centerY() - iconSize / 2
        drawable?.setBounds(left, top, left + iconSize, top + iconSize)
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        icon?.layoutDirection = layoutDirection
        previousIcon?.layoutDirection = layoutDirection
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val unit = (w - (layoutParams?.width ?: 0).coerceAtLeast(0)) / (1f + extendLeft + extendRight)
        keyBounds.set(
            (unit * extendLeft).toInt() + insets.left,
            insets.top,
            w - (unit * extendRight).toInt() - insets.right,
            h - insets.bottom,
        )
        buildShape()
        placeIcon(icon)
        placeIcon(previousIcon)
        measure(current)
        measure(previous)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> press(event, 0)

            MotionEvent.ACTION_POINTER_DOWN -> when {
                !isPressed -> press(event, event.actionIndex)
                roll != null && !repeats && firesOnUp && flushable && !isDragging -> {
                    KeyFeedback.press(this)
                    val tracking = takeTracker()
                    if (tracking != null) tracking.onCommit() else commitPending()
                    isPending = true
                    follow(event, event.actionIndex)
                    dragTracker?.onDown(touchX, touchY)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val pointer = event.findPointerIndex(activePointer)
                if (pointer < 0) return true
                val x = event.getX(pointer)
                val y = event.getY(pointer)
                touchX = x
                touchY = y
                val tracking = tracker
                val drag = dragTracker
                when {
                    tracking != null -> tracking.onMove(x, y)
                    drag != null && isPressed && drag.onMove(x, y) -> Unit
                    roll?.slide(this, x, y) == true -> Unit
                    isPressed && !isRepeating && isOutside(x, y, touchSlop.toFloat()) -> release()
                }
            }

            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (event.getPointerId(event.actionIndex) != activePointer) return true
                activePointer = MotionEvent.INVALID_POINTER_ID
                if (roll?.slideUp(this) != true) lift()
            }

            MotionEvent.ACTION_CANCEL -> {
                activePointer = MotionEvent.INVALID_POINTER_ID
                roll?.slideCancel(this)
                release()
            }
        }
        return true
    }

    private fun follow(event: MotionEvent, pointer: Int) {
        activePointer = event.getPointerId(pointer)
        touchX = event.getX(pointer)
        touchY = event.getY(pointer)
    }

    private fun press(event: MotionEvent, pointer: Int) {
        follow(event, pointer)
        roll?.press(this)
        KeyFeedback.press(this)
        dragTracker?.onDown(touchX, touchY)
        beginPress()
    }

    private fun beginPress() {
        isDown = true
        onDown?.invoke()
        pressFade?.stop()
        isPressed = true
        isHeld = false
        isRepeating = false
        isPending = !repeats && firesOnUp
        if (repeats) onPress()
        val label = current.text
        if (label != null) preview?.show(this, label, isAbbreviation = false, keyBounds.exactCenterX(), keyBounds.top.toFloat(), glyphSize = labelSize.sp(context))
        if (repeats) {
            repeatTick = 0
            postDelayed(holdRunnable, KeyTiming.REPEAT_START)
        } else if (onHold != null || dragTracker != null) {
            postDelayed(holdRunnable, dragTracker?.holdDelay ?: holdDelay)
        }
    }

    private fun lift() {
        takeTracker()?.onCommit()
        val fire = isPressed && isPending && (!isHeld || firesAfterHold)
        if (isPressed && !isHeld && !isDragging && !isRepeating) KeyFeedback.release(this)
        preview?.hide(this, animate = true)
        release(hidePreview = false, fade = true)
        if (fire) performClick()
    }

    internal var slides = false

    internal val canStartSlide: Boolean
        get() = slides && isPressed && isPending && tracker == null

    internal val isTracking: Boolean
        get() = tracker != null

    internal val scrubsHold: Boolean
        get() = isHeld && firesAfterHold

    internal fun adoptPress(x: Float, y: Float, held: Boolean) {
        touchX = x
        touchY = y
        beginPress()
        if (held && firesAfterHold && onHold != null) {
            removeCallbacks(holdRunnable)
            holdRunnable.run()
        }
    }

    internal fun dropPress(animate: Boolean = false) {
        if (animate) preview?.hide(this, animate = true)
        release(hidePreview = !animate, fade = animate)
    }

    internal fun startDrag() {
        if (isDragging || !isPressed) return
        isDragging = true
        isPending = false
        removeCallbacks(holdRunnable)
        roll?.release(this)
    }

    internal fun liftPress() = lift()

    internal fun slideMove(x: Float, y: Float) {
        touchX = x
        touchY = y
        tracker?.onMove(x, y)
    }

    internal fun isOutside(x: Float, y: Float, margin: Float): Boolean =
        x < -margin || y < -margin || x >= width + margin || y >= height + margin

    internal val slideMargin: Float
        get() = touchSlop.toFloat()

    override fun performClick(): Boolean {
        super.performClick()
        roll?.committed()
        onPress()
        return true
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val hook = onAccessibilityClick
        if (action != AccessibilityNodeInfo.ACTION_CLICK || hook == null) return super.performAccessibilityAction(action, arguments)
        if (!isEnabled) return false
        hook()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        return true
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) onAccessibilityFocusCleared?.invoke()
    }

    override fun setEnabled(enabled: Boolean) {
        if (enabled == isEnabled) return
        super.setEnabled(enabled)
        if (!enabled) release()
        invalidate()
    }

    override fun flush() {
        val tracking = takeTracker()
        if (tracking != null) {
            tracking.onCommit()
        } else {
            if (isDragging) return
            if (!flushable) {
                release()
                return
            }
            commitPending()
            if (!firesOnUp && !repeats) return
        }
        preview?.hide(this, animate = true)
        release(hidePreview = false, fade = true)
    }

    private fun commitPending() {
        removeCallbacks(holdRunnable)
        if (isPending) {
            isPending = false
            performClick()
        }
        endHold()
    }

    private fun takeTracker(): HoldTracker? {
        val tracking = tracker
        tracker = null
        return tracking
    }

    private fun endHold() {
        if (!isHeld) return
        isHeld = false
        onHoldEnd?.invoke()
    }

    private fun release(hidePreview: Boolean = true, fade: Boolean = false) {
        takeTracker()?.onCancel()
        if (hidePreview) preview?.hide(this)
        if (isPressed && fade && KeyVariants.fillFades) pressFade?.start()
        isPressed = false
        isPending = false
        isRepeating = false
        roll?.release(this)
        removeCallbacks(holdRunnable)
        endHold()
        isDragging = false
        dragTracker?.onEnd()
        if (isDown) {
            isDown = false
            onRelease?.invoke()
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!standalone && surfaceVersion != KeyboardSurfaces.version) refreshSurface()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            roll?.slideCancel(this)
            release()
            snapIcon()
        }
    }

    override fun onDetachedFromWindow() {
        roll?.slideCancel(this)
        release()
        pressFade?.stop()
        snapIcon()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val save = if (isEnabled) canvas.save() else canvas.saveLayerAlpha(null, DISABLED_LAYER_ALPHA)
        if (!flat) drawSurface(canvas)
        drawPress(canvas)
        drawIcon(canvas, previousIcon, iconMorph.outAlpha)
        drawIcon(canvas, icon, iconMorph.inAlpha)
        if (morph < 1f) drawLabel(canvas, previous, previousAlpha())
        drawLabel(canvas, current, currentAlpha())
        canvas.restoreToCount(save)
    }

    private fun drawSurface(canvas: Canvas) {
        if (edge == KeyboardSurfaces.SHADE) {
            canvas.translate(0f, shadeOffset)
            canvas.drawPath(shapePath, shadePaint)
            canvas.translate(0f, -shadeOffset)
        }
        canvas.drawPath(shapePath, keyPaint)
        if (edge == KeyboardSurfaces.BORDER) canvas.drawPath(borderPath, borderPaint)
    }

    private fun drawPress(canvas: Canvas) {
        val alpha = if (isPressed) 1f else pressFade?.alpha ?: 0f
        if (alpha <= 0f) return
        pressPaint.color = pressColor
        pressPaint.alpha = (Color.alpha(pressColor) * alpha).toInt()
        canvas.drawPath(shapePath, pressPaint)
    }

    private fun drawIcon(canvas: Canvas, drawable: Drawable?, alpha: Float) {
        if (drawable == null || alpha <= 0f) return
        if (alpha >= 1f) {
            drawable.draw(canvas)
            return
        }
        val scale = IconMorph.scale(alpha)
        val save = canvas.save()
        canvas.scale(scale, scale, keyBounds.exactCenterX(), keyBounds.exactCenterY())
        drawable.alpha = (OPAQUE * alpha).toInt()
        drawable.draw(canvas)
        drawable.alpha = OPAQUE
        canvas.restoreToCount(save)
    }

    private fun drawLabel(canvas: Canvas, slot: LabelSlot, alpha: Float) {
        val text = slot.text ?: return
        if (alpha <= 0f) return
        labelPaint.textSize = slot.size
        labelPaint.color = slot.color
        labelPaint.alpha = (Color.alpha(slot.color) * alpha).toInt()
        canvas.drawText(text, keyBounds.exactCenterX() + slot.dx, keyBounds.exactCenterY() + slot.dy, labelPaint)
    }

    interface DragTracker {
        val holdDelay: Long
        fun onDown(x: Float, y: Float)
        fun onHold()
        fun onMove(x: Float, y: Float): Boolean
        fun onEnd()
    }

    interface HoldTracker {
        fun onMove(x: Float, y: Float)
        fun onCommit()
        fun onCancel()
    }

    private class LabelSlot {
        var text: String? = null
        var color = 0
        var inkReference: String? = null
        var tag = -1
        var size = 0f
        var dx = 0f
        var dy = 0f

        fun set(text: String?, color: Int, inkReference: String?) {
            this.text = text
            this.color = color
            this.inkReference = inkReference
        }

        fun matches(text: String?, color: Int, inkReference: String?): Boolean =
            text == this.text && color == this.color && inkReference == this.inkReference
    }

    private companion object {
        val DISABLED_LAYER_ALPHA = (DISABLED_ALPHA * 255).roundToInt()
        const val MAX_LABEL_WIDTH = 0.7f
        const val INK_SHARE = 0.75f
        const val X_HEIGHT_SAMPLE = "x"
        const val FILL_FADE = 80L
        const val STANDALONE_RADIUS = 8f
        const val ICON_STIFFNESS = 900f
        const val ICON_MIN_CHANGE = 0.002f
        const val OPAQUE = 255
    }
}

interface Rollable {
    fun flush()
}

class KeyRoll(private val onPress: (() -> Unit)? = null) {
    var lastCommit = 0L
        private set
    private var held: Rollable? = null
    private val slideKeys = ArrayList<KeyView>()
    private var origin: KeyView? = null
    private var current: KeyView? = null
    private val location = IntArray(2)

    fun press(item: Rollable) {
        val previous = held
        held = item
        if (previous !== item) flushPrevious(previous)
        onPress?.invoke()
    }

    fun release(item: Rollable) {
        if (held === item) held = null
    }

    fun committed() {
        lastCommit = SystemClock.uptimeMillis()
    }

    fun flush() {
        val previous = held
        held = null
        flushPrevious(previous)
    }

    fun addSlideKey(key: KeyView) {
        key.slides = true
        slideKeys += key
    }

    internal fun slide(key: KeyView, x: Float, y: Float): Boolean {
        if (origin == null) {
            if (!key.canStartSlide || !key.isOutside(x, y, key.slideMargin)) return false
            origin = key
            current = key
        } else if (origin !== key) {
            return false
        }
        key.getLocationInWindow(location)
        val windowX = location[0] + x
        val windowY = location[1] + y
        val active = current
        if (active != null && (active.isTracking || isNear(active, windowX, windowY, active.slideMargin))) {
            if (active !== key) forward(active, windowX, windowY)
            return true
        }
        var next: KeyView? = null
        for (i in 0 until slideKeys.size) {
            val candidate = slideKeys[i]
            if (candidate.isEnabled && candidate.isShown && isNear(candidate, windowX, windowY, 0f)) {
                next = candidate
                break
            }
        }
        if (next === active) return true
        current = next
        if (next != null) {
            held = next
            next.getLocationInWindow(location)
            next.adoptPress(windowX - location[0], windowY - location[1], held = active?.scrubsHold == true)
        }
        active?.dropPress(animate = next == null)
        return true
    }

    internal fun slideUp(key: KeyView): Boolean {
        if (origin !== key) return false
        val adopted = current
        origin = null
        current = null
        if (adopted === key) return false
        adopted?.liftPress()
        return true
    }

    internal fun slideCancel(key: KeyView) {
        if (origin !== key) return
        val adopted = current
        origin = null
        current = null
        if (adopted !== key) adopted?.dropPress()
    }

    private fun flushPrevious(previous: Rollable?) {
        val from = origin
        val adopted = current
        origin = null
        current = null
        previous?.flush()
        if (from != null && adopted != null && adopted !== from && adopted !== previous) adopted.dropPress()
    }

    private fun isNear(key: KeyView, windowX: Float, windowY: Float, margin: Float): Boolean {
        key.getLocationInWindow(location)
        return !key.isOutside(windowX - location[0], windowY - location[1], margin)
    }

    private fun forward(key: KeyView, windowX: Float, windowY: Float) {
        key.getLocationInWindow(location)
        key.slideMove(windowX - location[0], windowY - location[1])
    }
}

internal object KeyTiming {
    const val REPEAT_START = 400L
    const val REPEAT_INTERVAL = 50L
    const val PREVIEW_EXIT = 53L
    const val PREVIEW_MIN_VISIBLE = 50L
    const val PEEK_PREFETCH = 200L
    private val SPACE_HOLDS = longArrayOf(500L, 300L, 750L)
    private const val HOLD = 300L
    private const val SLOW_HOLD = 1000
    private const val FAST_AFTER = 20

    fun hold(): Long = holdFor(ViewConfiguration.getLongPressTimeout())

    fun holdFor(systemTimeout: Int): Long = if (systemTimeout >= SLOW_HOLD) systemTimeout.toLong() else HOLD

    fun spaceHold(option: Int, systemTimeout: Int): Long = maxOf(SPACE_HOLDS[option.coerceIn(0, SPACE_HOLDS.lastIndex)], holdFor(systemTimeout))

    fun repeatCount(tick: Int): Int = if (tick < FAST_AFTER) 1 else 2
}
