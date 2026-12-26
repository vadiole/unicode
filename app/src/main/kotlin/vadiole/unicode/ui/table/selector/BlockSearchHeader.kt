package vadiole.unicode.ui.table.selector

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import vadiole.unicode.R
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.SearchField
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.exactly
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.onClick

internal class BlockSearchHeader(
    context: Context,
    private val topInset: Int,
    onQueryChanged: (String) -> Unit,
    onSubmit: () -> Unit,
) : FrameLayout(context) {
    private val edge = EDGE_DP.dp(context)
    private val fieldHeight = FIELD_HEIGHT_DP.dp(context)
    private val iconSize = ICON_SIZE_DP.dp(context)
    private val iconStart = ICON_START_DP.dp(context)
    private val clearSize = fieldHeight
    private val surfacePaint = Paint().apply { color = context.getColor(R.color.layer1) }
    private val dividerPaint = Paint().apply {
        strokeWidth = 1f
        color = context.getColor(R.color.windowDivider)
    }
    private val fill = SquircleDrawable(FIELD_RADIUS_DP.dp(context), color = context.getColor(R.color.searchFieldFill))
    private val icon = context.getDrawable(R.drawable.ic_search)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private val report = { query: String ->
        clearButton.visibility = if (query.isEmpty()) GONE else VISIBLE
        onQueryChanged(query)
    }
    private val field = SearchField(context, report).apply {
        hint = context.getString(R.string.search_hint)
        minHeight = fieldHeight
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setPaddingRelative(iconStart + iconSize + ICON_GAP_DP.dp(context), 0, clearSize, 0)
        setOnEditorActionListener { _, action, event ->
            val isEnter = action == EditorInfo.IME_NULL && event?.keyCode == KeyEvent.KEYCODE_ENTER
            val submits = action == EditorInfo.IME_ACTION_SEARCH || (isEnter && event?.action == KeyEvent.ACTION_DOWN)
            if (submits) onSubmit()
            submits || isEnter
        }
    }
    private val clearButton: IconButton = IconButton(
        context = context,
        icon = context.getDrawable(R.drawable.ic_close)!!,
        iconSize = CLEAR_ICON_DP.dp(context),
        size = clearSize,
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
        rippleRadius = fieldHeight / 2 - CLEAR_RIPPLE_INSET_DP.dp(context),
    ).apply {
        contentDescription = context.getString(R.string.keyboard_clear)
        visibility = GONE
        onClick = { clear() }
    }

    init {
        setWillNotDraw(false)
        addView(field)
        addView(clearButton)
    }

    fun reset() {
        clear()
        field.clearFocus()
    }

    private fun clear() {
        if (field.text.isEmpty()) return
        field.clearQuery()
        report("")
    }

    fun hideKeyboard() = field.hideKeyboard()

    fun traverseBefore(id: Int) {
        field.accessibilityTraversalBefore = id
        clearButton.accessibilityTraversalBefore = id
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = true

    fun type(event: KeyEvent): Boolean {
        if (field.hasFocus() || !event.isPrintingKey || event.isCtrlPressed || event.isAltPressed) return false
        field.requestFocus()
        return field.dispatchKeyEvent(event)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        field.measure(exactly(width - 2 * edge), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        clearButton.measure(exactly(clearSize), exactly(clearSize))
        setMeasuredDimension(width, topInset + edge + field.measuredHeight + edge)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val fieldTop = topInset + edge
        val fieldBottom = fieldTop + field.measuredHeight
        field.layout(edge, fieldTop, width - edge, fieldBottom)
        fill.setBounds(edge, fieldTop, width - edge, fieldBottom)
        val centerY = (fieldTop + fieldBottom) / 2
        val iconLeft = if (isRtl) width - edge - iconStart - iconSize else edge + iconStart
        icon.setBounds(iconLeft, centerY - iconSize / 2, iconLeft + iconSize, centerY + iconSize / 2)
        val clearLeft = if (isRtl) edge else width - edge - clearSize
        clearButton.layout(clearLeft, centerY - clearSize / 2, clearLeft + clearSize, centerY + clearSize / 2)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint)
        fill.draw(canvas)
        icon.draw(canvas)
        canvas.drawLine(0f, height - 0.5f, width.toFloat(), height - 0.5f, dividerPaint)
    }

    private companion object {
        const val EDGE_DP = 12
        const val FIELD_HEIGHT_DP = 40
        const val FIELD_RADIUS_DP = 12
        const val ICON_SIZE_DP = 20
        const val ICON_START_DP = 10
        const val ICON_GAP_DP = 8
        const val CLEAR_ICON_DP = 18
        const val CLEAR_RIPPLE_INSET_DP = 6
    }
}
