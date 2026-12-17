package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.CollectionInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.CollectionItemInfoCompat
import androidx.core.view.doOnLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.ScrollEdgeDecoration
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.LetterStylesController.Shift

class KeyboardStylesView(
    context: Context,
    private val controller: LetterStylesController,
    private val userConfig: UserConfig,
    private val preview: KeyPreview,
    private val rowHeight: Int,
    private val delegate: Delegate,
) : LinearLayout(context), KeyboardPanel {
    override var isInteractive = false
        set(value) {
            if (field && !value) cancelTouches()
            field = value
        }
    private val primaryColor = context.getColor(R.color.windowTextPrimary)
    private val secondaryColor = context.getColor(R.color.windowTextSecondary)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private var shown: IntArray? = null
    private var isResolved = false
    private var pendingShown: IntArray? = null
    private var hasPendingShown = false
    private val maps = arrayOfNulls<IntArray>(LetterStyle.entries.size)
    private val labelSets = arrayOfNulls<LabelSet>(LetterStyle.entries.size * 2)
    private var isChoosing = false
    private var offered = LetterStyle.entries.toList()
    private var table: IntArray? = null
    private val roll = KeyRoll { endPeek() }
    private var peekKey: KeyView? = null
    private var isTouchPeek = false
    private var currentStyle = controller.style
    private var previousStyle = currentStyle
    private var previousFrom = 1f
    private var morphStart = 0f
    private val styleSpring = SpringAnimator(STYLE_STIFFNESS, minVisibleChange = STYLE_MIN_CHANGE, value = 1f, onUpdate = { applyStyleMorph(it) })
    private val notStyled = context.getString(R.string.keyboard_not_styled)
    private val holeKeys = BooleanArray(KeyboardLetters.CHARS.length)

    private val header = KeyboardHeader(context, chevron = false)
    private val findButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_find_in_table)!!,
        size = 44.dp(context),
        floating = false,
        pressScale = false,
    ).apply {
        setPadding(0, 0, KeyboardView.HEADER_END.dp(context), 0)
        contentDescription = context.getString(R.string.details_find_in_table)
        setOnClickListener { findInTable() }
    }
    private val headerRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        addView(header, linearParams(0, matchParent, weight = 1f))
        addView(findButton, linearParams(wrapContent, matchParent))
    }

    private val chipClick = OnClickListener { cell -> select(cell as StyleChipCell) }
    private val chipsAdapter = object : CollectionView.Adapter() {
        override fun getItemCount() = offered.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val cell = StyleChipCell(context).apply { setOnClickListener(chipClick) }
            cell.layoutParams = RecyclerView.LayoutParams(chipWidth, matchParent)
            return CollectionView.Cell(cell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val cell = holder.itemView as StyleChipCell
            val style = offered[position]
            val params = cell.layoutParams
            if (params.width != chipWidth) {
                params.width = chipWidth
                cell.layoutParams = params
            }
            cell.contentDescription = context.getString(titleOf(style))
            bindSpecimen(cell, style)
            bindSelection(cell, style)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int, payloads: MutableList<Any>) {
            if (payloads.isEmpty() || payloads.any { it !== PAYLOAD_SELECTION && it !== PAYLOAD_SPECIMEN }) {
                onBindViewHolder(holder, position)
                return
            }
            val cell = holder.itemView as StyleChipCell
            val style = offered[position]
            if (payloads.any { it === PAYLOAD_SPECIMEN }) bindSpecimen(cell, style)
            if (payloads.any { it === PAYLOAD_SELECTION }) bindSelection(cell, style)
        }
    }

    private fun bindSelection(cell: StyleChipCell, style: LetterStyle) {
        cell.isChecked = style == controller.style
        cell.surfaceAlpha = surfaceAlpha(style)
    }

    private val stripPadding = STRIP_PADDING.dp(context)
    private val minChipWidth = MIN_CHIP_WIDTH.dp(context)
    private var chipWidth = minChipWidth
    private val stripLayout = object : GridLayoutManager(context, 1, HORIZONTAL, false) {
        override fun onInitializeAccessibilityNodeInfo(
            recycler: RecyclerView.Recycler,
            state: RecyclerView.State,
            info: AccessibilityNodeInfoCompat,
        ) {
            super.onInitializeAccessibilityNodeInfo(recycler, state, info)
            info.setCollectionInfo(CollectionInfoCompat.obtain(1, itemCount, false, CollectionInfoCompat.SELECTION_MODE_SINGLE))
        }

        override fun onInitializeAccessibilityNodeInfoForItem(
            recycler: RecyclerView.Recycler,
            state: RecyclerView.State,
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            val position = getPosition(host)
            val selected = position in offered.indices && offered[position] == controller.style
            info.setCollectionItemInfo(CollectionItemInfoCompat.obtain(0, 1, position, 1, false, selected))
        }
    }
    private val gestureLeft = Rect()
    private val gestureRight = Rect()
    private val gestureRects = ArrayList<Rect>(2)
    private val stripLocation = IntArray(2)
    private var isRevealing = false
    private val stripEdge = ScrollEdgeDecoration(
        horizontal = true,
        startRamp = STRIP_EDGE.dp(context).toFloat(),
        endRamp = STRIP_EDGE.dp(context).toFloat(),
        blurRadius = STRIP_BLUR.dp(context).toFloat(),
    )
    private val strip = object : CollectionView(context) {
        private val drawChildren: (Canvas) -> Unit = { super.dispatchDraw(it) }

        override fun shouldDelayChildPressedState() = false

        override fun dispatchDraw(canvas: Canvas) = stripEdge.drawChildren(canvas, this, drawChildren)

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN && isRevealing) stopScroll()
            return super.onInterceptTouchEvent(event)
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, heightSpec)
            updateChipWidth(measuredWidth)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            updateGestureExclusion()
        }

        override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
            val start = outChildren.size
            super.addChildrenForAccessibility(outChildren)
            outChildren.subList(start, outChildren.size).sortBy { getChildAdapterPosition(it) }
        }
    }.apply {
        layoutManager = stripLayout
        adapter = chipsAdapter
        clipToPadding = false
        setPadding(stripPadding, 0, stripPadding, 0)
        addItemDecoration(stripEdge)
        addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                val position = getChildAdapterPosition(view)
                if (position in offered.indices) bindSelection(view as StyleChipCell, offered[position])
            }

            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_SETTLING) isRevealing = false
            }
        })
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            updateGestureExclusion()
            insets
        }
    }

    private val shiftOff = context.getDrawable(R.drawable.ic_shift)!!
    private val shiftOn = context.getDrawable(R.drawable.ic_shift_on)!!
    private val shiftLock = context.getDrawable(R.drawable.ic_shift_lock)!!
    private var shiftIcon: Drawable? = null
    private val shiftOnState = context.getString(R.string.keyboard_shift_on)
    private val capsLockState = context.getString(R.string.keyboard_caps_lock)
    private val capsLockAction = context.getString(R.string.keyboard_caps_lock_action)
    private var hasCapsLockAction = false
    private lateinit var shiftKey: KeyView

    private val letters = KeyboardLetters(
        context,
        roll = roll,
        preview = preview,
        leading = { insets -> createShiftKey(insets) },
        onKeyDown = controller::keyDown,
        onKey = controller::key,
        onKeyAccessibility = controller::keyAccessibility,
        onDelete = { isRepeat -> controller.delete(isRepeat) },
        onDeleteEnd = controller::deleteEnd,
        onHold = { key, char -> startPeek(key, char, isTouch = true) },
        onHoldEnd = { key -> if (isTouchPeek && peekKey === key) endPeek() },
    )
    private lateinit var commaKey: KeyView
    private lateinit var periodKey: KeyView
    private lateinit var enterKey: KeyView

    init {
        orientation = VERTICAL
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.keyboard_styles))
        addView(headerRow, linearParams(matchParent, KeyboardLetters.FIELD_HEIGHT.dp(context)))
        addView(strip, linearParams(matchParent, rowHeight))
        addView(letters, linearParams(matchParent, wrapContent))
        addBottomRow()
        addAccessibilityPeeks()
        addPunctuationActions()
        refreshSurfaces()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sizing = KeyboardLetters.sizing(context, heightMeasureSpec, rowHeight)
        strip.layoutParams.height = rowHeight * sizing.resultRows
        if (stripLayout.spanCount != sizing.resultRows) stripLayout.spanCount = sizing.resultRows
        letters.applySizing(sizing)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(sizing.height, MeasureSpec.EXACTLY))
    }

    fun refreshSurfaces() {
        stripEdge.setColor(KeyboardSurfaces.surface)
        strip.invalidate()
    }

    private fun addAccessibilityPeeks() {
        val keys = letters.keys
        for (i in keys.indices) {
            val key = keys[i]
            val char = KeyboardLetters.CHARS[i]
            ViewCompat.replaceAccessibilityAction(key, ACTION_LONG_CLICK, null) { _, _ ->
                startPeek(key, char, isTouch = false)
                true
            }
            key.onAccessibilityFocusCleared = { if (!isTouchPeek && peekKey === key) endPeek() }
        }
    }

    private fun addPunctuationActions() {
        for (char in POPUP) {
            if (char == '.') continue
            ViewCompat.addAccessibilityAction(periodKey, char.toString()) { _, _ ->
                controller.keyAccessibility(char)
                endPeek()
                true
            }
        }
    }

    private fun createShiftKey(insets: Rect): View = KeyView(
        context,
        icon = shiftOff,
        flat = true,
        insets = insets,
        roll = roll,
        firesOnUp = false,
        onPress = { controller.shiftAccessibilityClick() },
    ).apply {
        contentDescription = context.getString(R.string.keyboard_shift)
        onDown = { controller.shiftDown() }
        onRelease = { controller.shiftUp() }
        onAccessibilityClick = { controller.shiftAccessibilityClick() }
        shiftKey = this
    }

    private fun addBottomRow() {
        val half = BottomRow.HALF.dp(context)
        val edge = BottomRow.EDGE.dp(context)
        val top = BottomRow.PANEL_TOP.dp(context)
        val keyHeight = BottomRow.height(context, BottomRow.PANEL_TOP)
        val narrow = NARROW_KEY.dp(context) + half * 2
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        row.addView(
            KeyView(
                context,
                icon = context.getDrawable(R.drawable.ic_table),
                insets = Rect(edge, top, half, edge),
                roll = roll,
                flushable = false,
                onPress = { delegate.onCloseStyles() },
            ).apply { contentDescription = context.getString(R.string.keyboard_styles_close) },
            linearParams(TABLE_KEY.dp(context) + edge + half, keyHeight),
        )
        row.addView(
            KeyView(
                context,
                icon = context.getDrawable(R.drawable.ic_keyboard),
                insets = Rect(half, top, half, edge),
                roll = roll,
                flushable = false,
                onPress = {
                    controller.finishRun()
                    delegate.onPreviousKeyboard()
                },
                onHold = { delegate.onKeyboardPicker() },
            ).apply {
                contentDescription = context.getString(R.string.keyboard_previous)
                ViewCompat.replaceAccessibilityAction(this, ACTION_LONG_CLICK, context.getString(R.string.keyboard_choose), null)
            },
            linearParams(narrow, keyHeight),
        )
        commaKey = punctuationKey(',', Rect(half, top, half, edge)).also { row.addView(it, linearParams(narrow, keyHeight)) }
        roll.addSlideKey(commaKey)
        row.addView(
            KeyView(
                context,
                label = context.getString(R.string.keyboard_space),
                insets = Rect(half, top, half, edge),
                roll = roll,
                onPress = { controller.space() },
            ).apply {
                contentDescription = context.getString(R.string.keyboard_space_description)
                onDown = { controller.keyDown(' ') }
                dragTracker = SpaceCursor(this, roll, onEnter = delegate::onCursorMode) { steps -> delegate.onMoveCursor(steps) }
            },
            linearParams(0, keyHeight, weight = 1f),
        )
        periodKey = punctuationKey('.', Rect(half, top, half, edge), onHold = { openPopup() }).also { row.addView(it, linearParams(narrow, keyHeight)) }
        roll.addSlideKey(periodKey)
        enterKey = KeyView(
            context,
            insets = Rect(half, top, edge, edge),
            roll = roll,
            onPress = { controller.enterKey() },
        ).apply {
            setIcon(EnterIcon.ENTER.drawable, animate = false)
            contentDescription = context.getString(R.string.keyboard_enter)
            onDown = { controller.keyDown('\n') }
        }
        row.addView(enterKey, linearParams(BottomRow.SQUARE.dp(context) + half + edge, keyHeight))
        addView(row, linearParams(matchParent, wrapContent))
    }

    private fun punctuationKey(char: Char, insets: Rect, onHold: (() -> Unit)? = null) = KeyView(
        context,
        label = char.toString(),
        labelSize = TEXT_TITLE,
        labelColor = R.color.windowTextPrimary,
        insets = insets,
        roll = roll,
        preview = preview,
        holdHaptic = false,
        onPress = { controller.key(char) },
        onHold = onHold,
    ).apply {
        onDown = { controller.keyDown(char) }
        onAccessibilityClick = { controller.keyAccessibility(char) }
    }

    fun setEnterAction(description: CharSequence, icon: EnterIcon, animate: Boolean) {
        enterKey.contentDescription = description
        enterKey.setIcon(icon.drawable, animate)
    }

    private fun openPopup() {
        val map = controller.map
        val labels = Array(POPUP.length) { LetterStyles.render(POPUP[it], map) }
        val textSize = KeyboardLetters.fitLabel(context, TEXT_TITLE, letters.keyHeight).sp(context)
        delegate.onOpenPopup(periodKey, POPUP, labels, textSize, letters.keyHeight)
    }

    fun setTable(shown: IntArray?, table: IntArray?) {
        this.table = table
        setShown(shown)
        refreshFind()
    }

    private fun setShown(shown: IntArray?) {
        if (!isInteractive) {
            pendingShown = shown
            hasPendingShown = true
            return
        }
        if (!applyShown(shown)) return
        chipsAdapter.notifyDataSetChanged()
        val style = storedStyle()
        isChoosing = true
        controller.updateStyle(style, mapOf(style))
        isChoosing = false
        if (controller.style != currentStyle) snapStyle() else snapLabels()
        refresh()
    }

    private fun applyShown(shown: IntArray?): Boolean {
        hasPendingShown = false
        pendingShown = null
        if (isResolved && shown === this.shown) return false
        this.shown = shown
        isResolved = true
        maps.fill(null)
        labelSets.fill(null)
        offered = LetterStyle.entries.filter { LetterStyles.isOffered(it, shown) }
        return true
    }

    private fun applyStoredStyle() {
        val style = storedStyle()
        controller.setStyle(style, mapOf(style))
    }

    private fun storedStyle(): LetterStyle {
        val stored = LetterStyle.of(userConfig.keyboardStyle)
        return when {
            stored != null && stored in offered -> stored
            LetterStyle.DEFAULT in offered -> LetterStyle.DEFAULT
            else -> LetterStyle.PLAIN
        }
    }

    private fun mapOf(style: LetterStyle): IntArray =
        maps[style.ordinal] ?: LetterStyles.resolve(style, shown).also { maps[style.ordinal] = it }

    @SuppressLint("AccessibilityFocus")
    override fun open() {
        val isReversal = visibility == VISIBLE && alpha > 0f
        if (hasPendingShown) applyShown(pendingShown)
        isChoosing = true
        applyStoredStyle()
        controller.open(keepShift = isReversal)
        isChoosing = false
        if (!isReversal || controller.style != currentStyle) snapStyle()
        chipsAdapter.notifyDataSetChanged()
        refresh()
        if (!isReversal) centerSelected()
        if (accessibility.isTouchExplorationEnabled) {
            header.post { header.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }
    }

    override fun close() {
        endPeek()
        controller.close()
    }

    private fun findInTable() {
        val codePoint = findTarget(controller.style)
        roll.flush()
        controller.finishRun()
        delegate.onFindInTable(codePoint)
    }

    private fun refreshFind() {
        val table = table
        val enabled = table != null && table.binarySearch(findTarget(controller.style)) >= 0
        findButton.isEnabled = enabled
        findButton.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    private fun startPeek(key: KeyView, char: Char, isTouch: Boolean) {
        val isScrub = isTouch && isTouchPeek && peekKey != null
        if (isScrub) KeyFeedback.tick(key) else endPeek()
        if (isTouch && !isScrub) KeyFeedback.hold(key)
        peekKey = key
        isTouchPeek = isTouch
        delegate.onPeek(if (isTouch) controller.heldCodePoint(char) else controller.accessibilityCodePoint(char), key)
    }

    fun showPeek(char: CharObj, key: KeyView) {
        if (key !== peekKey || (isTouchPeek && !key.isHolding)) return
        header.peek(char, null)
    }

    fun endPeek() {
        if (peekKey == null) return
        peekKey = null
        isTouchPeek = false
        delegate.onPeekEnd()
        header.endPeek()
    }

    fun endTouchPeek() {
        if (isTouchPeek) endPeek()
    }

    override fun onRequestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && !isTouchPeek) endPeek()
        return super.onRequestSendAccessibilityEvent(child, event)
    }

    fun onRunChanged() {
        if (isInteractive) chipsAdapter.notifyItemRangeChanged(0, offered.size, PAYLOAD_SPECIMEN)
    }

    private fun bindSpecimen(cell: StyleChipCell, style: LetterStyle) {
        val run = controller.run
        val showsRun = run.isNotEmpty() && run[run.length - 1] != ' '
        val specimen = when {
            showsRun -> run
            style.hasCase -> SPECIMEN
            else -> SPECIMEN_SINGLE
        }
        cell.setSpecimen(specimen, mapOf(style), dimmable = style != LetterStyle.PLAIN)
    }

    override fun reset() {
        endPeek()
        strip.stopScroll()
    }

    private fun refresh(relabelsPrevious: Boolean = true) {
        header.title = context.getString(titleOf(controller.style))
        refreshFind()
        updateShift(relabelsPrevious)
    }

    fun refreshShift() {
        if (isInteractive && !isChoosing) updateShift(relabelsPrevious = true)
    }

    private fun updateShift(relabelsPrevious: Boolean) {
        val style = controller.style
        shiftKey.isEnabled = style.hasCase
        val shift = controller.shift
        val icon = when {
            !style.hasCase -> shiftOff
            shift == Shift.LOCKED -> shiftLock
            controller.showsShiftOn -> shiftOn
            else -> shiftOff
        }
        if (icon !== shiftIcon) {
            shiftIcon = icon
            shiftKey.setIcon(icon)
        }
        val state = when {
            !style.hasCase -> null
            shift == Shift.LOCKED -> capsLockState
            controller.showsShiftOn -> shiftOnState
            else -> null
        }
        ViewCompat.setStateDescription(shiftKey, state)
        val wantsLockAction = style.hasCase && shift != Shift.LOCKED
        if (wantsLockAction != hasCapsLockAction) {
            hasCapsLockAction = wantsLockAction
            if (wantsLockAction) {
                ViewCompat.replaceAccessibilityAction(shiftKey, ACTION_LONG_CLICK, capsLockAction) { _, _ ->
                    controller.lockShift()
                    true
                }
            } else {
                ViewCompat.removeAccessibilityAction(shiftKey, ACTION_LONG_CLICK.id)
            }
        }
        relabel(relabelsPrevious)
    }

    private fun relabel(relabelsPrevious: Boolean) {
        val style = currentStyle
        val capitals = controller.showsCapitals
        val labels = labelsOf(style, capitals)
        val keys = letters.keys
        for (i in keys.indices) {
            val key = keys[i]
            relabelKey(key, i, style, capitals, relabelsPrevious)
            key.contentDescription = labels.descriptions[i]
            val isHole = labels.holes[i]
            if (holeKeys[i] != isHole) {
                holeKeys[i] = isHole
                ViewCompat.setStateDescription(key, if (isHole) notStyled else null)
            }
        }
        relabelKey(commaKey, COMMA, style, capitals, relabelsPrevious)
        relabelKey(periodKey, PERIOD, style, capitals, relabelsPrevious)
        commaKey.contentDescription = commaKey.label
        periodKey.contentDescription = periodKey.label
    }

    private fun relabelKey(key: KeyView, index: Int, style: LetterStyle, capitals: Boolean, relabelsPrevious: Boolean) {
        label(key, index, style, capitals, LABEL_CURRENT)
        if (!relabelsPrevious || !key.isCrossfading) return
        val previous = styleOf(key.previousTag)
        label(key, index, previous, previous.hasCase && (controller.isShiftHeld || controller.shift != Shift.OFF), LABEL_PREVIOUS)
    }

    private fun styleOf(tag: Int): LetterStyle = if (tag < 0) currentStyle else LetterStyle.entries[tag]

    private fun label(key: KeyView, index: Int, style: LetterStyle, capitals: Boolean, slot: Int) {
        val labels = labelsOf(style, capitals)
        val isHole = labels.holes[index]
        val text = labels.texts[index]
        val color = if (isHole) secondaryColor else primaryColor
        val inkReference = if (!isHole && index < KeyboardLetters.CHARS.length) labels.inkReference else null
        when (slot) {
            LABEL_CURRENT -> key.setLabel(text, color, inkReference, style.ordinal)
            LABEL_PREVIOUS -> key.setPreviousLabel(text, color, inkReference)
            else -> key.crossfadeTo(style.ordinal, text, color, inkReference)
        }
    }

    private fun labelsOf(style: LetterStyle, capitals: Boolean): LabelSet {
        val slot = style.ordinal * 2 + if (capitals) 1 else 0
        labelSets[slot]?.let { return it }
        val map = mapOf(style)
        val chars = KeyboardLetters.CHARS
        val count = chars.length + 2
        val texts = arrayOfNulls<String>(count)
        val descriptions = arrayOfNulls<String>(count)
        val holes = BooleanArray(count)
        for (i in 0 until count) {
            val source = when (i) {
                COMMA -> ','
                PERIOD -> '.'
                else -> if (capitals) chars[i].uppercaseChar() else chars[i]
            }
            val isHole = LetterStyles.isHole(source, map)
            texts[i] = LetterStyles.render(source, map)
            descriptions[i] = describe(source, map, style, isHole)
            holes[i] = isHole
        }
        val inkReference = if (style == LetterStyle.SUPERSCRIPT || style == LetterStyle.SUBSCRIPT) LetterStyles.render(INK_REFERENCE, map) else null
        return LabelSet(texts.requireNoNulls(), descriptions.requireNoNulls(), holes, inkReference).also { labelSets[slot] = it }
    }

    private class LabelSet(val texts: Array<String>, val descriptions: Array<String>, val holes: BooleanArray, val inkReference: String?)

    private fun retargetStyle(style: LetterStyle) {
        val progress = styleSpring.value
        val dropped: LetterStyle?
        val start: Float
        if (style == previousStyle && progress < 1f) {
            start = previousFrom * (1f - progress)
            previousFrom = if (1f - start > 0f) minOf(1f, progress / (1f - start)) else 0f
            previousStyle = currentStyle
            dropped = null
        } else {
            val previousVisible = previousFrom * (1f - progress)
            if (progress >= previousVisible) {
                dropped = previousStyle
                previousStyle = currentStyle
                previousFrom = progress
            } else {
                dropped = currentStyle
                previousFrom = previousVisible
            }
            start = 0f
        }
        currentStyle = style
        morphStart = start
        styleSpring.cancel()
        styleSpring.value = start
        val capitals = controller.showsCapitals
        val keys = letters.keys
        for (i in keys.indices) label(keys[i], i, style, capitals, LABEL_CROSSFADE)
        label(commaKey, COMMA, style, capitals, LABEL_CROSSFADE)
        label(periodKey, PERIOD, style, capitals, LABEL_CROSSFADE)
        applyStyleMorph(start)
        if (dropped != null && dropped != previousStyle && dropped != style) updateSurface(dropped)
        if (start < 1f) styleSpring.animateTo(1f)
    }

    private fun applyStyleMorph(progress: Float) {
        val morph = if (morphStart >= 1f) 1f else ((progress - morphStart) / (1f - morphStart)).coerceIn(0f, 1f)
        letters.setMorph(morph)
        commaKey.setMorph(morph)
        periodKey.setMorph(morph)
        updateSurface(previousStyle)
        updateSurface(currentStyle)
    }

    private fun updateSurface(style: LetterStyle) {
        val position = offered.indexOf(style)
        if (position < 0) return
        val cell = strip.findViewHolderForAdapterPosition(position)?.itemView as? StyleChipCell ?: return
        cell.surfaceAlpha = surfaceAlpha(style)
    }

    private fun surfaceAlpha(style: LetterStyle): Float {
        val progress = styleSpring.value
        return when (style) {
            currentStyle -> progress
            previousStyle -> previousFrom * (1f - progress)
            else -> 0f
        }
    }

    private fun snapStyle() {
        styleSpring.cancel()
        styleSpring.value = 1f
        currentStyle = controller.style
        previousStyle = currentStyle
        previousFrom = 1f
        morphStart = 0f
        snapLabels()
    }

    private fun snapLabels() {
        for (key in letters.keys) key.snapLabel()
        commaKey.snapLabel()
        periodKey.snapLabel()
    }

    private fun describe(source: Char, map: IntArray, style: LetterStyle, isHole: Boolean): String {
        if (isHole || !source.isLetter()) return source.toString()
        val lower = source.lowercaseChar()
        val isUpper = when (style.caseMode) {
            CaseMode.UPPER_ONLY -> true
            CaseMode.LOWER_ONLY -> false
            CaseMode.BOTH -> source.isUpperCase() && map[source.code] != map[lower.code]
        }
        return (if (isUpper) source.uppercaseChar() else lower).toString()
    }

    private fun select(cell: StyleChipCell) {
        val position = strip.getChildAdapterPosition(cell)
        if (position !in offered.indices) return
        val style = offered[position]
        if (style == controller.style) return
        val old = offered.indexOf(controller.style)
        endPeek()
        preview.hide()
        isChoosing = true
        controller.chooseStyle(style, mapOf(style))
        isChoosing = false
        userConfig.keyboardStyle = style.id
        retargetStyle(style)
        cell.isChecked = true
        if (old >= 0) chipsAdapter.notifyItemChanged(old, PAYLOAD_SELECTION)
        chipsAdapter.notifyItemChanged(position, PAYLOAD_SELECTION)
        refresh(relabelsPrevious = false)
        revealChip(cell)
    }

    private fun revealChip(cell: View) {
        val left = strip.paddingLeft
        val right = strip.width - strip.paddingRight
        val dx = when {
            cell.left < left -> cell.left - left
            cell.right > right -> cell.right - right
            else -> 0
        }
        if (dx == 0) return
        strip.smoothScrollBy(dx, 0)
        isRevealing = strip.scrollState == RecyclerView.SCROLL_STATE_SETTLING
    }

    private fun centerSelected() {
        strip.stopScroll()
        val index = offered.indexOf(controller.style)
        if (index < 0) return
        if (strip.width == 0) {
            strip.doOnLayout { centerSelected() }
            return
        }
        val offset = (strip.width - strip.paddingLeft - strip.paddingRight - chipWidth) / 2
        stripLayout.scrollToPositionWithOffset(index, maxOf(0, offset))
    }

    private fun updateChipWidth(width: Int) {
        val content = width - stripPadding * 2
        if (content <= 0) return
        val columns = maxOf(1, content / minChipWidth)
        val next = (content / (columns + HALF_CHIP)).toInt()
        if (next == chipWidth) return
        chipWidth = next
        for (i in 0 until strip.childCount) {
            val child = strip.getChildAt(i)
            val params = child.layoutParams
            params.width = next
            child.layoutParams = params
        }
    }

    private fun updateGestureExclusion() {
        if (Build.VERSION.SDK_INT < 29 || strip.width == 0) return
        val insets = ViewCompat.getRootWindowInsets(strip)?.getInsets(WindowInsetsCompat.Type.systemGestures())
        gestureRects.clear()
        if (insets != null) {
            strip.getLocationInWindow(stripLocation)
            val height = strip.height
            val leftEdge = insets.left - stripLocation[0]
            if (insets.left > 0 && leftEdge > 0) {
                gestureLeft.set(0, 0, minOf(leftEdge, strip.width), height)
                gestureRects.add(gestureLeft)
            }
            val rightEdge = strip.rootView.width - insets.right - stripLocation[0]
            if (insets.right > 0 && rightEdge < strip.width) {
                gestureRight.set(maxOf(0, rightEdge), 0, strip.width, height)
                gestureRects.add(gestureRight)
            }
        }
        strip.systemGestureExclusionRects = gestureRects
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        styleSpring.cancel()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)

    interface Delegate {
        fun onCloseStyles()
        fun onPreviousKeyboard()
        fun onKeyboardPicker()
        fun onFindInTable(codePoint: Int)
        fun onMoveCursor(steps: Int): Int
        fun onCursorMode()
        fun onPeek(codePoint: Int, key: KeyView)
        fun onPeekEnd()
        fun onOpenPopup(key: KeyView, sources: String, labels: Array<String>, textSize: Float, cellHeight: Int)
    }

    companion object {
        private const val SPECIMEN = "Aa"
        private const val SPECIMEN_SINGLE = "a"
        private const val INK_REFERENCE = 'x'
        private const val POPUP = "|&/-'!?."
        private const val STRIP_PADDING = 8
        private const val MIN_CHIP_WIDTH = 64
        private const val HALF_CHIP = 0.5f
        private const val STRIP_EDGE = 16
        private const val STRIP_BLUR = 5
        private const val NARROW_KEY = 40
        private const val TABLE_KEY = 44
        private const val STYLE_STIFFNESS = 900f
        private const val STYLE_MIN_CHANGE = 0.002f
        private const val LABEL_CURRENT = 0
        private const val LABEL_PREVIOUS = 1
        private const val LABEL_CROSSFADE = 2
        private val COMMA = KeyboardLetters.CHARS.length
        private val PERIOD = KeyboardLetters.CHARS.length + 1
        private val PAYLOAD_SELECTION = Any()
        private val PAYLOAD_SPECIMEN = Any()

        fun findTarget(style: LetterStyle): Int =
            style.base[(if (style == LetterStyle.SMALL_CAPS) 'a' else style.sample).code]

        fun titleOf(style: LetterStyle): Int = when (style) {
            LetterStyle.PLAIN -> R.string.letter_style_plain
            LetterStyle.BOLD -> R.string.letter_style_bold
            LetterStyle.ITALIC -> R.string.letter_style_italic
            LetterStyle.BOLD_ITALIC -> R.string.letter_style_bold_italic
            LetterStyle.SCRIPT -> R.string.letter_style_script
            LetterStyle.BOLD_SCRIPT -> R.string.letter_style_bold_script
            LetterStyle.FRAKTUR -> R.string.letter_style_fraktur
            LetterStyle.BOLD_FRAKTUR -> R.string.letter_style_bold_fraktur
            LetterStyle.DOUBLE_STRUCK -> R.string.letter_style_double_struck
            LetterStyle.SMALL_CAPS -> R.string.letter_style_small_caps
            LetterStyle.CIRCLED -> R.string.letter_style_circled
            LetterStyle.NEGATIVE_CIRCLED -> R.string.letter_style_negative_circled
            LetterStyle.SQUARED -> R.string.letter_style_squared
            LetterStyle.FULLWIDTH -> R.string.letter_style_fullwidth
            LetterStyle.SUPERSCRIPT -> R.string.letter_style_superscript
            LetterStyle.SUBSCRIPT -> R.string.letter_style_subscript
            LetterStyle.SANS -> R.string.letter_style_sans
            LetterStyle.SANS_BOLD -> R.string.letter_style_sans_bold
            LetterStyle.SANS_ITALIC -> R.string.letter_style_sans_italic
            LetterStyle.SANS_BOLD_ITALIC -> R.string.letter_style_sans_bold_italic
            LetterStyle.MONOSPACE -> R.string.letter_style_monospace
        }
    }
}
