package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.annotation.DrawableRes
import androidx.core.os.ConfigurationCompat
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent
import java.util.Locale
import kotlin.math.ceil

internal class KeyboardMenu(context: Context) : FrameLayout(context) {
    class Item(@DrawableRes val icon: Int, val label: String, val isEnabled: Boolean, val onClick: () -> Unit)

    private val surface = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.squircle { KeyboardSurfaces.BUBBLE_RADIUS.dp(context) })
    private var surfaceVersion = -1
    private val minWidth = MIN_WIDTH.dp(context)
    private val maxWidth = MAX_WIDTH.dp(context)
    private var widthLimit = maxWidth
    private var heightLimit = 0
    private val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val rows = ArrayList<MenuItemView>(3)
    private var focusedRow: MenuItemView? = null
    private val margin = MARGIN.dp(context)
    private val overlap = OVERLAP.dp(context)
    private val spring = SpringAnimator(
        KeyboardView.SLOT_IN_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { applyProgress(it) },
        onEnd = { canceled -> if (!canceled) settle() },
    )

    val isOpen: Boolean
        get() = spring.target == 1f

    var isInteractive = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) cancelTouches()
        }

    val hasAccessibilityFocus: Boolean
        get() = focusedRow != null

    val firstItem: MenuItemView?
        get() = rows.firstOrNull { it.visibility == VISIBLE }

    init {
        background = surface
        val padding = VERTICAL_PADDING.dp(context)
        val scroll = MenuScroll(context).apply {
            setPadding(0, padding, 0, padding)
            addView(stack, frameParams(matchParent, wrapContent))
        }
        addView(scroll, frameParams(matchParent, wrapContent))
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.keyboard_more_options))
    }

    fun setItems(items: List<Item>) {
        while (rows.size < items.size) {
            val row = MenuItemView(context) { view, focused ->
                if (focused) focusedRow = view else if (focusedRow === view) focusedRow = null
            }
            rows += row
            stack.addView(row, linearParams(matchParent, wrapContent))
        }
        for (index in rows.indices) {
            val row = rows[index]
            val item = items.getOrNull(index)
            row.visibility = if (item == null) GONE else VISIBLE
            if (item != null) row.bind(item)
        }
        focusedRow = null
    }

    fun refreshSurface() {
        surface.setFill(KeyboardSurfaces.floating)
        if (surfaceVersion == KeyboardSurfaces.version) return
        surfaceVersion = KeyboardSurfaces.version
        surface.rebuildPath()
        for (row in rows) row.refreshHighlight()
    }

    fun open() {
        visibility = VISIBLE
        isInteractive = true
        setHardwareLayer(true)
        spring.stiffness = KeyboardView.SLOT_IN_STIFFNESS
        spring.animateTo(1f)
    }

    fun close(animate: Boolean) {
        isInteractive = false
        if (animate) {
            setHardwareLayer(true)
            spring.stiffness = KeyboardView.SLOT_OUT_STIFFNESS
            spring.animateTo(0f)
        } else {
            spring.snapTo(0f)
        }
    }

    fun finishClosing() {
        if (spring.isRunning) spring.snapTo(0f)
    }

    fun place(area: Rect, headerBottom: Int, keysTop: Int, anchorX: Float, anchorY: Float) {
        val minTop = area.top + margin
        val maxBottom = area.bottom - margin
        widthLimit = area.width() - margin * 2
        heightLimit = maxBottom - minTop
        measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val height = measuredHeight
        val gridBottom = keysTop - margin
        val bottom = if (gridBottom - height >= minTop) gridBottom else maxBottom
        val top = minOf(headerBottom - overlap, bottom - height).coerceAtLeast(minTop)
        val left = area.left + margin
        layout(left, top, left + measuredWidth, top + height)
        pivotX = anchorX - left
        pivotY = anchorY - top
    }

    private fun applyProgress(progress: Float) {
        val scale = MIN_SCALE + (1f - MIN_SCALE) * progress
        alpha = progress
        scaleX = scale
        scaleY = scale
    }

    private fun settle() {
        if (!isOpen) visibility = GONE
        setHardwareLayer(false)
    }

    private fun setHardwareLayer(enabled: Boolean) {
        val type = if (enabled) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE
        if (layerType != type) setLayerType(type, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var natural = 0
        for (row in rows) if (row.visibility == VISIBLE) natural = maxOf(natural, row.naturalWidth())
        val width = natural.coerceIn(minOf(minWidth, widthLimit), minOf(maxWidth, widthLimit).coerceAtLeast(0))
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightLimit.coerceAtLeast(0), MeasureSpec.AT_MOST))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked != MotionEvent.ACTION_DOWN) && super.dispatchTouchEvent(event)

    private class MenuScroll(context: Context) : ScrollView(context) {
        override fun shouldDelayChildPressedState(): Boolean = false
    }

    class MenuItemView(context: Context, private val onAccessibilityFocus: (MenuItemView, Boolean) -> Unit) : View(context) {
        private val iconSize = ICON_SIZE.dp(context)
        private val iconStart = ICON_START.dp(context)
        private val labelStart = LABEL_START.dp(context)
        private val labelEnd = LABEL_END.dp(context)
        private val minRowHeight = MIN_ROW_HEIGHT.dp(context)
        private val labelPadding = LABEL_PADDING.dp(context)
        private val highlightInsetX = HIGHLIGHT_INSET_X.dp(context).toFloat()
        private val highlightInsetY = HIGHLIGHT_INSET_Y.dp(context).toFloat()
        private val iconColor = context.getColor(R.color.windowTextPrimary)
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_BODY.sp(context)
            typeface = fontRegular
            color = iconColor
            textLocale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
        }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val highlightPath = Path()
        private val highlightRect = RectF()
        private var iconRes = 0
        private var icon: Drawable? = null
        private var label = ""
        private var layout: StaticLayout? = null
        private var onClick: () -> Unit = {}

        init {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        fun bind(item: Item) {
            if (iconRes != item.icon) {
                iconRes = item.icon
                icon = context.getDrawable(item.icon)?.mutate()?.apply { setTint(iconColor) }
                placeIcon()
            }
            if (label != item.label) {
                label = item.label
                layout = null
                contentDescription = item.label
                requestLayout()
            }
            isEnabled = item.isEnabled
            alpha = if (item.isEnabled) 1f else DISABLED_ALPHA
            onClick = item.onClick
        }

        fun naturalWidth(): Int = labelStart + ceil(Layout.getDesiredWidth(label, textPaint)).toInt() + labelEnd

        fun refreshHighlight() {
            updateHighlight()
            invalidate()
        }

        @SuppressLint("WrongConstant")
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val labelWidth = (width - labelStart - labelEnd).coerceAtLeast(1)
            val current = layout?.takeIf { it.width == labelWidth } ?: StaticLayout.Builder.obtain(label, 0, label.length, textPaint, labelWidth)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .build()
                .also { layout = it }
            setMeasuredDimension(width, maxOf(minRowHeight, current.height + labelPadding * 2))
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            updateHighlight()
            placeIcon()
        }

        private fun placeIcon() {
            val top = (height - iconSize) / 2
            icon?.setBounds(iconStart, top, iconStart + iconSize, top + iconSize)
        }

        private fun updateHighlight() {
            highlightPaint.color = KeyboardSurfaces.keyPress
            highlightRect.set(highlightInsetX, highlightInsetY, width - highlightInsetX, height - highlightInsetY)
            highlightPath.rewind()
            highlightPath.addSquircle(highlightRect, (KeyboardSurfaces.BUBBLE_RADIUS - HIGHLIGHT_INSET_X).dp(context))
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (isPressed && isEnabled) canvas.drawPath(highlightPath, highlightPaint)
            icon?.draw(canvas)
            val text = layout ?: return
            val save = canvas.save()
            canvas.translate(labelStart.toFloat(), (height - text.height) / 2f)
            text.draw(canvas)
            canvas.restoreToCount(save)
        }

        override fun hasOverlappingRendering(): Boolean = false

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(event)
            val type = event.eventType
            if (type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED || type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) {
                onAccessibilityFocus(this, type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
            }
        }
    }

    private companion object {
        const val MARGIN = 8
        const val OVERLAP = 2
        const val MIN_SCALE = 0.92f
        const val MIN_WIDTH = 200
        const val MAX_WIDTH = 280
        const val VERTICAL_PADDING = 4
        const val ICON_SIZE = 24
        const val ICON_START = 16
        const val LABEL_START = 56
        const val LABEL_END = 20
        const val MIN_ROW_HEIGHT = 48
        const val LABEL_PADDING = 6
        const val HIGHLIGHT_INSET_X = 4
        const val HIGHLIGHT_INSET_Y = 2
    }
}
