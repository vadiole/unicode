package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.widget.LinearLayout
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_CAPTION
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp

class KeyboardLetters(
    context: Context,
    roll: KeyRoll,
    preview: KeyPreview,
    leading: (insets: Rect) -> View,
    onKeyDown: ((Char) -> Unit)?,
    onKey: (Char) -> Unit,
    onKeyAccessibility: ((Char) -> Unit)?,
    onDelete: (isRepeat: Boolean) -> Unit,
    onDeleteEnd: (() -> Unit)? = null,
    onHold: ((KeyView, Char) -> Unit)? = null,
    onHoldEnd: ((KeyView) -> Unit)? = null,
) : LinearLayout(context) {
    val keys: Array<KeyView>
    var keyHeight = 0
        private set
    private val rows = arrayOfNulls<LinearLayout>(ROWS.size)

    init {
        orientation = VERTICAL
        val inset = 3.dp(context)
        val insetY = VERTICAL_INSET.dp(context)
        val edge = 5.dp(context)
        val built = ArrayList<KeyView>(CHARS.length)
        for ((index, chars) in ROWS.withIndex()) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                weightSum = ROW_WEIGHT
            }
            val isFirst = index == 0
            val isLast = index == ROWS.lastIndex
            val isShort = chars.length < ROWS[0].length && !isLast
            if (isLast) row.addView(leading(Rect(inset + edge, insetY, inset, insetY)), linearParams(edge, matchParent, weight = WIDE_WEIGHT))
            for ((position, char) in chars.withIndex()) {
                val isDigit = isFirst
                val isStart = position == 0 && !isLast
                val isEnd = position == chars.lastIndex && !isLast
                val extend = if (isShort) (ROW_WEIGHT - chars.length) / 2f else 0f
                val index = built.size
                val key = KeyView(
                    context,
                    label = char.toString(),
                    labelColor = if (isDigit) R.color.windowTextSecondary else R.color.windowTextPrimary,
                    flat = isDigit,
                    insets = Rect(if (isStart) inset + edge else inset, insetY, if (isEnd) inset + edge else inset, insetY),
                    extendLeft = if (isStart) extend else 0f,
                    extendRight = if (isEnd) extend else 0f,
                    roll = roll,
                    preview = preview,
                    holdDelay = if (onHold != null) PEEK_TIMEOUT else KeyTiming.hold(),
                    holdHaptic = onHold == null,
                    firesAfterHold = onHold != null,
                    onPress = { onKey(char) },
                    onHold = if (onHold != null) ({ onHold(built[index], char) }) else null,
                )
                if (onHoldEnd != null) key.onHoldEnd = { onHoldEnd(key) }
                if (onKeyDown != null) key.onDown = { onKeyDown(char) }
                if (onKeyAccessibility != null) key.onAccessibilityClick = { onKeyAccessibility(char) }
                roll.addSlideKey(key)
                built += key
                val weight = 1f + (if (isStart || isEnd) extend else 0f)
                row.addView(key, linearParams(if (isStart || isEnd) edge else 0, matchParent, weight = weight))
            }
            if (isLast) {
                lateinit var delete: KeyView
                delete = KeyView(
                    context,
                    icon = context.getDrawable(R.drawable.ic_backspace),
                    repeats = true,
                    insets = Rect(inset, insetY, inset + edge, insetY),
                    roll = roll,
                    onPress = { onDelete(delete.isRepeating) },
                ).apply { contentDescription = context.getString(R.string.keyboard_delete) }
                if (onKeyDown != null) delete.onDown = { onKeyDown(DELETE) }
                if (onDeleteEnd != null) delete.onRelease = onDeleteEnd
                row.addView(delete, linearParams(edge, matchParent, weight = WIDE_WEIGHT))
            }
            rows[index] = row
            addView(row, linearParams(matchParent, 0))
        }
        keys = built.toTypedArray()
    }

    fun applySizing(sizing: KeyboardSearchSizing) {
        (layoutParams as? MarginLayoutParams)?.topMargin = sizing.slack
        if (keyHeight == sizing.keyHeight) return
        keyHeight = sizing.keyHeight
        for ((index, row) in rows.withIndex()) row!!.layoutParams.height = if (index == 0) sizing.digitHeight else sizing.keyHeight
        val digitLabel = fitLabel(context, TEXT_BODY, sizing.digitHeight)
        val letterLabel = fitLabel(context, TEXT_TITLE, sizing.keyHeight)
        for ((index, key) in keys.withIndex()) key.setLabelSize(if (index < ROWS[0].length) digitLabel else letterLabel)
    }

    fun setWideWidth(width: Int) {
        val row = rows[ROWS.lastIndex]!!
        row.weightSum = ROWS.last().length.toFloat()
        setFixedWidth(row.getChildAt(0), width)
        setFixedWidth(row.getChildAt(row.childCount - 1), width)
    }

    private fun setFixedWidth(view: View, width: Int) {
        val params = view.layoutParams as LayoutParams
        if (params.width == width && params.weight == 0f) return
        params.width = width
        params.weight = 0f
        view.layoutParams = params
    }

    fun setMorph(progress: Float) {
        for (key in keys) key.setMorph(progress)
    }

    companion object {
        const val FIELD_HEIGHT = 44
        const val DELETE = '\b'
        const val ROW_WEIGHT = 10f
        const val WIDE_WEIGHT = 1.5f
        val ROWS = arrayOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        val CHARS = ROWS.joinToString("")
        val PEEK_TIMEOUT: Long
            get() = 2L * KeyTiming.hold()
        private const val VERTICAL_INSET = 4
        private const val KEY_HEIGHT = 52
        private const val MIN_KEY_HEIGHT = 34
        private const val MAX_KEY_HEIGHT = 60
        private const val MAX_LABEL_SHARE = 0.45f
        private const val RESULT_HEIGHT = 48
        private const val RESULT_PADDING = 14
        private const val LINE_HEIGHT = 1.25f

        fun fitLabel(context: Context, size: Float, keyHeight: Int): Float {
            val px = size.sp(context)
            val max = keyHeight * MAX_LABEL_SHARE
            return if (px <= max) size else size * max / px
        }

        fun rowHeight(context: Context): Int =
            maxOf(RESULT_HEIGHT.dp(context), RESULT_PADDING.dp(context) + ((TEXT_SECONDARY + TEXT_CAPTION).sp(context) * LINE_HEIGHT).toInt())

        fun sizing(context: Context, heightMeasureSpec: Int, rowHeight: Int, rows: IntRange): KeyboardSearchSizing = KeyboardSearchSizing.fit(
            height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0,
            fixed = fixed(context),
            rowHeight = rowHeight,
            rows = rows,
            keyHeight = KEY_HEIGHT.dp(context),
            minKeyHeight = MIN_KEY_HEIGHT.dp(context),
            maxKeyHeight = MAX_KEY_HEIGHT.dp(context),
        )

        fun minHeight(context: Context, rowHeight: Int, rows: Int): Int =
            KeyboardSearchSizing.minHeight(fixed(context), rowHeight, rows, MIN_KEY_HEIGHT.dp(context))

        fun searchRows(context: Context, maxHeight: Int, cellSize: Int): IntRange =
            KeyboardSearchSizing.searchRows(maxHeight, fixed(context), cellSize, MIN_KEY_HEIGHT.dp(context))

        private fun fixed(context: Context): Int = FIELD_HEIGHT.dp(context) + BottomRow.height(context, BottomRow.PANEL_TOP)
    }
}
