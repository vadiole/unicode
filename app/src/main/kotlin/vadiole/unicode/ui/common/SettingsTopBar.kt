package vadiole.unicode.ui.common

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat.setAccessibilityHeading
import androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener
import androidx.core.view.updatePadding
import vadiole.unicode.R

class SettingsTopBar(context: Context, title: String, onBack: () -> Unit) : FrameLayout(context) {
    private val barHeight = 48.dp(context)
    private val borderPaint = android.graphics.Paint().apply {
        color = context.getColor(R.color.floatingBorder)
        strokeWidth = borderWidth(context)
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer1))
        setWillNotDraw(false)
        addView(IconButton(context, context.getDrawable(R.drawable.ic_chevron_left)!!, floating = false).apply {
            setPadding(4.dp(context), 0, 4.dp(context), 0)
            contentDescription = context.getString(R.string.settings_back)
            onClick = { onBack() }
        }, frameParams(56.dp(context), barHeight, Gravity.START or Gravity.BOTTOM))
        addView(TextView(context).apply {
            textSize = TEXT_TITLE
            typeface = fontSemibold
            includeFontPadding = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            textAlignment = TEXT_ALIGNMENT_VIEW_START
            setTextColor(context.getColor(R.color.windowTextPrimary))
            text = title
            setAccessibilityHeading(this, true)
        }, frameParams(wrapContent, barHeight, Gravity.START or Gravity.BOTTOM, marginStart = 56.dp(context)))
        setOnApplyWindowInsetsListener(this) { _, insets ->
            updatePadding(left = insets.systemBarsAndCutout.left, top = insets.statusBars.top, right = insets.systemBarsAndCutout.right)
            insets
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(barHeight + paddingTop, MeasureSpec.EXACTLY))
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val y = height - borderPaint.strokeWidth / 2f
        canvas.drawLine(0f, y, width.toFloat(), y, borderPaint)
    }
}
