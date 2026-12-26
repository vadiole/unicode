package vadiole.unicode.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.ToggleSwitch
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.groupRadius
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.setToggleState
import vadiole.unicode.ui.common.wrapContent

class FontRow(context: Context, val id: String?, private val delegate: Delegate) : LinearLayout(context) {
    interface Delegate {
        fun onToggle(row: FontRow, isOn: Boolean)
        fun onPreview(row: FontRow, isOn: Boolean)
        fun onHeld(row: FontRow, isHeld: Boolean)
        fun canMove(row: FontRow, up: Boolean): Boolean
        fun onMove(row: FontRow, up: Boolean)
        fun onDelete(row: FontRow)
    }

    private val radius = groupRadius(context).toFloat()
    private val liftZ = 6f.dp(context)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.layer1) }
    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillPaint.color }
    private val fillRect = RectF()
    private val fillPath = Path()
    private var lift = 0f
    private var press = 0f
    private var squeeze = 0f
    private val liftSpring = SpringAnimator(LIFT_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyLift(it, press, squeeze) })
    private val pressSpring = SpringAnimator(LIFT_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyLift(lift, it, squeeze) })
    private val squeezeSpring = SpringAnimator(LIFT_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyLift(lift, press, it) })
    var onLanded: (() -> Unit)? = null

    val isLifted: Boolean
        get() = lift > 0f

    private val name = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontRegular
        includeFontPadding = false
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.windowTextPrimary))
    }
    private val note = TextView(context).apply {
        textSize = TEXT_SECONDARY
        typeface = fontRegular
        includeFontPadding = false
        setText(R.string.fonts_missing)
        setTextColor(context.getColor(R.color.windowTextSecondary))
        visibility = GONE
    }
    private val switch = ToggleSwitch(context).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        onToggle = { delegate.onToggle(this@FontRow, it) }
        onPreview = { delegate.onPreview(this@FontRow, it) }
        onInteractionChanged = { delegate.onHeld(this@FontRow, it) }
    }
    private val handle = if (id == null) null else IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_drag_handle)!!,
        size = HANDLE_WIDTH.dp(context),
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
    ).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dp(context)
        setPaddingRelative(16.dp(context), 0, 16.dp(context), 0)
        setWillNotDraw(false)
        isHapticFeedbackEnabled = false
        isFocusable = true
        foreground = context.rippleDrawable(mask = ColorDrawable(Color.WHITE))
        setOnClickListener { if (switch.isEnabled) switch.toggle() }
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setPadding(0, 10.dp(context), 0, 10.dp(context))
            addView(name, linearParams(matchParent, wrapContent))
            addView(note, linearParams(matchParent, wrapContent, marginTop = 2.dp(context)))
        }, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f, marginEnd = (if (handle == null) TEXT_GAP else HANDLE_GAP).dp(context)))
        handle?.let { addView(it, linearParams(HANDLE_WIDTH.dp(context), matchParent)) }
        addView(switch, linearParams(wrapContent, wrapContent, Gravity.CENTER_VERTICAL))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    outline.setPath(fillPath)
                } else {
                    outline.setRoundRect(0, 0, width, height, radius * lift.coerceIn(0f, 1f))
                }
                outline.alpha = lift.coerceIn(0f, 1f)
            }
        }
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Switch::class.java.name
                (info.unwrap() as AccessibilityNodeInfo).setToggleState(switch.isChecked)
                info.isLongClickable = false
                info.removeAction(AccessibilityActionCompat.ACTION_LONG_CLICK)
                if (!switch.isEnabled) {
                    info.isEnabled = false
                    info.isClickable = false
                    info.removeAction(AccessibilityActionCompat.ACTION_CLICK)
                }
                if (id == null) return
                if (delegate.canMove(this@FontRow, up = true)) info.addAction(action(R.id.action_move_up, R.string.favorites_move_up))
                if (delegate.canMove(this@FontRow, up = false)) info.addAction(action(R.id.action_move_down, R.string.favorites_move_down))
                info.addAction(action(R.id.action_delete_font, R.string.fonts_delete))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    R.id.action_move_up, R.id.action_move_down -> {
                        val up = action == R.id.action_move_up
                        if (!delegate.canMove(this@FontRow, up)) return false
                        delegate.onMove(this@FontRow, up)
                    }
                    R.id.action_delete_font -> delegate.onDelete(this@FontRow)
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        })
    }

    private fun action(id: Int, label: Int) = AccessibilityActionCompat(id, context.getString(label))

    val label: String
        get() = name.text.toString()

    val isOn: Boolean
        get() = switch.isChecked

    fun bind(label: String, isOn: Boolean, isMissing: Boolean, animate: Boolean) {
        if (name.text.toString() != label) name.text = label
        note.visibility = if (isMissing) VISIBLE else GONE
        contentDescription = if (isMissing) "$label, ${note.text}" else label
        switch.isEnabled = !isMissing
        switch.alpha = if (isMissing) DISABLED_ALPHA else 1f
        switch.setState(isOn, animate)
    }

    fun isOnHandle(x: Float) = handle != null && x >= handle.left && x < handle.right

    fun getHandleBounds(out: Rect): Boolean {
        if (handle == null) return false
        out.set(handle.left, 0, handle.right, height)
        return true
    }

    fun liftTo(target: Float) {
        if (!liftSpring.isRunning) liftSpring.value = lift
        liftSpring.animateTo(target)
    }

    fun shrink(isShrunk: Boolean) {
        if (!pressSpring.isRunning) pressSpring.value = press
        pressSpring.animateTo(if (isShrunk) 1f else 0f)
    }

    fun squeezeTo(amount: Float) {
        squeezeSpring.cancel()
        if (amount != squeeze) applyLift(lift, press, amount)
    }

    fun releaseSqueeze() {
        if (squeeze == 0f) return
        squeezeSpring.value = squeeze
        squeezeSpring.animateTo(0f)
    }

    fun stopSprings() {
        pressSpring.cancel()
        liftSpring.cancel()
        squeezeSpring.cancel()
    }

    private fun applyLift(lift: Float, press: Float, squeeze: Float) {
        this.lift = lift
        this.press = press
        this.squeeze = squeeze
        val scale = (1f + (LIFT_SCALE - 1f) * lift) * (1f + (ARMED_SCALE - 1f) * press) * (1f - SQUEEZE_SCALE * squeeze)
        scaleX = scale
        scaleY = scale
        translationZ = liftZ * lift
        updateFill()
        if (lift == 0f) onLanded?.invoke()
    }

    private fun updateFill() {
        fillRect.set(0f, 0f, width.toFloat(), height.toFloat())
        fillPath.rewind()
        fillPath.addSquircle(fillRect, radius * lift.coerceIn(0f, 1f))
        invalidateOutline()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFill()
    }

    override fun onDraw(canvas: Canvas) {
        if (lift > 0f) canvas.drawPath(fillPath, fillPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (press <= 0f) return
        veilPaint.alpha = (255 * ARMED_VEIL * press.coerceIn(0f, 1f)).toInt()
        canvas.drawPath(fillPath, veilPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopSprings()
        applyLift(0f, 0f, 0f)
    }

    private companion object {
        const val HANDLE_WIDTH = 48
        const val TEXT_GAP = 16
        const val HANDLE_GAP = 4
        const val SQUEEZE_SCALE = 0.1f
        const val LIFT_STIFFNESS = 800f
        const val LIFT_SCALE = 1.015f
        const val ARMED_SCALE = 0.96f
        const val ARMED_VEIL = 0.5f
    }
}
