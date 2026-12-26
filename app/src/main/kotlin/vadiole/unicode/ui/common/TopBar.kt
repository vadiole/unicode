package vadiole.unicode.ui.common

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.updateLayoutParams
import vadiole.unicode.R

class TopBar(
    context: Context,
    title: String,
    val centerTitle: Boolean,
    onTitleClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onFavoritesClick: () -> Unit,
) : FrameLayout(context) {
    private val settingsMargin = 4.dp(context)
    private val settingsSize = 48.dp(context)
    private val slotWidth = settingsSize + settingsMargin
    private val favoritesIconHalf = 12.dp(context)
    private val sidePadding = if (centerTitle) 0 else 16.dp(context)
    private val titleEndPadding = if (centerTitle) 0 else 8.dp(context)
    private val chevron = context.getDrawable(R.drawable.ic_chevron_down)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
        setBounds(0, 0, intrinsicWidth, intrinsicHeight)
    }
    private val titleView = createTitle().apply {
        compoundDrawablePadding = 4.dp(context)
        ellipsize = TextUtils.TruncateAt.END
        text = title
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
        setPaddingRelative(0, 0, settingsMargin, 0)
        contentDescription = context.getString(R.string.settings_title)
        onClick = { onSettingsClick() }
    }
    private val favoritesButton = IconButton(
        context = context,
        icon = favoritesIcon(),
        size = settingsSize,
        floating = false,
    ).apply {
        contentDescription = context.getString(R.string.favorites_title)
        onClick = { onFavoritesClick() }
    }
    private val reservedWidth: Int
        get() = when {
            centerTitle -> slotWidth * 2
            areFavoritesShown -> slotWidth + settingsSize
            else -> slotWidth
        }
    private var areFavoritesShown = true

    private val titlePaint = Paint(titleView.paint)
    private val borderHeight = borderWidth(context).toInt().toFloat()
    private val borderPaint = Paint().apply { color = context.getColor(R.color.floatingBorder) }
    private var isSearchShown = false
    private var isBlockPickerEnabled = false
    private var titleInsets = 0
    private var leftInset = 0
    private var rightInset = 0
    private val location = IntArray(2)
    var rollDelegate: TitleRoll.Delegate? = null
    private val titleColor = context.getColor(R.color.windowTextPrimary)
    private val drumPaint = TextPaint(titleView.paint)
    private val drumText = arrayOfNulls<CharSequence>(DRUM_SLOTS)
    private val drumSize = FloatArray(DRUM_SLOTS)
    private val rollTick = TickHaptic(this, ROLL_TICK)
    private val chevronSpring = SpringAnimator(
        CHEVRON_STIFFNESS,
        minVisibleChange = 0.002f,
        value = 1f,
        onUpdate = {
            chevron.alpha = (it * 255).toInt()
            titleView.invalidate()
        },
    )
    private val titleRoll = TitleRoll(this, object : TitleRoll.Host {
        override val rollDelegate: TitleRoll.Delegate?
            get() = this@TopBar.rollDelegate
        override val rollTitle: String
            get() = titleView.text.toString()

        override fun canRollFrom(x: Float): Boolean = isBlockPickerEnabled && !isSearchShown && titleView.alpha >= 1f

        override fun pressTouch(event: MotionEvent): Boolean = super@TopBar.onTouchEvent(event)

        override fun onRollClaimed() {
            chevronSpring.snapTo(0f)
            titleView.setTextColor(Color.TRANSPARENT)
        }

        override fun onRollRest() {
            titleView.setTextColor(titleColor)
            chevronSpring.animateTo(1f)
        }

        override fun onRollTick() = rollTick.perform()

        override fun fitUnit(slot: Int, name: String) {
            val available = titleRoom()
            drumSize[slot] = fittedSize(name, available)
            drumPaint.textSize = drumSize[slot]
            drumText[slot] = TextUtils.ellipsize(name, drumPaint, available.coerceAtLeast(0).toFloat(), TextUtils.TruncateAt.END)
        }

        override fun clipDrum(canvas: Canvas) {
            val startButtons = if (centerTitle) slotWidth else 0
            val endButtons = if (centerTitle) slotWidth else reservedWidth
            val left = leftInset + if (isRtl) endButtons else startButtons
            val right = width - rightInset - if (isRtl) startButtons else endButtons
            canvas.clipRect(left, 0, right, height)
        }

        override fun drawUnit(canvas: Canvas, slot: Int, alpha: Int) {
            val text = drumText[slot] ?: return
            val shown = titleView.paint
            drumPaint.textSize = drumSize[slot]
            drumPaint.color = titleColor
            drumPaint.alpha = (alpha * titleView.alpha).toInt()
            val baseline = titleView.top + titleView.baseline + (shown.descent() + shown.ascent() - drumPaint.descent() - drumPaint.ascent()) / 2f
            val x = when {
                centerTitle -> {
                    drumPaint.textAlign = Paint.Align.CENTER
                    titleView.left + (titleView.width - chevronReserve()) / 2f + if (isRtl) chevronReserve() else 0
                }

                isRtl -> {
                    drumPaint.textAlign = Paint.Align.RIGHT
                    (titleView.right - titleView.paddingRight).toFloat()
                }

                else -> {
                    drumPaint.textAlign = Paint.Align.LEFT
                    (titleView.left + titleView.paddingLeft).toFloat()
                }
            }
            canvas.drawText(text, 0, text.length, x, baseline, drumPaint)
        }
    })

    init {
        setBackgroundColor(this.context.getColor(R.color.layer1))
        onClick = { if (!isSearchShown) onTitleClick() }
        setBlockPickerEnabled(true)
        val titleGravity = (if (centerTitle) Gravity.CENTER_HORIZONTAL else Gravity.START) or Gravity.CENTER_VERTICAL
        addView(titleView, frameParams(wrapContent, matchParent, gravity = titleGravity))
        addView(searchTitle, frameParams(wrapContent, matchParent, gravity = titleGravity))
        addView(settingsButton, frameParams(slotWidth, matchParent, Gravity.END))
        placeFavorites()
        setWillNotDraw(false)
    }

    val titleStart: Int
        get() = (titleView.layoutParams as LayoutParams).let { if (isRtl) it.rightMargin else it.leftMargin } + titleView.paddingStart

    private fun placeFavorites() {
        if (centerTitle) {
            favoritesButton.setPaddingRelative(settingsMargin, 0, 0, 0)
            addView(favoritesButton, 0, frameParams(slotWidth, matchParent, Gravity.START))
        } else {
            favoritesButton.setPadding(0, 0, 0, 0)
            addView(favoritesButton, indexOfChild(settingsButton), frameParams(settingsSize, matchParent, Gravity.END))
        }
        updateFavoritesMargins()
    }

    private fun updateFavoritesMargins() {
        val reserved = if (centerTitle) 0 else slotWidth
        favoritesButton.updateLayoutParams<LayoutParams> {
            leftMargin = leftInset + reserved
            rightMargin = rightInset + reserved
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = titleRoll.onTouchEvent(event)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (titleRoll.showsDrum) titleRoll.draw(canvas)
    }

    fun endRoll() = titleRoll.end()

    fun slideTitle(to: String, direction: Int) {
        val from = titleView.text.toString()
        setTitle(to)
        if (width > 0 && isBlockPickerEnabled && !isSearchShown) titleRoll.startSlide(from, to, direction)
    }

    fun setTitleSlide(progress: Float) = titleRoll.slideTo(progress)

    fun endTitleSlide() = titleRoll.endSlide()

    override fun onDetachedFromWindow() {
        titleRoll.detach()
        chevronSpring.snapTo(1f)
        super.onDetachedFromWindow()
    }

    private fun chevronReserve(): Int = if (isBlockPickerEnabled) chevron.intrinsicWidth + titleView.compoundDrawablePadding else 0

    private fun titleRoom(): Int = width - titleInsets - reservedWidth - sidePadding - titleEndPadding - chevronReserve()

    private fun fittedSize(text: String, available: Int): Float {
        val metrics = resources.displayMetrics
        for (sizeSp in MAX_TITLE_SP downTo MIN_TITLE_SP + 1) {
            titlePaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat(), metrics)
            if (titlePaint.measureText(text) <= available) return titlePaint.textSize
        }
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, MIN_TITLE_SP.toFloat(), metrics)
    }

    override fun performLongClick(): Boolean {
        gateSystemHaptics()
        return super.performLongClick()
    }

    fun setBlockPickerEnabled(enabled: Boolean) {
        if (isBlockPickerEnabled == enabled) return
        isBlockPickerEnabled = enabled
        if (!enabled) titleRoll.end()
        isClickable = enabled
        titleView.setCompoundDrawablesRelative(null, null, if (enabled) chevron else null, null)
        ViewCompat.setAccessibilityHeading(titleView, !enabled)
        updateTooltip()
        fitTitle()
    }

    private fun updateTooltip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        tooltipText = if (isBlockPickerEnabled && !isSearchShown) context.getString(R.string.table_choose_block) else null
    }

    fun setFavoritesShown(shown: Boolean) {
        if (areFavoritesShown == shown) return
        areFavoritesShown = shown
        favoritesButton.visibility = if (shown) VISIBLE else GONE
        updateTitleWidth()
    }

    fun popFavorites() {
        favoritesButton.pop()
    }

    fun favoritesCenterInWindow(out: IntArray): Boolean {
        if (!isFavoritesVisible()) return false
        favoritesButton.getLocationInWindow(out)
        out[0] += favoritesButton.pivotX.toInt()
        out[1] += favoritesButton.pivotY.toInt()
        return true
    }

    fun favoritesRectInWindow(out: Rect): Boolean {
        if (!favoritesCenterInWindow(location)) return false
        out.set(location[0], location[1], location[0], location[1])
        out.inset(-favoritesIconHalf, -favoritesIconHalf)
        return true
    }

    fun favoritesIcon(): Drawable = context.getDrawable(R.drawable.ic_star)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextPrimary))
    }

    private fun isFavoritesVisible(): Boolean =
        favoritesButton.isEnabled && favoritesButton.alpha >= 1f && translationY == 0f && alpha >= 1f && favoritesButton.isShown

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, height - borderHeight, width.toFloat(), height.toFloat(), borderPaint)
    }

    private fun createTitle() = TextView(context).apply {
        setLineHeightCompat(22.dp(context))
        typeface = fontSemibold
        includeFontPadding = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        setPaddingRelative(sidePadding, 0, titleEndPadding, 0)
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
        if (shown) titleRoll.end()
        updateTooltip()
        val accessibility = if (shown) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        for (button in arrayOf(settingsButton, favoritesButton)) {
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
        favoritesButton.alpha = titleAlpha
        searchTitle.alpha = if (isSearchShown) alpha else 0f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateTitleWidth()
        titleRoll.onSizeChanged()
    }

    fun setInsets(left: Int, right: Int) {
        leftInset = left
        rightInset = right
        val titleLeft = if (centerTitle) maxOf(left, right) else left
        val titleRight = if (centerTitle) titleLeft else right
        for (title in arrayOf(titleView, searchTitle)) {
            title.updateLayoutParams<LayoutParams> {
                leftMargin = titleLeft
                rightMargin = titleRight
            }
        }
        settingsButton.updateLayoutParams<LayoutParams> {
            leftMargin = left
            rightMargin = right
        }
        updateFavoritesMargins()
        titleInsets = titleLeft + titleRight
        updateTitleWidth()
    }

    private fun updateTitleWidth() {
        titleView.maxWidth = width - titleInsets - reservedWidth
        fitTitle()
    }

    private fun fitTitle() {
        val available = titleRoom()
        if (available <= 0) return
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fittedSize(titleView.text.toString(), available))
    }

    companion object {
        private const val MIN_TITLE_SP = 9
        private const val MAX_TITLE_SP = 17
        private const val DRUM_SLOTS = 2
        private const val ROLL_TICK = 0.5f
        private const val CHEVRON_STIFFNESS = 900f
    }
}
