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
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import androidx.annotation.DrawableRes
import androidx.core.os.ConfigurationCompat
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.groupRadius
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent
import java.util.Locale

internal class KeyboardMenu(context: Context) : ScrollView(context) {
    class Item(@DrawableRes val icon: Int, val label: String, val isEnabled: Boolean, val onClick: () -> Unit)

    private val grid = TileGrid(context)
    private val tiles = ArrayList<TileView>(4)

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
            val tile = TileView(context)
            tiles += tile
            grid.addView(tile)
        }
        for (index in tiles.indices) {
            val tile = tiles[index]
            val item = items.getOrNull(index)
            tile.visibility = if (item == null) GONE else VISIBLE
            if (item != null) tile.bind(item)
        }
        scrollTo(0, 0)
    }

    fun refreshSurface() {
        for (tile in tiles) tile.refreshSurface()
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private class TileGrid(context: Context) : ViewGroup(context) {
        private val padding = KeyboardView.TABLE_PADDING.dp(context) - BottomRow.HALF.dp(context)
        private val top = (BottomRow.GRID_TOP - BottomRow.HALF).dp(context)
        private val wideWidth = WIDE_WIDTH.dp(context)
        private var perRow = COLUMNS

        override fun shouldDelayChildPressedState(): Boolean = false

        private fun fitsWords(columnWidth: Int): Boolean {
            for (index in 0 until childCount) {
                val child = getChildAt(index) as TileView
                if (child.visibility != GONE && !child.fitsWords(columnWidth)) return false
            }
            return true
        }

        private fun tileLeft(width: Int, slot: Int): Int = padding + (width - 2 * padding) * slot / perRow

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            perRow = if (width >= wideWidth) COLUMNS_WIDE else COLUMNS
            while (perRow > 1 && !fitsWords((width - 2 * padding) / perRow)) perRow /= 2
            var tileHeight = 0
            var count = 0
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child.visibility == GONE) continue
                val slot = count++ % perRow
                val tileWidth = tileLeft(width, slot + 1) - tileLeft(width, slot)
                child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                tileHeight = maxOf(tileHeight, child.measuredHeight)
            }
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child.visibility == GONE || child.measuredHeight == tileHeight) continue
                child.measure(MeasureSpec.makeMeasureSpec(child.measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tileHeight, MeasureSpec.EXACTLY))
            }
            val rows = (count + perRow - 1) / perRow
            setMeasuredDimension(width, 2 * top + rows * tileHeight)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            var count = 0
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child.visibility == GONE) continue
                val left = tileLeft(width, count % perRow)
                val y = top + count / perRow * child.measuredHeight
                child.layout(left, y, left + child.measuredWidth, y + child.measuredHeight)
                count++
            }
        }
    }

    class TileView(context: Context) : View(context) {
        private val inset = BottomRow.HALF.dp(context).toFloat()
        private val iconSize = ICON_SIZE.dp(context)
        private val iconStart = inset.toInt() + ICON_START.dp(context)
        private val labelStart = iconStart + iconSize + LABEL_GAP.dp(context)
        private val labelEnd = inset.toInt() + LABEL_END.dp(context)
        private val labelPadding = LABEL_PADDING.dp(context)
        private val minHeight = MIN_HEIGHT.dp(context)
        private val radius = groupRadius(context).toFloat()
        private val shadeOffset = keyShadeOffset(context)
        private val contentColor = context.getColor(R.color.windowTextPrimary)
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_BODY.sp(context)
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
        private var labelLeft = 0f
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

        fun fitsWords(width: Int): Boolean {
            val room = width - labelStart - labelEnd
            return label.split(' ').all { textPaint.measureText(it) <= room }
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
            val labelWidth = (width - labelStart - labelEnd).coerceAtLeast(1)
            val text = layout?.takeIf { it.width == labelWidth } ?: StaticLayout.Builder.obtain(label, 0, label.length, textPaint, labelWidth)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .build()
                .also {
                    layout = it
                    labelLeft = it.blockLeft()
                }
            val wanted = maxOf(minHeight, text.height + 2 * labelPadding) + 2 * inset.toInt()
            setMeasuredDimension(width, resolveSize(wanted, heightMeasureSpec))
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            shapeRect.set(inset, inset, w - inset, h - inset - shadeOffset)
            shape.rewind()
            shape.addSquircle(shapeRect, radius)
            placeIcon()
        }

        private fun placeIcon() {
            val top = (height - shadeOffset.toInt() - iconSize) / 2
            icon?.setBounds(iconStart, top, iconStart + iconSize, top + iconSize)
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
            canvas.translate(labelStart - labelLeft, (height - shadeOffset - text.height) / 2f)
            text.draw(canvas)
            canvas.restoreToCount(save)
        }

        override fun hasOverlappingRendering(): Boolean = false

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    }

    private companion object {
        const val COLUMNS = 2
        const val COLUMNS_WIDE = 4
        const val WIDE_WIDTH = 560
        const val ICON_SIZE = 24
        const val ICON_START = 14
        const val LABEL_GAP = 12
        const val LABEL_END = 12
        const val LABEL_PADDING = 8
        const val MIN_HEIGHT = 52
    }
}
