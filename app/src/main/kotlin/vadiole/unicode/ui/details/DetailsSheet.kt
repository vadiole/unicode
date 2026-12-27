package vadiole.unicode.ui.details

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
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
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import kotlin.math.atan2
import kotlin.math.sqrt
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.favoriteRepository
import vadiole.unicode.UnicodeApp.Companion.unicodeStorage
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.Threads
import vadiole.unicode.data.config.FavoriteList
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.CharInfoView
import vadiole.unicode.ui.common.CharTextView
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.navigationBars
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.common.statusBars
import vadiole.unicode.ui.common.toClipboard
import vadiole.unicode.ui.common.wrapBidi
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.playHaptic
import vadiole.unicode.ui.common.onLongClick
import vadiole.unicode.ui.settings.KeyboardStatus

class DetailsSheet(
    context: Context,
    private val delegate: Delegate,
) : Screen(context) {
    interface Delegate {
        fun findInTable(codePoint: CodePoint)
        fun isInTable(codePoint: CodePoint): Boolean
        fun addToDock(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float): Boolean
        fun onFavoriteAdded(
            source: View,
            centerX: Float,
            centerY: Float,
            glyphSize: Float,
            label: String,
            isAbbreviation: Boolean,
            key: String,
        ): Boolean

        fun faceFor(text: String): CharFace
    }

    private val mergedActions = userConfig.mergedDetailsActions
    private var charObj: CharObj? = null
    private var boundCodePoint = -1
    private var boundAbbreviation: String? = null
    private var toast: Toast? = null
    private val favoritesListener = FavoriteRepository.Listener { syncFavorite(animate = true) }
    private val screenPadding = 20.dp(context)
    private val verticalPadding = 10.dp(context)
    private val titleHeight = 21.dp(context)
    private val subtitleHeight = 18.dp(context)
    private val charViewHeight = 200.dp(context)
    private val actionGroupGap = 16.dp(context)
    private val infoGap = 8.dp(context)
    private val bottomBuffer = 36.dp(context)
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
        color = context.getColor(R.color.layer0),
    )
    private val backgroundPaint = Paint()

    private val title = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_TITLE)
        minHeight = titleHeight
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        typeface = fontSemibold
        isSingleLine = true
        onLongClick = { charObj?.let { copy(it.name) } }
    }

    private val subtitle = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY)
        minHeight = subtitleHeight
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        typeface = fontRegular
        isSingleLine = true
    }

    private val topBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(screenPadding, screenPadding, screenPadding, 0)
        addView(title)
        addView(subtitle)
    }

    private val divider1 = View(context).apply {
        layoutParams = linearParams(matchParent, hairlinePx, marginTop = screenPadding)
        setBackgroundColor(context.getColor(R.color.windowDivider))
    }

    private val charView = CharTextView(context).apply {
        layoutParams = if (isWide) linearParams(matchParent, 0, weight = 1f) else linearParams(matchParent, charViewHeight)
        textSize = 100f.dp(context)
        onLongClick = { charObj?.let { copy(it.char) } }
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

    private val infoViews = List(4) { index ->
        CharInfoView(context).apply {
            layoutParams = linearParams(matchParent, wrapContent, weight = 1f)
            onLongClick = { charObj?.let { copy(it.infoValues[index]) } }
        }
    }

    private val infoViewsContainer = object : LinearLayout(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && isRtl) placeFromRight()
        }

        private fun placeFromRight() {
            var edge = width
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                child.offsetLeftAndRight(edge - child.right)
                edge = child.left - infoGap
            }
        }
    }.apply {
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setSize(infoGap, 0) }
        infoViews.forEach(::addView)
    }

    private val actionAdd = ActionCell(context, context.getString(R.string.details_add)).apply {
        setIcon(R.drawable.ic_add)
        onClick = {
            charObj?.let { value ->
                val flew = delegate.addToDock(
                    codePoint = CodePoint(value.codePointRaw),
                    source = charView,
                    centerX = charView.width / 2f,
                    centerY = charView.height / 2f,
                    glyphSize = charView.textSize,
                )
                if (flew) charView.alpha = 0f
            }
        }
    }

    private val actionViewInTable = ActionCell(context, context.getString(R.string.details_find_in_table)).apply {
        setIcon(R.drawable.ic_find_in_table)
        onClick = {
            charObj?.let { value ->
                delegate.findInTable(CodePoint(value.codePointRaw))
            }
        }
    }

    private val actionCopy = ActionCell(context, context.getString(R.string.details_copy_to_clipboard)).apply {
        setIcon(R.drawable.ic_copy)
        onClick = { charObj?.let { copy(it.char) } }
    }

    private val actionFavorite = FavoriteActionCell(context).apply {
        onClick = { toggleFavorite() }
    }

    private val tableActionGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = linearParams(matchParent, wrapContent, marginTop = verticalPadding * 3)
        if (!mergedActions) {
            addActions(actionAdd, actionViewInTable)
        }
    }

    private var zoomsGlyph = false
    private val pickLocation = IntArray(2)
    private var picked: ActionCell? = null

    fun pick(rawX: Float, rawY: Float) {
        var target: ActionCell? = null
        for (action in arrayOf(actionCopy, actionAdd, actionFavorite, actionViewInTable)) {
            if (!action.isShown || !action.isEnabled) continue
            action.getLocationOnScreen(pickLocation)
            val x = rawX - pickLocation[0]
            val y = rawY - pickLocation[1]
            if (x < 0f || y < 0f || x >= action.width || y >= action.height) continue
            action.drawableHotspotChanged(x, y)
            target = action
            break
        }
        if (target === picked) return
        picked?.let {
            it.isPressed = false
            it.jumpDrawablesToCurrentState()
        }
        picked = target
        if (target == null) return
        target.isPressed = true
        target.jumpDrawablesToCurrentState()
        playHaptic(HapticFeedbackConstantsCompat.SEGMENT_TICK)
    }

    fun endPick(commit: Boolean) {
        val target = picked ?: return
        picked = null
        target.isPressed = false
        if (commit) target.performClick()
    }

    fun setDockEnabled(enabled: Boolean) = setActionShown(actionAdd, enabled)

    fun setFavoritesEnabled(enabled: Boolean) = setActionShown(actionFavorite, enabled)

    private fun setActionShown(action: ActionCell, shown: Boolean) {
        action.visibility = if (shown) VISIBLE else GONE
        arrangeActions(action.parent as LinearLayout)
    }

    private fun LinearLayout.addActions(vararg actions: ActionCell) {
        for (action in actions) {
            if (childCount > 0) addView(actionDivider())
            addView(action)
        }
        arrangeActions(this)
    }

    private fun arrangeActions(group: LinearLayout) {
        val actions = group.children.filterIsInstance<ActionCell>().toList()
        val first = actions.firstOrNull { it.isVisible }
        val last = actions.lastOrNull { it.isVisible }
        actions.forEachIndexed { index, action ->
            if (index > 0) group.getChildAt(index * 2 - 1).isVisible = action.isVisible && action !== first
            if (action.isVisible) action.setCorners(top = action === first, bottom = action === last)
        }
    }

    fun showGlyph() {
        charView.alpha = 1f
    }

    private val actionGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = linearParams(matchParent, wrapContent, marginTop = if (mergedActions) verticalPadding * 3 else actionGroupGap)
        if (mergedActions) {
            addActions(actionCopy, actionAdd, actionFavorite, actionViewInTable)
        } else {
            addActions(actionCopy, actionFavorite)
        }
    }

    private val bottomBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = if (isWide) linearParams(0, wrapContent, weight = 1f) else linearParams(matchParent, wrapContent)
        setPaddingRelative(if (isWide) 0 else screenPadding, if (isWide) screenPadding else 0, screenPadding, screenPadding + bottomBuffer)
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
        backgroundPaint.color = this.context.getColor(R.color.layer0)
        charView.textColor = this.context.getColor(R.color.windowTextPrimary)
        title.setTextColor(this.context.getColor(R.color.windowTextPrimary))
        subtitle.setTextColor(this.context.getColor(R.color.windowTextSecondary))
        background = backgroundDrawable
        layoutParams = frameParams(matchParent, wrapContent, gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        clipChildren = false
        setWillNotDraw(false)
        addView(content)
        charView.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) zoomsGlyph = userConfig.detailsZoomEnabled
            zoomsGlyph && handleZoomTouch(view, event)
        }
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
        bottomBlock.updatePaddingRelative(bottom = screenPadding + bottomBuffer + navigationInset)
        super.onMeasure(widthSpec, heightMeasureSpec)
        val overflow = measuredHeight - (MeasureSpec.getSize(heightMeasureSpec) - statusInset)
        if (overflow > 0) {
            bottomBlock.updatePaddingRelative(bottom = screenPadding + navigationInset + maxOf(0, bottomBuffer - overflow))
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

    private fun actionDivider() = View(context).apply {
        layoutParams = linearParams(matchParent, hairlinePx)
        setBackgroundColor(context.getColor(R.color.layer0))
    }

    private fun copy(text: String) {
        context.toClipboard("Unicode", text)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, context.wrapBidi(text)), LENGTH_SHORT).show()
        }
    }

    private fun syncFavorite(animate: Boolean) {
        val favorite = boundCodePoint >= 0 && favoriteRepository.contains(boundCodePoint)
        if (actionFavorite.isFavorite == favorite && animate) return
        actionFavorite.setFavorite(favorite, animate)
    }

    private fun toggleFavorite() {
        val codePoint = boundCodePoint
        if (codePoint < 0) return
        if (favoriteRepository.contains(codePoint)) {
            if (favoriteRepository.remove(CodePoint(codePoint)) < 0) return
            syncFavorite(animate = true)
            actionFavorite.announce(context.getString(R.string.favorites_removed))
            return
        }
        val key = CodePoint(codePoint).char
        val added = favoriteRepository.add(key)
        if (added == FavoriteList.FULL) {
            actionFavorite.shake()
            showToast(context.getString(R.string.favorites_full_hint))
            return
        }
        if (added < 0) return
        syncFavorite(animate = true)
        actionFavorite.pop()
        actionFavorite.announce(context.getString(R.string.favorites_added))
        val abbreviation = boundAbbreviation
        val flew = delegate.onFavoriteAdded(
            source = charView,
            centerX = charView.width / 2f,
            centerY = charView.height / 2f,
            glyphSize = charView.textSize,
            label = abbreviation ?: key,
            isAbbreviation = abbreviation != null,
            key = key,
        )
        if (favoriteRepository.taught) return
        if (!flew) {
            val hint = if (KeyboardStatus.isOffered(context)) R.string.favorites_first_added else R.string.favorites_first_added_app
            showToast(context.getString(hint))
        }
        favoriteRepository.taught = true
    }

    private fun showToast(text: String) {
        toast?.cancel()
        toast = Toast.makeText(context, text, Toast.LENGTH_LONG).also { it.show() }
    }

    fun bind(codePoint: CodePoint, abbreviations: Map<CodePoint, String>) {
        boundCodePoint = codePoint.value
        boundAbbreviation = abbreviations[codePoint]
        updateFindInTable()
        syncFavorite(animate = false)
        tasks.start(Threads.storage, { unicodeStorage.getCharObj(codePoint) }) { obj -> if (obj != null) bindInfo(obj, abbreviations[codePoint]) }
    }

    private fun updateFindInTable() = setActionShown(actionViewInTable, delegate.isInTable(CodePoint(boundCodePoint)))

    fun refreshFace() {
        charView.face = delegate.faceFor(charView.text)
    }

    private fun bindInfo(obj: CharObj, abbreviation: String?) {
        title.text = obj.name
        subtitle.text = if (obj.subhead == null) obj.blockName else obj.blockName + SEPARATOR + obj.subhead
        charView.text = obj.char
        charView.abbreviation = abbreviation
        refreshFace()
        updateFindInTable()
        infoViews.forEachIndexed { index, infoView ->
            infoView.name = infoNames[index]
            infoView.value = obj.infoValues[index]
        }
        charObj = obj
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
        syncFavorite(animate = false)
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
