package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import vadiole.unicode.R

class TopBar(
    context: Context,
    title: String,
    val centerTitle: Boolean = false,
    onTitleClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onFavoritesClick: (() -> Unit)? = null,
) : FrameLayout(context) {
    private val settingsMargin = 4.dp(context)
    private val settingsSize = 48.dp(context)
    private val slotWidth = settingsSize + settingsMargin
    private val favoritesIconHalf = 12.dp(context)
    private val sidePadding = if (centerTitle) 0 else 16.dp(context)
    private val titleEndPadding = if (centerTitle) 0 else 8.dp(context)
    private var titleLeadPadding = sidePadding
    private var titleLeadMargin = 0
    private val chevron = context.getDrawable(R.drawable.ic_chevron_down)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
        setBounds(0, 0, intrinsicWidth, intrinsicHeight)
    }
    private val titleView = createTitle().apply {
        compoundDrawablePadding = 4.dp(context)
        ellipsize = TextUtils.TruncateAt.END
        text = title
        setCompoundDrawablesRelative(null, null, chevron, null)
    }
    private val searchTitle = createTitle().apply {
        text = context.getString(R.string.search_title)
        alpha = 0f
    }
    private val settingsButton = IconButton(
        context = context,
        icon = context.getDrawable(R.drawable.ic_settings)!!,
        size = settingsSize,
        floating = false,
    ).apply {
        setPadding(0, 0, settingsMargin, 0)
        contentDescription = context.getString(R.string.settings_title)
        onClick = { onSettingsClick() }
    }
    private val favoritesButton = onFavoritesClick?.let { onFavorites ->
        IconButton(
            context = context,
            icon = starIcon(),
            size = settingsSize,
            floating = false,
        ).apply {
            contentDescription = context.getString(R.string.favorites_title)
            onClick = { onFavorites() }
        }
    }
    private var isFavoritesBeforeTitle = false
    private val isFavoritesLeading: Boolean
        get() = centerTitle || isFavoritesBeforeTitle
    private val reservedWidth: Int
        get() = when {
            isFavoritesLeading -> slotWidth * 2
            favoritesButton != null -> slotWidth + settingsSize
            else -> slotWidth
        }

    private val titlePaint = Paint(titleView.paint)
    private val borderHeight = borderWidth(context).toInt().toFloat()
    private val borderPaint = Paint().apply { color = context.getColor(R.color.floatingBorder) }
    private var isSearchShown = false
    private var titleInsets = 0
    private var leftInset = 0
    private var rightInset = 0
    private val location = IntArray(2)

    init {
        setBackgroundColor(this.context.getColor(R.color.layer1))
        onClick = { if (!isSearchShown) onTitleClick() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) tooltipText = context.getString(R.string.table_choose_block)
        val titleGravity = (if (centerTitle) Gravity.CENTER_HORIZONTAL else Gravity.LEFT) or Gravity.CENTER_VERTICAL
        addView(titleView, frameParams(wrapContent, matchParent, gravity = titleGravity))
        addView(searchTitle, frameParams(wrapContent, matchParent, gravity = titleGravity))
        addView(settingsButton, frameParams(slotWidth, matchParent, Gravity.RIGHT))
        placeFavorites()
        setWillNotDraw(false)
    }

    val titleStart: Int
        get() = (titleView.layoutParams as LayoutParams).leftMargin + titleView.paddingLeft

    fun setFavoritesStyle(beforeTitle: Boolean) {
        if (centerTitle || favoritesButton == null || isFavoritesBeforeTitle == beforeTitle) return
        isFavoritesBeforeTitle = beforeTitle
        titleLeadPadding = if (beforeTitle) settingsMargin else sidePadding
        titleLeadMargin = if (beforeTitle) slotWidth else 0
        titleView.setPadding(titleLeadPadding, 0, titleEndPadding, 0)
        placeFavorites()
        setInsets(leftInset, rightInset)
    }

    private fun placeFavorites() {
        val button = favoritesButton ?: return
        if (button.parent != null) removeView(button)
        if (isFavoritesLeading) {
            button.setPadding(settingsMargin, 0, 0, 0)
            addView(button, 0, frameParams(slotWidth, matchParent, Gravity.LEFT))
        } else {
            button.setPadding(0, 0, 0, 0)
            addView(button, indexOfChild(settingsButton), frameParams(settingsSize, matchParent, Gravity.RIGHT))
        }
        updateFavoritesMargins()
    }

    private fun updateFavoritesMargins() {
        val button = favoritesButton ?: return
        button.updateLayoutParams<LayoutParams> {
            if (isFavoritesLeading) {
                leftMargin = leftInset
                rightMargin = 0
            } else {
                leftMargin = 0
                rightMargin = rightInset + slotWidth
            }
        }
    }

    fun popFavorites() {
        favoritesButton?.pop()
    }

    fun favoritesCenterInWindow(out: IntArray): Boolean {
        val button = favoritesButton ?: return false
        if (!isFavoritesVisible(button)) return false
        button.getLocationInWindow(out)
        out[0] += button.pivotX.toInt()
        out[1] += button.pivotY.toInt()
        return true
    }

    fun favoritesRectInWindow(out: Rect): Boolean {
        if (!favoritesCenterInWindow(location)) return false
        out.set(location[0], location[1], location[0], location[1])
        out.inset(-favoritesIconHalf, -favoritesIconHalf)
        return true
    }

    fun favoritesIcon(): Drawable? = favoritesButton?.let { starIcon() }

    private fun starIcon(): Drawable = context.getDrawable(R.drawable.ic_star)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextPrimary))
    }

    private fun isFavoritesVisible(button: IconButton): Boolean =
        button.isEnabled && button.alpha >= 1f && translationY == 0f && alpha >= 1f && button.isShown

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, height - borderHeight, width.toFloat(), height.toFloat(), borderPaint)
    }

    private fun createTitle() = TextView(context).apply {
        setLineHeightCompat(22.dp(context))
        typeface = fontSemibold
        includeFontPadding = false
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        setPadding(sidePadding, 0, titleEndPadding, 0)
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, MAX_TITLE_SP.toFloat())
        setTextColor(context.getColor(R.color.windowTextPrimary))
    }

    fun setTitle(text: String) {
        if (titleView.text.toString() == text) return
        titleView.text = text
        fitTitle()
    }

    fun setSearchShown(shown: Boolean) {
        if (isSearchShown == shown) return
        isSearchShown = shown
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            tooltipText = if (shown) null else context.getString(R.string.table_choose_block)
        }
        val accessibility = if (shown) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        for (button in arrayOf(settingsButton, favoritesButton)) {
            if (button == null) continue
            button.isEnabled = !shown
            button.importantForAccessibility = accessibility
        }
        setContentAlpha(1f)
    }

    fun setSearchRecents(shown: Boolean) {
        searchTitle.setText(if (shown) R.string.search_recents else R.string.search_title)
    }

    fun setContentAlpha(alpha: Float) {
        val titleAlpha = if (isSearchShown) 0f else alpha
        titleView.alpha = titleAlpha
        settingsButton.alpha = titleAlpha
        favoritesButton?.alpha = titleAlpha
        searchTitle.alpha = if (isSearchShown) alpha else 0f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateTitleWidth()
    }

    fun setInsets(left: Int, right: Int) {
        leftInset = left
        rightInset = right
        val titleLeft = if (centerTitle) maxOf(left, right) else left
        val titleRight = if (centerTitle) titleLeft else right
        for (title in arrayOf(titleView, searchTitle)) {
            title.updateLayoutParams<LayoutParams> {
                leftMargin = titleLeft + if (title === titleView) titleLeadMargin else 0
                rightMargin = titleRight
            }
        }
        settingsButton.updateLayoutParams<LayoutParams> { rightMargin = right }
        updateFavoritesMargins()
        titleInsets = titleLeft + titleRight
        updateTitleWidth()
    }

    private fun updateTitleWidth() {
        titleView.maxWidth = width - titleInsets - reservedWidth
        fitTitle()
    }

    private fun fitTitle() {
        val available = width - titleInsets - reservedWidth - titleLeadPadding - titleEndPadding -
            chevron.intrinsicWidth - titleView.compoundDrawablePadding
        if (available <= 0) return
        val text = titleView.text.toString()
        val metrics = resources.displayMetrics
        var fittingSp = MIN_TITLE_SP
        for (sizeSp in MAX_TITLE_SP downTo MIN_TITLE_SP) {
            titlePaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat(), metrics)
            if (titlePaint.measureText(text) <= available) {
                fittingSp = sizeSp
                break
            }
        }
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fittingSp.toFloat())
    }

    companion object {
        private const val MIN_TITLE_SP = 9
        private const val MAX_TITLE_SP = 17
    }
}
