package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import vadiole.unicode.R
import vadiole.unicode.ui.common.hairline

internal class HeaderDivider(context: Context) {
    private val paint = Paint().apply { color = context.getColor(R.color.windowDivider) }
    private val thickness = hairline(context).toFloat()

    fun draw(canvas: Canvas, width: Int, bottom: Int) = canvas.drawRect(0f, bottom - thickness, width.toFloat(), bottom.toFloat(), paint)
}
