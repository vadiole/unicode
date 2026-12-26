package vadiole.unicode.ui.favorites

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.ui.table.inEnglish
import java.util.Locale
import vadiole.unicode.R
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.config.FavoriteText
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.isMark
import vadiole.unicode.ui.common.CharTextView
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TouchEffect
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.table.spokenName

class FavoriteCell(context: Context, private val delegate: Delegate) : LinearLayout(context) {

    interface Delegate {
        fun onCopy(cell: FavoriteCell)
        fun onToggle(cell: FavoriteCell, fromAccessibility: Boolean)
        fun onHandleDown(cell: FavoriteCell): Boolean
        fun canMove(cell: FavoriteCell, up: Boolean): Boolean
        fun onMove(cell: FavoriteCell, up: Boolean)
    }

    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val inset = 8.dp(context)
    private val radius = 12f.dp(context)
    private val liftZ = 6f.dp(context)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.layer1) }
    private val fillRect = RectF()
    private val fillPath = Path()
    private val copyLabel = context.getString(R.string.details_copy_to_clipboard)
    private val addLabel = context.getString(R.string.favorites_add)
    private val removeLabel = context.getString(R.string.favorites_remove)
    private val moveUpLabel = context.getString(R.string.favorites_move_up)
    private val moveDownLabel = context.getString(R.string.favorites_move_down)
    private val removedState = context.getString(R.string.favorites_removed_state)
    private var lift = 0f
    private var follow = 0f
    private var codePoint = -1
    private val dimSpring = SpringAnimator(DIM_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyDim(it) })
    private val liftSpring = SpringAnimator(LIFT_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyLift(it) })
    private val settleSpring = SpringAnimator(SETTLE_STIFFNESS, onUpdate = { translationY = it })
    private val catchUpSpring = SpringAnimator(SETTLE_STIFFNESS, onUpdate = { translationY = follow + it })

    var text = ""
        private set
    var isDimmed = false
        private set

    private val glyph = CharTextView(context).apply {
        textSize = 24f.dp(context)
        textColor = context.getColor(R.color.windowTextPrimary)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private val name = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontRegular
        includeFontPadding = false
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        maxLines = if (resources.configuration.fontScale >= LARGE_FONT_SCALE) 2 else 1
        ellipsize = TextUtils.TruncateAt.END
        textLocale = Locale.ENGLISH
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NORMAL
        setTextColor(context.getColor(R.color.windowTextPrimary))
    }
    private val code = TextView(context).apply {
        textSize = TEXT_SECONDARY
        typeface = fontRegular
        includeFontPadding = false
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        fontFeatureSettings = "tnum"
        setTextColor(context.getColor(R.color.windowTextSecondary))
    }
    private val texts = LinearLayout(context).apply {
        orientation = VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setPadding(0, 8.dp(context), 0, 8.dp(context))
        addView(name, linearParams(matchParent, wrapContent))
        addView(code, linearParams(matchParent, wrapContent, marginTop = 3.dp(context)))
    }
    val star = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_star)!!,
        size = 44.dp(context),
        floating = false,
        altIcon = context.getDrawable(R.drawable.ic_star_filled)!!,
    ).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { delegate.onToggle(this@FavoriteCell, fromAccessibility = false) }
    }
    private val handleTouch = HandleTouch(TouchEffect(maxDragPx = 8f.dp(context)))
    private val handle = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_drag_handle)!!,
        size = 48.dp(context),
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
    ).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnTouchListener(handleTouch)
    }

    init {
        layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
        orientation = HORIZONTAL
        minimumHeight = 56.dp(context)
        setPaddingRelative(inset * 2, 0, inset, 0)
        setWillNotDraw(false)
        isHapticFeedbackEnabled = false
        val mask = SquircleDrawable(radius.toInt(), color = Color.WHITE)
        foreground = InsetDrawable(context.rippleDrawable(mask = mask), inset, 0, inset, 0)
        isFocusable = true
        setOnClickListener { delegate.onCopy(this) }
        addView(glyph, linearParams(40.dp(context), 40.dp(context), Gravity.CENTER_VERTICAL))
        addView(texts, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f, marginStart = 8.dp(context)))
        addView(star, linearParams(44.dp(context), matchParent))
        addView(handle, linearParams(48.dp(context), matchParent))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    outline.setPath(fillPath)
                } else {
                    outline.setRoundRect(inset, 0, width - inset, height, radius)
                }
                outline.alpha = lift
            }
        }
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (!isDimmed) info.addAction(AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, copyLabel))
                info.stateDescription = if (isDimmed) removedState else null
                info.addAction(AccessibilityActionCompat(R.id.action_toggle_favorite, if (isDimmed) addLabel else removeLabel))
                if (delegate.canMove(this@FavoriteCell, up = true)) info.addAction(AccessibilityActionCompat(R.id.action_move_up, moveUpLabel))
                if (delegate.canMove(this@FavoriteCell, up = false)) info.addAction(AccessibilityActionCompat(R.id.action_move_down, moveDownLabel))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    R.id.action_toggle_favorite -> delegate.onToggle(this@FavoriteCell, fromAccessibility = true)
                    R.id.action_move_up, R.id.action_move_down -> {
                        val up = action == R.id.action_move_up
                        if (!delegate.canMove(this@FavoriteCell, up)) return false
                        delegate.onMove(this@FavoriteCell, up)
                    }
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        })
    }

    fun bind(text: String, codePoint: Int, name: String?, abbreviation: String?, dimmed: Boolean, faceFor: (String) -> CharFace) {
        this.text = text
        this.codePoint = codePoint
        glyph.text = if (codePoint >= 0 && isMark(codePoint)) BlockList.MARK_BASE + text else text
        glyph.abbreviation = abbreviation
        updateFace(faceFor)
        updateName(name)
        this.name.ellipsize = if (codePoint < 0 && this.name.maxLines == 1) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
        code.text = if (codePoint >= 0) FavoriteText.code(codePoint) else FavoriteText.codes(text)
        reset()
        isDimmed = dimmed
        applyDim(if (dimmed) 1f else 0f)
        star.snapIconProgress(if (dimmed) 0f else 1f)
        updateInteraction()
    }

    fun updateFace(faceFor: (String) -> CharFace) {
        glyph.face = faceFor(text)
    }

    fun updateName(name: String?) {
        this.name.text = name.orEmpty()
        this.name.visibility = when {
            name == null -> INVISIBLE
            name.isEmpty() -> GONE
            else -> VISIBLE
        }
        contentDescription = if (codePoint >= 0) spokenName(codePoint) else name?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)?.let(::inEnglish) ?: text
    }

    fun setDimmed(dimmed: Boolean) {
        if (isDimmed == dimmed) return
        isDimmed = dimmed
        star.animateIconProgress(if (dimmed) 0f else 1f)
        updateInteraction()
        if (!dimSpring.isRunning) dimSpring.value = if (dimmed) 0f else 1f
        dimSpring.animateTo(if (dimmed) 1f else 0f)
    }

    fun liftTo(target: Float) {
        if (!liftSpring.isRunning) liftSpring.value = lift
        liftSpring.animateTo(target)
    }

    val motionVelocity: Float
        get() = when {
            settleSpring.isRunning -> settleSpring.velocity
            catchUpSpring.isRunning -> catchUpSpring.velocity
            else -> 0f
        }

    fun grab(velocity: Float) {
        settleSpring.cancel()
        follow = 0f
        catchUpSpring.value = translationY
        catchUpSpring.velocity = velocity
        catchUpSpring.animateTo(0f)
    }

    fun follow(dy: Float, keepOffset: Boolean) {
        if (keepOffset) {
            catchUpSpring.value = translationY - dy
            catchUpSpring.animateTo(0f)
        }
        follow = dy
        translationY = dy + if (catchUpSpring.isRunning) catchUpSpring.value else 0f
    }

    fun settle(velocity: Float) {
        catchUpSpring.cancel()
        follow = 0f
        settleSpring.cancel()
        settleSpring.value = translationY
        settleSpring.velocity = velocity
        settleSpring.animateTo(0f)
    }

    fun stopSettle() {
        settleSpring.cancel()
    }

    fun getHandleBounds(out: Rect) {
        out.set(handle.left, handle.top, handle.right, handle.bottom)
    }

    fun releaseHandle() {
        if (!handleTouch.held) return
        handleTouch.held = false
        handle.cancelTouches()
    }

    fun reset() {
        releaseHandle()
        dimSpring.cancel()
        liftSpring.cancel()
        settleSpring.cancel()
        catchUpSpring.cancel()
        star.stopImpulses()
        follow = 0f
        applyLift(0f)
        translationY = 0f
    }

    fun notifyAccessibilityChanged() {
        if (!accessibility.isEnabled) return
        val parent = parent ?: return
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED
        event.packageName = context.packageName
        event.setSource(this)
        parent.requestSendAccessibilityEvent(this, event)
    }

    private fun updateInteraction() {
        isClickable = !isDimmed
        handle.isEnabled = !isDimmed
    }

    private fun applyDim(value: Float) {
        val alpha = 1f - (1f - DIM_ALPHA) * value
        glyph.alpha = alpha
        texts.alpha = alpha
        handle.alpha = 1f - value
    }

    private fun applyLift(value: Float) {
        if (lift == value) return
        lift = value
        val scale = 1f + (LIFT_SCALE - 1f) * value
        scaleX = scale
        scaleY = scale
        translationZ = liftZ * value
        invalidateOutline()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fillRect.set(inset.toFloat(), 0f, (w - inset).toFloat(), h.toFloat())
        fillPath.rewind()
        fillPath.addSquircle(fillRect, radius)
        invalidateOutline()
    }

    override fun onDraw(canvas: Canvas) {
        if (lift <= 0f) return
        fillPaint.alpha = (255 * lift.coerceAtMost(1f)).toInt()
        canvas.drawPath(fillPath, fillPaint)
    }

    private inner class HandleTouch(private val effect: TouchEffect) : OnTouchListener {
        var held = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (held && event.actionMasked == MotionEvent.ACTION_CANCEL) return true
            effect.onTouch(view, event)
            if (event.actionMasked == MotionEvent.ACTION_DOWN) held = delegate.onHandleDown(this@FavoriteCell)
            return false
        }
    }

    companion object {
        const val SETTLE_STIFFNESS = 700f
        private const val DIM_ALPHA = 0.4f
        private const val DIM_STIFFNESS = 900f
        private const val LIFT_STIFFNESS = 800f
        private const val LIFT_SCALE = 1.015f
        private const val LARGE_FONT_SCALE = 1.3f
    }
}
