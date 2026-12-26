package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.BidiFormatter
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import java.util.Locale
import vadiole.unicode.R

val Context.isLanguageRtl: Boolean
    get() = TextUtils.getLayoutDirectionFromLocale(Locale.forLanguageTag(getString(R.string.lang_tag))) == View.LAYOUT_DIRECTION_RTL

fun View.setRootDirection(mirrors: Boolean = true) {
    val isRtl = context.isLanguageRtl
    layoutDirection = if (mirrors && isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    textDirection = if (isRtl) View.TEXT_DIRECTION_ANY_RTL else View.TEXT_DIRECTION_INHERIT
}

fun Context.wrapBidi(text: String): String = if (isLanguageRtl) BidiFormatter.getInstance(true).unicodeWrap(text) else text

val View.isRtl: Boolean
    get() {
        var view = this
        while (!view.isLayoutDirectionResolved) view = view.parent as? View ?: return false
        return view.layoutDirection == View.LAYOUT_DIRECTION_RTL
    }

val View.endSign: Int
    get() = if (isRtl) -1 else 1

fun View.mirrorX(x: Float): Float = if (isRtl) width - x else x

inline fun View.drawMirrored(canvas: Canvas, draw: () -> Unit) {
    val mirrors = isRtl
    if (mirrors) {
        canvas.save()
        canvas.scale(-1f, 1f, width / 2f, 0f)
    }
    draw()
    if (mirrors) canvas.restore()
}

fun ViewGroup.layoutRelative(child: View, start: Int, top: Int, end: Int, bottom: Int) {
    if (isRtl) child.layout(width - end, top, width - start, bottom) else child.layout(start, top, end, bottom)
}

fun Drawable.setBoundsRelative(host: View, start: Int, top: Int, end: Int, bottom: Int) {
    if (host.isRtl) setBounds(host.width - end, top, host.width - start, bottom) else setBounds(start, top, end, bottom)
}

fun Rect.setRelative(host: View, start: Int, top: Int, end: Int, bottom: Int) {
    if (host.isRtl) set(host.width - end, top, host.width - start, bottom) else set(start, top, end, bottom)
}

fun RectF.setRelative(host: View, start: Float, top: Float, end: Float, bottom: Float) {
    if (host.isRtl) set(host.width - end, top, host.width - start, bottom) else set(start, top, end, bottom)
}
