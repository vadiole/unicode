package vadiole.unicode.ui.details

import android.content.Context
import android.os.Build
import android.text.StaticLayout
import vadiole.unicode.R
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.SwapIconDrawable

class FavoriteActionCell(
    context: Context,
    bottomItem: Boolean,
    middleItem: Boolean,
) : ActionCell(context, context.getString(R.string.favorites_add), bottomItem = bottomItem, middleItem = middleItem) {
    private val addLabel = context.getString(R.string.favorites_add)
    private val removeLabel = context.getString(R.string.favorites_remove)
    private val primary = context.getColor(R.color.windowTextPrimary)
    private val icon = SwapIconDrawable(context, context.getDrawable(R.drawable.ic_star)!!, context.getDrawable(R.drawable.ic_star_filled)!!)
    private var otherLayout: StaticLayout? = null
    private var otherLayoutWidth = 0
    private var otherLayoutTextSize = 0f

    var isFavorite = false
        private set

    init {
        icon.setColors(primary, primary)
        setIconDrawable(icon)
    }

    fun setGold(gold: Boolean) {
        icon.setColors(primary, if (gold) context.getColor(R.color.favoriteGold) else primary)
    }

    fun setFavorite(favorite: Boolean, animate: Boolean) {
        isFavorite = favorite
        text = if (favorite) removeLabel else addLabel
        val progress = if (favorite) 1f else 0f
        if (animate) icon.animateProgress(progress) else icon.snapProgress(progress)
    }

    fun pop() = icon.pop()

    fun shake() = icon.shake()

    fun announce(text: String) {
        @Suppress("DEPRECATION")
        announceForAccessibility(text)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val width = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        if (width <= 0) return
        val other = otherLayout(width)
        val height = maxOf(measuredHeight, other.height + compoundPaddingTop + compoundPaddingBottom)
        if (height != measuredHeight) setMeasuredDimension(measuredWidthAndState, resolveSizeAndState(height, heightMeasureSpec, 0))
    }

    private fun otherLayout(width: Int): StaticLayout {
        val otherText = if (isFavorite) addLabel else removeLabel
        otherLayout?.let { cached ->
            if (cached.text === otherText && otherLayoutWidth == width && otherLayoutTextSize == paint.textSize) return cached
        }
        val builder = StaticLayout.Builder.obtain(otherText, 0, otherText.length, paint, width)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(hyphenationFrequency)
            .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
            .setIncludePad(includeFontPadding)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) builder.setJustificationMode(justificationMode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing)
        otherLayoutWidth = width
        otherLayoutTextSize = paint.textSize
        return builder.build().also { otherLayout = it }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        icon.stop()
    }
}
