package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.ScrollView
import androidx.annotation.DrawableRes
import androidx.core.os.ConfigurationCompat
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.groupRadius
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent
import java.util.Locale

internal class KeyboardMenu(context: Context, spanCount: Int) : ScrollView(context) {
    class Item(@DrawableRes val icon: Int, val label: String, val isEnabled: Boolean, val onClick: () -> Unit)

    private val grid = TileGrid(context, spanCount)
    private val tiles = ArrayList<TileView>(3)
    private var focusedTile: TileView? = null

    var isInteractive = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) cancelTouches()
        }

    val hasAccessibilityFocus: Boolean
        get() = focusedTile != null

    val firstItem: TileView?
        get() = tiles.firstOrNull { it.visibility == VISIBLE }

    init {
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(grid, frameParams(matchParent, wrapContent))
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.keyboard_more_options))
    }

    fun setItems(items: List<Item>) {
        while (tiles.size < items.size) {
            val tile = TileView(context) { view, focused ->
                if (focused) focusedTile = view else if (focusedTile === view) focusedTile = null
            }
            tiles += tile
            grid.addView(tile)
        }
        for (index in tiles.indices) {
            val tile = tiles[index]
            val item = items.getOrNull(index)
            tile.visibility = if (item == null) GONE else VISIBLE
            if (item != null) tile.bind(item)
        }
        focusedTile = null
        scrollTo(0, 0)
    }

    fun refreshSurface() {
        for (tile in tiles) tile.refreshSurface()
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked != MotionEvent.ACTION_DOWN) && super.dispatchTouchEvent(event)

    private class TileGrid(context: Context, private val spanCount: Int) : ViewGroup(context) {
        private val padding = KeyboardView.TABLE_PADDING.dp(context) - BottomRow.HALF.dp(context)
        private val top = (BottomRow.GRID_TOP - BottomRow.HALF).dp(context)
        private val perRow = maxOf(1, spanCount / TILE_SPAN)

        override fun shouldDelayChildPressedState(): Boolean = false

        private fun tileLeft(width: Int, slot: Int): Int = padding + (width - 2 * padding) * slot * TILE_SPAN / spanCount

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            var height = top
            var rowHeight = 0
            var slot = 0
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child.visibility == GONE) continue
                val tileWidth = tileLeft(width, slot + 1) - tileLeft(width, slot)
                child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                rowHeight = maxOf(rowHeight, child.measuredHeight)
                if (++slot == perRow) {
                    height += rowHeight
                    rowHeight = 0
                    slot = 0
                }
            }
            height += rowHeight + top
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            var y = top
            var rowHeight = 0
            var slot = 0
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child.visibility == GONE) continue
                val left = tileLeft(width, slot)
                child.layout(left, y, left + child.measuredWidth, y + child.measuredHeight)
                rowHeight = maxOf(rowHeight, child.measuredHeight)
                if (++slot == perRow) {
                    y += rowHeight
                    rowHeight = 0
                    slot = 0
                }
            }
        }
    }

    class TileView(context: Context, private val onAccessibilityFocus: (TileView, Boolean) -> Unit) : View(context) {
        private val inset = BottomRow.HALF.dp(context).toFloat()
        private val iconSize = ICON_SIZE.dp(context)
        private val iconTop = ICON_TOP.dp(context)
        private val labelTop = iconTop + iconSize + LABEL_GAP.dp(context)
        private val labelSide = LABEL_SIDE.dp(context)
        private val labelBottom = LABEL_BOTTOM.dp(context)
        private val minHeight = MIN_HEIGHT.dp(context)
        private val radius = groupRadius(context).toFloat()
        private val shadeOffset = keyShadeOffset(context)
        private val contentColor = context.getColor(R.color.windowTextPrimary)
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_SECONDARY.sp(context)
            typeface = fontRegular
            color = contentColor
            textLocale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
        }
        private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shape = Path()
        private val shapeRect = RectF()
        private var iconRes = 0
        private var icon: Drawable? = null
        private var label = ""
        private var layout: StaticLayout? = null
        private var onClick: () -> Unit = {}

        init {
            isClickable = true
            isFocusable = true
            isHapticFeedbackEnabled = false
            setOnClickListener { onClick() }
            refreshSurface()
        }

        fun bind(item: Item) {
            if (iconRes != item.icon) {
                iconRes = item.icon
                icon = context.getDrawable(item.icon)?.mutate()?.apply { setTint(contentColor) }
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

        fun refreshSurface() {
            keyPaint.color = KeyboardSurfaces.key
            shadePaint.color = KeyboardSurfaces.keyShade
            pressPaint.color = KeyboardSurfaces.keyPress
            invalidate()
        }

        @SuppressLint("WrongConstant")
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val labelWidth = (width - 2 * (inset.toInt() + labelSide)).coerceAtLeast(1)
            val text = layout?.takeIf { it.width == labelWidth } ?: StaticLayout.Builder.obtain(label, 0, label.length, textPaint, labelWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .build()
                .also { layout = it }
            setMeasuredDimension(width, maxOf(minHeight, labelTop + text.height + labelBottom) + 2 * inset.toInt())
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            shapeRect.set(inset, inset, w - inset, h - inset - shadeOffset)
            shape.rewind()
            shape.addSquircle(shapeRect, radius)
            placeIcon()
        }

        private fun placeIcon() {
            val left = (width - iconSize) / 2
            val top = inset.toInt() + iconTop
            icon?.setBounds(left, top, left + iconSize, top + iconSize)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(0f, shadeOffset)
            canvas.drawPath(shape, shadePaint)
            canvas.translate(0f, -shadeOffset)
            canvas.drawPath(shape, keyPaint)
            if (isPressed && isEnabled) canvas.drawPath(shape, pressPaint)
            icon?.draw(canvas)
            val text = layout ?: return
            val save = canvas.save()
            canvas.translate((width - text.width) / 2f, inset + labelTop)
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
        const val TILE_SPAN = 2
        const val ICON_SIZE = 24
        const val ICON_TOP = 14
        const val LABEL_GAP = 6
        const val LABEL_SIDE = 4
        const val LABEL_BOTTOM = 10
        const val MIN_HEIGHT = 76
    }
}
