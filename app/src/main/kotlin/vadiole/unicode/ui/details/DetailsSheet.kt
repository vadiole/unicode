package vadiole.unicode.ui.details

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.core.view.ViewCompat
import androidx.core.view.updatePadding
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.favoriteRepository
import vadiole.unicode.UnicodeApp.Companion.unicodeStorage
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.config.FavoriteList
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.CharInfoView
import vadiole.unicode.ui.common.CharTextView
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SpacerDrawable
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.navigationBars
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.common.share
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.common.statusBars
import vadiole.unicode.ui.common.toClipboard
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.onLongClick
import vadiole.unicode.ui.settings.KeyboardStatus

class DetailsSheet(
    context: Context,
    private val delegate: Delegate,
) : Screen(context) {
    interface Delegate {
        fun findInTable(codePoint: CodePoint)
        fun addToDock(codePoint: CodePoint)
    }

    private val mergedActions = userConfig.mergedDetailsActions
    private var charObj: CharObj? = null
    private var boundCodePoint = -1
    private var toast: Toast? = null
    private val favoritesListener = FavoriteRepository.Listener { syncStar(animate = true) }
    private val screenPadding = 20.dp(context)
    private val verticalPadding = 10.dp(context)
    private val titleHeight = 21.dp(context)
    private val subtitleHeight = 18.dp(context)
    private val charViewHeight = 200.dp(context)
    private val actionGroupGap = 16.dp(context)
    private val bottomBuffer = 36.dp(context)
    private val starOverhang = 4.5f.dp(context).roundToInt()
    private val hairlinePx = hairline(context)
    private var sideInset = 0
    private var navigationInset = 0
    private var statusInset = 0
    private val isWide = resources.configuration.isLandscape
    private val maxWidth = if (isWide) WIDE_MAX_WIDTH.dp(context) else maxContentWidth(context)

    private val backgroundDrawable = SquircleDrawable(
        cornerRadius = 0,
        topLeftRadius = 20.dp(context),
        topRightRadius = 20.dp(context),
    )
    private val backgroundPaint = Paint()

    private val title = TextView(context).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_TITLE)
        minHeight = titleHeight
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        typeface = fontSemibold
        isSingleLine = true
        onLongClick = {
            charObj?.let { value ->
                val name = value.name
                context.toClipboard("Unicode", name)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, name), LENGTH_SHORT).show()
                }
            }
        }
    }

    private val subtitle = TextView(context).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY)
        minHeight = subtitleHeight
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_CENTER
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        typeface = fontRegular
        isSingleLine = true
    }

    private val star = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_star)!!,
        altIcon = context.getDrawable(R.drawable.ic_star_filled)!!,
        size = 48.dp(context),
        floating = false,
    ).apply {
        layoutParams = linearParams(
            wrapContent, wrapContent, gravity = Gravity.CENTER_VERTICAL, marginTop = -starOverhang, marginBottom = -starOverhang,
        )
        checkable = true
        contentDescription = context.getString(R.string.favorite)
        setOnClickListener { toggleFavorite() }
    }

    private val topBlock = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = linearParams(matchParent, wrapContent)
        setPadding(screenPadding, screenPadding, 8.dp(context), starOverhang)
        clipToPadding = false
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = linearParams(0, wrapContent, gravity = Gravity.CENTER_VERTICAL, weight = 1f)
            addView(title)
            addView(subtitle)
        })
        addView(star)
    }

    private val divider1 = View(context).apply {
        layoutParams = linearParams(matchParent, hairlinePx, marginTop = screenPadding - starOverhang)
        setBackgroundColor(context.getColor(R.color.windowDivider))
    }

    private val charView = CharTextView(context).apply {
        layoutParams = if (isWide) linearParams(matchParent, 0, weight = 1f) else linearParams(matchParent, charViewHeight)
        textSize = 100f.dp(context)
        onLongClick = {
            charObj?.let { value ->
                val char = value.char
                context.toClipboard("Unicode", char)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, char), LENGTH_SHORT).show()
                }
            }
        }
    }

    private val zoomMatrix = Matrix()
    private val tmpMatrixValues = FloatArray(9)
    private val identityValues = FloatArray(9).also { Matrix().getValues(it) }
    private val snapBackStartValues = FloatArray(9)
    private var pointerId0 = MotionEvent.INVALID_POINTER_ID
    private var pointerId1 = MotionEvent.INVALID_POINTER_ID
    private var prevSpan = 0f
    private var prevAngle = 0f
    private var prevFocusX = 0f
    private var prevFocusY = 0f
    private var isZooming = false
    private var snapBackAnim: ValueAnimator? = null
    private val minSpan = 10.dp(context).toFloat()

    private companion object {
        const val SEPARATOR = " · "
        const val WIDE_MAX_WIDTH = 840
        const val RAD_TO_DEG = (180.0 / Math.PI).toFloat()
        const val TWO_PI = (2.0 * Math.PI).toFloat()
        val PI_F = Math.PI.toFloat()
    }

    private val infoViews = List(4) {
        CharInfoView(context).apply {
            layoutParams = linearParams(matchParent, wrapContent, weight = 1f)
            onLongClick = {
                charObj?.let { value ->
                    val info = value.infoValues[it]
                    context.toClipboard("Unicode", info)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, info), LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private val infoViewsContainer = LinearLayout(context).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = SpacerDrawable(width = 8.dp(context))
        infoViews.forEach(::addView)
    }

    private val actionAdd = ActionCell(
        context, context.getString(R.string.details_add), topItem = !mergedActions, middleItem = mergedActions,
    ).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setIcon(R.drawable.ic_add)
        onClick = {
            charObj?.let { value ->
                delegate.addToDock(CodePoint(value.codePointRaw))
            }
        }
    }

    private val actionViewInTable = ActionCell(context, context.getString(R.string.details_find_in_table), bottomItem = true).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setIcon(R.drawable.ic_find_in_table)
        onClick = {
            charObj?.let { value ->
                delegate.findInTable(CodePoint(value.codePointRaw))
            }
        }
    }

    private val actionCopy = ActionCell(context, context.getString(R.string.details_copy_to_clipboard), topItem = true).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setIcon(R.drawable.ic_copy)
        onClick = {
            charObj?.let { value ->
                val char = value.char
                context.toClipboard("Unicode", char)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, char), LENGTH_SHORT).show()
                }
            }
        }
    }

    private val actionShare = ActionCell(
        context, context.getString(R.string.details_share_link), bottomItem = !mergedActions, middleItem = mergedActions,
    ).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setIcon(R.drawable.ic_link)
        var canClick = true
        onClick = {
            if (canClick) {
                launch {
                    canClick = false
                    charObj?.let { value ->
                        context.share(value.getLink())
                    }
                    delay(500)
                    canClick = true
                }
            }
        }
        onLongClick = {
            charObj?.let { value ->
                context.toClipboard("Unicode", value.getLink())
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, context.getString(R.string.toast_link_copied_to_clipboard), LENGTH_SHORT).show()
                }
            }
        }
    }

    private val actionFindInTable = ActionCell(context, context.getString(R.string.details_find_in_table)).apply {
        layoutParams = linearParams(matchParent, wrapContent)
        setIcon(R.drawable.ic_find_in_table)
        visibility = GONE
        onClick = {
            charObj?.let { value ->
                delegate.findInTable(CodePoint(value.codePointRaw))
            }
        }
    }

    private val divider2 = View(context).apply {
        layoutParams = linearParams(matchParent, hairlinePx)
        setBackgroundColor(context.getColor(R.color.layer0))
    }

    private val divider3 = View(context).apply {
        layoutParams = linearParams(matchParent, hairlinePx)
        setBackgroundColor(context.getColor(R.color.layer0))
    }

    private val tableActionGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = linearParams(matchParent, wrapContent, marginTop = verticalPadding * 3)
        if (!mergedActions) {
            addView(actionAdd)
            addView(divider3)
            addView(actionViewInTable)
            addView(actionFindInTable)
        }
    }

    fun setDockEnabled(enabled: Boolean) {
        val dockVisibility = if (enabled) VISIBLE else GONE
        actionAdd.visibility = dockVisibility
        actionViewInTable.visibility = if (mergedActions) VISIBLE else dockVisibility
        divider3.visibility = dockVisibility
        actionFindInTable.visibility = if (mergedActions || enabled) GONE else VISIBLE
    }

    private val actionGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = linearParams(matchParent, wrapContent, marginTop = if (mergedActions) verticalPadding * 3 else actionGroupGap)
        addView(actionCopy)
        addView(divider2)
        if (mergedActions) {
            addView(actionAdd)
            addView(divider3)
        }
        addView(actionShare)
        if (mergedActions) {
            addView(View(context).apply {
                setBackgroundColor(context.getColor(R.color.layer0))
            }, linearParams(matchParent, hairlinePx))
            addView(actionViewInTable)
        }
    }

    private val bottomBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = if (isWide) linearParams(0, wrapContent, weight = 1f) else linearParams(matchParent, wrapContent)
        setPadding(if (isWide) 0 else screenPadding, if (isWide) screenPadding else 0, screenPadding, screenPadding + bottomBuffer)
        addView(infoViewsContainer)
        if (!mergedActions) addView(tableActionGroup)
        addView(actionGroup)
    }

    private val charColumn = object : LinearLayout(context) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            if (child === charView && !zoomMatrix.isIdentity) {
                val count = canvas.save()
                canvas.concat(zoomMatrix)
                val result = super.drawChild(canvas, child, drawingTime)
                canvas.restoreToCount(count)
                return result
            }
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        layoutParams = if (isWide) linearParams(0, matchParent, weight = 1f) else linearParams(matchParent, wrapContent)
        addView(topBlock)
        addView(divider1)
        addView(charView)
    }

    private val content = LinearLayout(context).apply {
        orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        clipChildren = false
        layoutParams = frameParams(matchParent, wrapContent)
        addView(charColumn)
        addView(bottomBlock)
    }

    init {
        backgroundDrawable.colors = this.context.getColorStateList(R.color.layer0)
        backgroundPaint.color = this.context.getColor(R.color.layer0)
        charView.textColor = this.context.getColor(R.color.windowTextPrimary)
        title.setTextColor(this.context.getColor(R.color.windowTextPrimary))
        subtitle.setTextColor(this.context.getColor(R.color.windowTextSecondary))
        background = backgroundDrawable
        layoutParams = frameParams(matchParent, wrapContent, gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        clipChildren = false
        setWillNotDraw(false)
        addView(content)
        charView.setOnTouchListener(::handleZoomTouch)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            navigationInset = insets.navigationBars.bottom
            statusInset = insets.statusBars.top
            sideInset = maxOf(insets.systemBarsAndCutout.left, insets.systemBarsAndCutout.right)
            requestLayout()
            insets
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = minOf(MeasureSpec.getSize(widthMeasureSpec) - sideInset * 2, maxWidth)
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        bottomBlock.updatePadding(bottom = screenPadding + bottomBuffer + navigationInset)
        super.onMeasure(widthSpec, heightMeasureSpec)
        val overflow = measuredHeight - (MeasureSpec.getSize(heightMeasureSpec) - statusInset)
        if (overflow > 0) {
            bottomBlock.updatePadding(bottom = screenPadding + navigationInset + maxOf(0, bottomBuffer - overflow))
            super.onMeasure(widthSpec, heightMeasureSpec)
        }
    }

    private fun handleZoomTouch(v: View, event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            pointerId0 = event.getPointerId(0)
            false
        }
        MotionEvent.ACTION_POINTER_DOWN -> {
            v.cancelLongPress()
            parent?.requestDisallowInterceptTouchEvent(true)
            snapBackAnim?.cancel()
            pointerId0 = event.getPointerId(0)
            pointerId1 = event.getPointerId(1)
            val x0 = event.getX(0)
            val y0 = event.getY(0)
            val x1 = event.getX(1)
            val y1 = event.getY(1)
            val dx = x1 - x0
            val dy = y1 - y0
            prevSpan = sqrt(dx * dx + dy * dy).coerceAtLeast(minSpan)
            prevAngle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
            prevFocusX = (x0 + x1) / 2f
            prevFocusY = (y0 + y1) / 2f
            isZooming = true
            charView.translationZ = 1f
            if (!userConfig.usedPinchToZoom) {
                userConfig.usedPinchToZoom = true
            }
            true
        }
        MotionEvent.ACTION_MOVE -> {
            if (!isZooming) {
                false
            } else {
                val idx0 = event.findPointerIndex(pointerId0)
                val idx1 = event.findPointerIndex(pointerId1)
                if (idx0 < 0 || idx1 < 0) {
                    endZoomGesture()
                } else {
                    val x0 = event.getX(idx0)
                    val y0 = event.getY(idx0)
                    val x1 = event.getX(idx1)
                    val y1 = event.getY(idx1)
                    val dx = x1 - x0
                    val dy = y1 - y0
                    val currSpan = sqrt(dx * dx + dy * dy).coerceAtLeast(minSpan)
                    val currAngle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
                    val currFocusX = (x0 + x1) / 2f
                    val currFocusY = (y0 + y1) / 2f
                    val dScale = currSpan / prevSpan
                    var dAngle = currAngle - prevAngle
                    if (dAngle > PI_F) dAngle -= TWO_PI
                    if (dAngle < -PI_F) dAngle += TWO_PI
                    val parentFocusX = charView.left + currFocusX
                    val parentFocusY = charView.top + currFocusY
                    zoomMatrix.postScale(dScale, dScale, parentFocusX, parentFocusY)
                    zoomMatrix.postRotate(dAngle * RAD_TO_DEG, parentFocusX, parentFocusY)
                    zoomMatrix.postTranslate(currFocusX - prevFocusX, currFocusY - prevFocusY)
                    prevSpan = currSpan
                    prevAngle = currAngle
                    prevFocusX = currFocusX
                    prevFocusY = currFocusY
                    charColumn.invalidate()
                }
                true
            }
        }
        MotionEvent.ACTION_POINTER_UP -> {
            val liftedId = event.getPointerId(event.actionIndex)
            if (liftedId == pointerId0 || liftedId == pointerId1) {
                endZoomGesture()
            }
            true
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            if (isZooming) {
                endZoomGesture()
                true
            } else {
                false
            }
        }
        else -> false
    }

    private fun endZoomGesture() {
        isZooming = false
        pointerId0 = MotionEvent.INVALID_POINTER_ID
        pointerId1 = MotionEvent.INVALID_POINTER_ID
        animateSnapBack()
    }

    private fun animateSnapBack() {
        snapBackAnim?.cancel()
        zoomMatrix.getValues(snapBackStartValues)
        snapBackAnim = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 250
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                for (i in 0 until 9) {
                    tmpMatrixValues[i] = identityValues[i] + (snapBackStartValues[i] - identityValues[i]) * t
                }
                zoomMatrix.setValues(tmpMatrixValues)
                charColumn.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    zoomMatrix.reset()
                    charView.translationZ = 0f
                    charColumn.invalidate()
                }
            })
            start()
        }
    }

    private val infoNames: Array<String> = arrayOf(
        context.getString(R.string.details_info_code),
        context.getString(R.string.details_info_html),
        context.getString(R.string.details_info_css),
        context.getString(R.string.details_info_version),
    )
    private fun syncStar(animate: Boolean) {
        val checked = boundCodePoint >= 0 && favoriteRepository.contains(boundCodePoint)
        if (star.isChecked == checked && animate) return
        star.isChecked = checked
        val progress = if (checked) 1f else 0f
        if (animate) star.animateIconProgress(progress) else star.snapIconProgress(progress)
    }

    private fun toggleFavorite() {
        val codePoint = boundCodePoint
        if (codePoint < 0) return
        if (favoriteRepository.contains(codePoint)) {
            favoriteRepository.remove(CodePoint(codePoint))
            syncStar(animate = true)
            return
        }
        if (favoriteRepository.add(CodePoint(codePoint)) == FavoriteList.FULL) {
            star.shake()
            showToast(context.getString(R.string.favorites_full_hint))
            return
        }
        syncStar(animate = true)
        star.pop()
        if (!favoriteRepository.taught) {
            val hint = if (KeyboardStatus.isEnabled(context)) R.string.favorites_first_added else R.string.favorites_first_added_search
            showToast(context.getString(hint))
            favoriteRepository.taught = true
        }
    }

    private fun showToast(text: String) {
        toast?.cancel()
        toast = Toast.makeText(context, text, Toast.LENGTH_LONG).also { it.show() }
    }

    fun bind(codePoint: CodePoint, abbreviations: Map<CodePoint, String>) {
        boundCodePoint = codePoint.value
        star.setAltIconColor(context.getColor(if (userConfig.favoritesGold) R.color.favoriteGold else R.color.windowTextPrimary))
        syncStar(animate = false)
        launch { bindInfo(codePoint, abbreviations) }
    }

    private suspend fun bindInfo(codePoint: CodePoint, abbreviations: Map<CodePoint, String>) {
        val obj: CharObj = unicodeStorage.getCharObj(codePoint) ?: return
        title.text = obj.name
        subtitle.text = if (obj.subhead == null) obj.blockName else obj.blockName + SEPARATOR + obj.subhead
        charView.text = obj.char
        charView.abbreviation = abbreviations[codePoint]
        infoViews.forEachIndexed { index, infoView ->
            infoView.name = infoNames[index]
            infoView.value = obj.infoValues[index]
        }
        charObj = obj
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
        syncStar(animate = false)
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        super.onDetachedFromWindow()
        snapBackAnim?.cancel()
        zoomMatrix.reset()
        charView.translationZ = 0f
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(
            0f, measuredHeight - 20f.dp(context), measuredWidth.toFloat(), measuredHeight * 200f,
            backgroundPaint
        )
        super.draw(canvas)
    }
}
