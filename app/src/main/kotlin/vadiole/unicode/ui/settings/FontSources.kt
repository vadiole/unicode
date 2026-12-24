package vadiole.unicode.ui.settings

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.text.Layout
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.core.os.ConfigurationCompat
import kotlin.math.abs
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular

class FontSources(context: Context) : ViewGroup(context) {
    private class Source(val name: String, val url: String)

    private inner class Link(val source: Source) : View(context) {
        var start = 0
        var end = 0
        val area = RectF()
        private val path = Path()
        private var highlight = 0f
        private val fade = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = RELEASE_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                highlight = it.animatedValue as Float
                invalidate()
            }
        }
        private var downX = 0f
        private var downY = 0f

        init {
            isClickable = true
            isFocusable = true
            contentDescription = SpannableString(source.name).apply { setSpan(URLSpan(source.url), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            setOnClickListener { open(source.url) }
        }

        override fun setPressed(pressed: Boolean) {
            if (pressed == isPressed) return
            super.setPressed(pressed)
            fade.cancel()
            if (pressed) {
                highlight = 1f
                invalidate()
            } else {
                fade.start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (highlight <= 0f && !isFocused) return
            highlightPaint.alpha = (highlightAlpha * maxOf(highlight, if (isFocused) 1f else 0f)).toInt()
            path.rewind()
            path.addSquircle(area, pressRadius.toFloat())
            canvas.drawPath(path, highlightPaint)
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    drawableHotspotChanged(event.x, event.y)
                    isPressed = true
                }
                MotionEvent.ACTION_MOVE -> if (isPressed && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)) isPressed = false
                MotionEvent.ACTION_UP -> if (isPressed) {
                    isPressed = false
                    performClick()
                }
                MotionEvent.ACTION_CANCEL -> isPressed = false
            }
            return true
        }
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val side = 16.dp(context)
    private val gapAbove = GAP_ABOVE.dp(context)
    private val gapBelow = GAP_BELOW.dp(context)
    private val edgeReach = EDGE_REACH.dp(context)
    private val pressPadX = 3.dp(context)
    private val pressPadY = 3.dp(context)
    private val pressRadius = 6.dp(context)
    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY, resources.displayMetrics)
        typeface = fontRegular
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.ripple) }
    private val highlightAlpha = highlightPaint.alpha
    private val links = listOf(
        Source("Google\u00A0Fonts", "https://fonts.google.com"),
        Source("Noto", "https://fonts.google.com/noto"),
        Source("Unifont", "https://unifoundry.com/unifont/"),
    ).map(::Link)
    private val text: CharSequence
    private var layout: StaticLayout? = null

    val gapBelowPx: Int
        get() = gapBelow

    init {
        setWillNotDraw(false)
        clipChildren = false
        val language = ConfigurationCompat.getLocales(resources.configuration)[0]?.language
        val separator = if (language == "ja" || language == "zh") "、" else ", "
        val list = SpannableStringBuilder()
        for ((index, link) in links.withIndex()) {
            if (index > 0) list.append(separator)
            link.start = list.length
            list.append(link.source.name)
            link.end = list.length
            list.setSpan(UnderlineSpan(), link.start, link.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val template = context.getString(R.string.fonts_sources, PLACEHOLDER)
        val at = template.indexOf(PLACEHOLDER).coerceAtLeast(0)
        text = SpannableStringBuilder(template).replace(at, at + PLACEHOLDER.length, list)
        for (link in links) {
            link.start += at
            link.end += at
            addView(link)
        }
        contentDescription = template.replace(PLACEHOLDER, "").trim()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun open(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.about_no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val textWidth = maxOf(0, width - side * 2)
        val layout = layout?.takeIf { it.width == textWidth } ?: StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
            .also { layout = it }
        val height = gapAbove + layout.height + gapBelow
        for (link in links) link.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val layout = layout ?: return
        val lastLine = layout.lineCount - 1
        for ((index, link) in links.withIndex()) {
            val line = layout.getLineForOffset(link.start)
            val textLeft = side + layout.getPrimaryHorizontal(link.start)
            val textRight = side + if (layout.getLineForOffset(link.end) == line) layout.getPrimaryHorizontal(link.end) else layout.getLineRight(line)
            val previous = links.getOrNull(index - 1)?.takeIf { layout.getLineForOffset(it.end) == line }
            val next = links.getOrNull(index + 1)?.takeIf { layout.getLineForOffset(it.start) == line }
            val left = if (previous != null) (side + layout.getPrimaryHorizontal(previous.end) + textLeft) / 2f else maxOf(0f, textLeft - edgeReach)
            val right = if (next != null) (textRight + side + layout.getPrimaryHorizontal(next.start)) / 2f else minOf(width.toFloat(), textRight + edgeReach)
            val lineTop = gapAbove + layout.getLineTop(line)
            val lineBottom = gapAbove + layout.getLineBottom(line)
            val top = if (line == 0) 0 else lineTop
            val bottom = if (line == lastLine) height else lineBottom
            link.layout(left.toInt(), top, right.toInt(), bottom)
            link.area.set(textLeft - pressPadX - left.toInt(), (lineTop - pressPadY - top).toFloat(), textRight + pressPadX - left.toInt(), (lineBottom + pressPadY - top).toFloat())
            link.invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout ?: return
        canvas.save()
        canvas.translate(side.toFloat(), gapAbove.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }

    private companion object {
        const val PLACEHOLDER = "\uE000"
        const val GAP_ABOVE = 8
        const val GAP_BELOW = 16
        const val EDGE_REACH = 12
        const val RELEASE_MS = 150L
    }
}
