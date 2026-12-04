package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewConfiguration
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
import vadiole.unicode.ui.common.wrapContent

class KeyboardLetters(
    context: Context,
    keyHeight: Int,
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

    init {
        orientation = VERTICAL
        val inset = 3.dp(context)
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
            val top = if (isFirst) inset + edge else inset
            val height = keyHeight + top - inset
            if (isLast) row.addView(leading(Rect(inset + edge, inset, inset, inset)), linearParams(edge, height, weight = WIDE_WEIGHT))
            for ((position, char) in chars.withIndex()) {
                val isDigit = isFirst
                val isStart = position == 0 && !isLast
                val isEnd = position == chars.lastIndex && !isLast
                val extend = if (isShort) (ROW_WEIGHT - chars.length) / 2f else 0f
                val index = built.size
                val key = KeyView(
                    context,
                    label = char.toString(),
                    cornerRadius = 9f,
                    labelSize = fitLabel(context, if (isDigit) TEXT_BODY else TEXT_TITLE, keyHeight),
                    labelColor = if (isDigit) R.color.windowTextSecondary else R.color.windowTextPrimary,
                    flat = isDigit,
                    insets = Rect(if (isStart) inset + edge else inset, top, if (isEnd) inset + edge else inset, inset),
                    extendLeft = if (isStart) extend else 0f,
                    extendRight = if (isEnd) extend else 0f,
                    roll = roll,
                    preview = preview,
                    holdDelay = if (onHold != null) PEEK_TIMEOUT else ViewConfiguration.getLongPressTimeout().toLong(),
                    holdHaptic = onHold == null,
                    firesAfterHold = onHold != null,
                    onPress = { onKey(char) },
                    onHold = if (onHold != null) ({ onHold(built[index], char) }) else null,
                )
                if (onHoldEnd != null) key.onHoldEnd = { onHoldEnd(key) }
                if (onKeyDown != null) key.onDown = { onKeyDown(char) }
                if (onKeyAccessibility != null) key.onAccessibilityClick = { onKeyAccessibility(char) }
                built += key
                val weight = 1f + (if (isStart || isEnd) extend else 0f)
                row.addView(key, linearParams(if (isStart || isEnd) edge else 0, height, weight = weight))
            }
            if (isLast) {
                lateinit var delete: KeyView
                delete = KeyView(
                    context,
                    icon = context.getDrawable(R.drawable.ic_backspace),
                    repeats = true,
                    cornerRadius = 9f,
                    flat = true,
                    insets = Rect(inset, inset, inset + edge, inset),
                    roll = roll,
                    onPress = { onDelete(delete.isRepeating) },
                ).apply { contentDescription = context.getString(R.string.keyboard_delete) }
                if (onKeyDown != null) delete.onDown = { onKeyDown(DELETE) }
                if (onDeleteEnd != null) delete.onRelease = onDeleteEnd
                row.addView(delete, linearParams(edge, height, weight = WIDE_WEIGHT))
            }
            addView(row, linearParams(matchParent, wrapContent))
        }
        keys = built.toTypedArray()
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
            get() = 2L * ViewConfiguration.getLongPressTimeout()
        private const val HEIGHT_SHARE = 0.5f
        private const val LETTERS_PADDING = 4
        private const val KEY_HEIGHT = 42
        private const val MIN_KEY_HEIGHT = 34
        private const val MAX_LABEL_SHARE = 0.45f
        private const val BOTTOM_ROW_HEIGHT = 60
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

        fun sizing(context: Context, rowHeight: Int): KeyboardSearchSizing = KeyboardSearchSizing.fit(
            budget = (context.resources.configuration.screenHeightDp * HEIGHT_SHARE).toInt().dp(context),
            fixed = FIELD_HEIGHT.dp(context) + LETTERS_PADDING.dp(context) + BOTTOM_ROW_HEIGHT.dp(context),
            rowHeight = rowHeight,
            keyRows = ROWS.size,
            keyHeight = KEY_HEIGHT.dp(context),
            minKeyHeight = MIN_KEY_HEIGHT.dp(context),
        )
    }
}
