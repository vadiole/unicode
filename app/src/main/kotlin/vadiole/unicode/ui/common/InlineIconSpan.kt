package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ReplacementSpan
import kotlin.math.roundToInt

class InlineIconSpan(private val icon: Drawable) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) paint.getFontMetricsInt(fm)
        return iconSize(paint)
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val size = iconSize(paint)
        val left = x.roundToInt()
        val iconTop = (y + (paint.ascent() + paint.descent()) / 2f - size / 2f).roundToInt()
        icon.setBounds(left, iconTop, left + size, iconTop + size)
        icon.draw(canvas)
    }

    private fun iconSize(paint: Paint): Int = ((paint.descent() - paint.ascent()) * SIZE).roundToInt()

    private companion object {
        const val SIZE = 0.9f
    }
}
