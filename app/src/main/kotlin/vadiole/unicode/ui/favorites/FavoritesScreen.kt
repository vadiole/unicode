package vadiole.unicode.ui.favorites

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.Insets
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Collections
import vadiole.unicode.ui.common.announceStatus
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.unicodeStorage
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.Threads
import vadiole.unicode.data.config.FavoriteList
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FavoriteText
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.singleCodePoint
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.TickHaptic
import vadiole.unicode.ui.common.addRawMovement
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.formatNumber
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.frequentTickInterval
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.common.playHaptic
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.common.toClipboard
import vadiole.unicode.ui.common.wrapBidi
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.settings.KeyboardStatus

class FavoritesScreen(
    context: Context,
    private val repository: FavoriteRepository,
    private val userConfig: UserConfig,
    private val abbreviations: () -> Map<CodePoint, String>,
    private val faceFor: (String) -> CharFace,
    onBack: () -> Unit,
) : Screen(context) {

    private class Row(val text: String, val codePoint: Int) {
        var dimmed = false
    }

    private class Drag(val holder: RecyclerView.ViewHolder, val fromStore: Int, val isHandle: Boolean) {
        var lifted = false
        var catchUp = false
        var settleStarted = false
    }

    private val rows = ArrayList<Row>()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxContentWidth = maxContentWidth(context)
    private val maxSettleExtra = MAX_SETTLE_EXTRA.dp(context)
    private val settleOmega = sqrt(FavoriteCell.SETTLE_STIFFNESS)
    private val bottomPadding = 24.dp(context)
    private val exclusionLimit = MAX_GESTURE_EXCLUSION.dp(context).toInt()
    private val exclusionRects = ArrayList<Rect>()
    private val exclusionPool = ArrayList<Rect>()
    private val bottomFirst = Comparator<Rect> { a, b -> b.bottom - a.bottom }
    private val handleHold = Runnable {
        val current = drag
        if (current != null && current.isHandle && !current.lifted) lift(current)
    }
    private var gestureInsets = Insets.NONE
    private var sideInset = 0
    private var navigationInset = 0
    private var isOwnWrite = false
    private var drag: Drag? = null
    private var startingHandleDrag = false
    private var velocityTracker: VelocityTracker? = null
    private var releaseVelocity = 0f
    private var lastTickTime = 0L
    private var toast: Toast? = null
    private val favoritesListener = FavoriteRepository.Listener { if (!isOwnWrite) rebuild(keepRemoved = true) }
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener { updateEmptyState() }

    private val cellDelegate: FavoriteCell.Delegate = object : FavoriteCell.Delegate {
        override fun onCopy(cell: FavoriteCell) {
            if (cell.isDimmed) return
            val text = cell.text
            context.toClipboard("Unicode", text)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                showToast(context.getString(R.string.toast_copied_to_clipboard, context.wrapBidi(text)), Toast.LENGTH_SHORT)
            }
        }

        override fun onToggle(cell: FavoriteCell, fromAccessibility: Boolean) = toggle(cell, fromAccessibility)

        override fun onHandleDown(cell: FavoriteCell): Boolean {
            if (cell.isDimmed || drag != null) return false
            startingHandleDrag = true
            touchHelper.startDrag(list.getChildViewHolder(cell))
            startingHandleDrag = false
            if (drag?.holder?.itemView !== cell) return false
            list.postDelayed(handleHold, ViewConfiguration.getLongPressTimeout().toLong())
            return true
        }

        override fun canMove(cell: FavoriteCell, up: Boolean): Boolean {
            val position = positionOf(cell)
            return position > 0 && !rows[position - 1].dimmed && neighbour(position, up) > 0
        }

        override fun onMove(cell: FavoriteCell, up: Boolean) = moveByAccessibility(cell, up)
    }

    private val adapter: CollectionView.Adapter = object : CollectionView.Adapter() {
        override fun getItemCount(): Int = if (rows.isEmpty()) 0 else rows.size + 1

        override fun getItemViewType(position: Int): Int = if (position == 0) TYPE_CAPTION else TYPE_ROW

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            if (viewType == TYPE_ROW) return CollectionView.Cell(FavoriteCell(context, cellDelegate))
            val longestHint = context.getString(R.string.favorites_hint)
            return CollectionView.Cell(object : TextView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                    val width = measuredWidth - totalPaddingLeft - totalPaddingRight
                    if (rows.size < 2 || width <= 0) return
                    val longest = StaticLayout.Builder.obtain(longestHint, 0, longestHint.length, paint, width)
                        .setIncludePad(includeFontPadding)
                        .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
                        .setBreakStrategy(breakStrategy)
                        .setHyphenationFrequency(hyphenationFrequency)
                        .apply { if (Build.VERSION.SDK_INT >= 28) setUseLineSpacingFromFallbacks(isFallbackLineSpacing) }
                        .build()
                    val height = longest.height + totalPaddingTop + totalPaddingBottom
                    if (height > measuredHeight) setMeasuredDimension(measuredWidth, height)
                }
            }.apply {
                layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
                setPaddingRelative(64.dp(context), 12.dp(context), 16.dp(context), 8.dp(context))
                textSize = TEXT_SECONDARY
                typeface = fontRegular
                includeFontPadding = false
                setTextColor(context.getColor(R.color.windowTextSecondary))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val cell = holder.itemView as? FavoriteCell ?: return bindCaption(holder.itemView as TextView)
            val row = rows[position - 1]
            val abbreviation = if (row.codePoint >= 0) abbreviations()[CodePoint(row.codePoint)] else null
            cell.bind(row.text, row.codePoint, nameOf(row), abbreviation, row.dimmed, faceFor)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int, payloads: MutableList<Any>) {
            val cell = holder.itemView as? FavoriteCell
            if (cell != null && payloads.isNotEmpty() && payloads.all { it === NAME_LOADED || it === GLYPHS_CHANGED }) {
                cell.updateName(nameOf(rows[position - 1]))
                cell.updateFace(faceFor)
            } else {
                super.onBindViewHolder(holder, position, payloads)
            }
        }

        override fun onViewRecycled(holder: CollectionView.Cell) {
            (holder.itemView as? FavoriteCell)?.reset()
        }
    }

    private val moveAnimator = FavoritesMoveAnimator()

    private val list: CollectionView = object : CollectionView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val side = maxOf(sideInset, (MeasureSpec.getSize(widthSpec) - maxContentWidth) / 2)
            val bottom = bottomPadding + navigationInset
            if (paddingLeft != side || paddingRight != side || paddingBottom != bottom) setPadding(side, 0, side, bottom)
            super.onMeasure(widthSpec, heightSpec)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            updateHandleExclusion()
        }
    }.apply {
        layoutManager = LinearLayoutManager(context)
        itemAnimator = moveAnimator
        adapter = this@FavoritesScreen.adapter
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = updateHandleExclusion()
        })
    }

    private val tick = TickHaptic(list, 0.8f)

    private val touchCallback: ItemTouchHelper.Callback = object : ItemTouchHelper.Callback() {
        override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
            val position = viewHolder.bindingAdapterPosition
            if (position < 1 || rows[position - 1].dimmed) return 0
            return makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
        }

        override fun isLongPressDragEnabled() = true

        override fun isItemViewSwipeEnabled() = false

        override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            target.bindingAdapterPosition > 0

        override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 1 || to < 1) return false
            rows.add(to - 1, rows.removeAt(from - 1))
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun onMoved(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            fromPos: Int,
            target: RecyclerView.ViewHolder,
            toPos: Int,
            x: Int,
            y: Int,
        ) {
            super.onMoved(recyclerView, viewHolder, fromPos, target, toPos, x, y)
            val now = SystemClock.uptimeMillis()
            if (now - lastTickTime >= frequentTickInterval) {
                lastTickTime = now
                tick.perform()
            }
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            if (actionState != ItemTouchHelper.ACTION_STATE_DRAG || viewHolder == null) return
            drag?.let(::finishDrag)
            val position = viewHolder.bindingAdapterPosition
            if (position < 1) return
            val next = Drag(viewHolder, storeIndex(position), startingHandleDrag)
            drag = next
            releaseVelocity = 0f
            velocityTracker?.clear()
            val cell = viewHolder.itemView as FavoriteCell
            val velocity = moveAnimator.handOff(viewHolder) + cell.motionVelocity
            moveAnimator.dragged = viewHolder
            cell.grab(velocity)
            if (!next.isHandle) lift(next)
        }

        override fun onChildDraw(
            c: Canvas,
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            dX: Float,
            dY: Float,
            actionState: Int,
            isCurrentlyActive: Boolean,
        ) {
            val current = drag ?: return
            if (current.holder !== viewHolder || current.settleStarted) return
            if (!isCurrentlyActive) {
                startSettle(current)
                return
            }
            if (current.isHandle && !current.lifted) {
                if (abs(dY) < touchSlop) return
                lift(current)
            }
            (viewHolder.itemView as FavoriteCell).follow(dY, keepOffset = current.catchUp)
            current.catchUp = false
        }

        override fun interpolateOutOfBoundsScroll(
            recyclerView: RecyclerView,
            viewSize: Int,
            viewSizeOutOfBounds: Int,
            totalSize: Int,
            msSinceStartScroll: Long,
        ): Int {
            val current = drag
            if (current != null && current.isHandle && !current.lifted) return 0
            return super.interpolateOutOfBoundsScroll(recyclerView, viewSize, viewSizeOutOfBounds, totalSize, msSinceStartScroll)
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            val current = drag ?: return
            if (current.holder === viewHolder) finishDrag(current)
        }

        override fun getAnimationDuration(recyclerView: RecyclerView, animationType: Int, animateDx: Float, animateDy: Float) = 0L
    }

    private val touchHelper = ItemTouchHelper(touchCallback)
    private var restoredPlace: Pair<String, Int>? = null

    @SuppressLint("WrongConstant")
    private val emptyBody = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontRegular
        gravity = Gravity.CENTER_HORIZONTAL
        breakStrategy = Layout.BREAK_STRATEGY_BALANCED
        maxWidth = 320.dp(context)
        setTextColor(context.getColor(R.color.windowTextSecondary))
    }
    private val emptyView = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(32.dp(context), EMPTY_PADDING_Y.dp(context), 32.dp(context), EMPTY_PADDING_Y.dp(context))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_star)
            imageTintList = context.getColorStateList(R.color.windowTextSecondary)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, linearParams(48.dp(context), 48.dp(context), Gravity.CENTER_HORIZONTAL))
        addView(TextView(context).apply {
            textSize = TEXT_TITLE
            typeface = fontSemibold
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(context.getColor(R.color.windowTextPrimary))
            setText(R.string.favorites_empty_title)
            ViewCompat.setAccessibilityHeading(this, true)
        }, linearParams(wrapContent, wrapContent, Gravity.CENTER_HORIZONTAL, marginTop = 16.dp(context)))
        addView(emptyBody, linearParams(wrapContent, wrapContent, Gravity.CENTER_HORIZONTAL, marginTop = 8.dp(context)))
    }
    private val emptyScroll = ScrollView(context).apply {
        isFillViewport = true
        visibility = GONE
        addView(emptyView, frameParams(matchParent, wrapContent))
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer0))
        touchHelper.attachToRecyclerView(list)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.favorites_title), onBack), linearParams(matchParent, wrapContent))
            addView(FrameLayout(context).apply {
                addView(list, frameParams(matchParent, matchParent))
                addView(emptyScroll, frameParams(matchParent, matchParent))
            }, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.systemBarsAndCutout
            sideInset = maxOf(bars.left, bars.right)
            gestureInsets = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
            navigationInset = bars.bottom
            emptyView.setPadding(32.dp(context) + bars.left, EMPTY_PADDING_Y.dp(context), 32.dp(context) + bars.right, EMPTY_PADDING_Y.dp(context) + bars.bottom)
            list.requestLayout()
            insets
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val dragging = drag != null
        if (dragging) {
            val tracker = track(event)
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                tracker.computeCurrentVelocity(1000)
                releaseVelocity = tracker.yVelocity
            }
        }
        val handled = super.dispatchTouchEvent(event)
        if (!dragging && drag != null) track(event)
        return handled
    }

    private fun track(event: MotionEvent): VelocityTracker {
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.addRawMovement(event)
        return tracker
    }

    override fun saveScreenState(out: Bundle) {
        val manager = list.layoutManager as LinearLayoutManager
        val position = manager.findFirstVisibleItemPosition()
        if (position < 1 || position > rows.size) return
        val view = manager.findViewByPosition(position) ?: return
        out.putString(KEY_FIRST, rows[position - 1].text)
        out.putInt(KEY_OFFSET, view.top - list.paddingTop)
    }

    override fun restoreScreenState(state: Bundle) {
        val text = state.getString(KEY_FIRST) ?: return
        restoredPlace = text to state.getInt(KEY_OFFSET)
    }

    private fun restorePlace() {
        val (text, offset) = restoredPlace ?: return
        restoredPlace = null
        val index = rows.indexOfFirst { it.text == text }
        if (index >= 0) (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index + 1, offset)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        repository.addListener(favoritesListener)
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        rebuild()
        if (unicodeStorage.loadedData == null) {
            tasks.start(Threads.workers, { unicodeStorage.data() }) {
                if (rows.isNotEmpty()) adapter.notifyItemRangeChanged(1, rows.size, NAME_LOADED)
            }
        }
    }

    override fun onDetachedFromWindow() {
        repository.removeListener(favoritesListener)
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        list.removeCallbacks(handleHold)
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private fun rebuild(keepRemoved: Boolean = false) {
        drag = null
        list.removeCallbacks(handleHold)
        list.cancelTouches()
        moveAnimator.dragged = null
        moveAnimator.endAnimations()
        for (index in 0 until list.childCount) (list.getChildAt(index) as? FavoriteCell)?.reset()
        val entries = repository.entries()
        val removed = if (keepRemoved) rows.filter { it.dimmed }.mapTo(HashSet()) { it.text } else Collections.emptySet()
        val texts = if (removed.isEmpty()) entries else FavoriteList.keepRemoved(entries, rows.map { it.text }, removed)
        val live = if (removed.isEmpty()) Collections.emptySet() else entries.toHashSet()
        rows.clear()
        for (text in texts) rows.add(Row(text, singleCodePoint(text)).apply { dimmed = removed.isNotEmpty() && text !in live })
        adapter.notifyDataSetChanged()
        updateEmptyState()
        restorePlace()
    }

    private fun updateEmptyState() {
        val empty = rows.isEmpty()
        emptyScroll.visibility = if (empty) VISIBLE else GONE
        if (!empty) return
        val hold = userConfig.dockEnabled || userConfig.tapCopies
        val body = when {
            accessibility.isTouchExplorationEnabled -> R.string.favorites_empty_body_talkback
            KeyboardStatus.isOffered(context) -> if (hold) R.string.favorites_empty_body_hold else R.string.favorites_empty_body
            else -> if (hold) R.string.favorites_empty_body_hold_app else R.string.favorites_empty_body_app
        }
        emptyBody.setText(body)
    }

    private fun toggle(cell: FavoriteCell, fromAccessibility: Boolean) {
        drag?.let(::finishDrag)
        val position = positionOf(cell)
        if (position < 1) return
        val row = rows[position - 1]
        if (!row.dimmed) {
            if (write { repository.remove(row.text) } < 0) {
                rebuild()
                return
            }
            row.dimmed = true
            cell.setDimmed(true)
            if (fromAccessibility) announce(cell, context.getString(R.string.favorites_removed))
        } else {
            val result = write { repository.insert(row.text, storeIndex(position)) }
            if (result == FavoriteList.FULL) {
                cell.star.shake()
                showToast(context.getString(R.string.favorites_full_hint), Toast.LENGTH_LONG)
                return
            }
            if (result < 0) {
                rebuild()
                return
            }
            row.dimmed = false
            cell.setDimmed(false)
            cell.star.pop()
            if (fromAccessibility) announce(cell, context.getString(R.string.favorites_added))
        }
        cell.notifyAccessibilityChanged()
        updateHandleExclusion()
        (list.findViewHolderForAdapterPosition(0)?.itemView as? TextView)?.let(::bindCaption)
    }

    fun refreshFaces() {
        if (rows.isNotEmpty()) adapter.notifyItemRangeChanged(1, rows.size, GLYPHS_CHANGED)
    }

    private fun bindCaption(caption: TextView) {
        caption.setText(if (rows.count { !it.dimmed } > 1) R.string.favorites_hint else R.string.favorites_hint_single)
    }

    private fun moveByAccessibility(cell: FavoriteCell, up: Boolean) {
        val position = positionOf(cell)
        if (position < 1 || drag != null) return
        val target = neighbour(position, up)
        if (target < 1) return
        val from = storeIndex(position)
        rows.add(target - 1, rows.removeAt(position - 1))
        adapter.notifyItemMoved(position, target)
        list.scrollToPosition(target)
        val to = storeIndex(target)
        write { repository.move(from, to) }
        announce(cell, context.getString(R.string.favorites_position, resources.formatNumber(to + 1), resources.formatNumber(rows.count { !it.dimmed })))
        cell.notifyAccessibilityChanged()
    }

    private fun lift(current: Drag) {
        current.lifted = true
        current.catchUp = current.isHandle
        list.removeCallbacks(handleHold)
        val cell = current.holder.itemView as FavoriteCell
        cell.releaseHandle()
        cell.cancelTouches()
        cell.liftTo(1f)
        list.playHaptic(HapticFeedbackConstantsCompat.DRAG_START)
    }

    private fun startSettle(current: Drag) {
        current.settleStarted = true
        val cell = current.holder.itemView as FavoriteCell
        val from = cell.translationY
        val velocity = cell.motionVelocity + if (current.lifted) releaseVelocity else 0f
        val away = from == 0f || sign(velocity) == sign(from)
        val limit = if (away) settleOmega * E.toFloat() * maxSettleExtra else settleOmega * abs(from)
        cell.settle(velocity.coerceIn(-limit, limit))
    }

    private fun finishDrag(current: Drag) {
        drag = null
        list.removeCallbacks(handleHold)
        if (!current.settleStarted) startSettle(current)
        val cell = current.holder.itemView as FavoriteCell
        cell.releaseHandle()
        cell.liftTo(0f)
        if (moveAnimator.dragged === current.holder) moveAnimator.dragged = null
        val position = current.holder.bindingAdapterPosition
        if (position < 1 || current.fromStore < 0) return
        val to = storeIndex(position)
        if (to != current.fromStore && to < repository.size && current.fromStore < repository.size) {
            write { repository.move(current.fromStore, to) }
        }
    }

    private fun updateHandleExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        exclusionRects.clear()
        val isRtl = isRtl
        val gestureInset = if (isRtl) gestureInsets.left else gestureInsets.right
        if (gestureInset > 0) {
            val edgeZone = if (isRtl) gestureInset else list.width - gestureInset
            for (index in 0 until list.childCount) {
                val cell = list.getChildAt(index) as? FavoriteCell ?: continue
                if (cell.isDimmed) continue
                val rect = exclusionPool.getOrNull(exclusionRects.size) ?: Rect().also { exclusionPool.add(it) }
                cell.getHandleBounds(rect)
                rect.offset(cell.left, cell.top)
                val isAtEdge = if (isRtl) rect.left < edgeZone else rect.right > edgeZone
                if (isAtEdge && rect.intersect(rect.left, 0, rect.right, list.height)) exclusionRects.add(rect)
            }
            exclusionRects.sortWith(bottomFirst)
            var remaining = exclusionLimit
            var kept = 0
            while (kept < exclusionRects.size && remaining > 0) {
                val rect = exclusionRects[kept++]
                if (rect.height() > remaining) rect.top = rect.bottom - remaining
                remaining -= rect.height()
            }
            while (exclusionRects.size > kept) exclusionRects.removeAt(exclusionRects.lastIndex)
        }
        list.systemGestureExclusionRects = exclusionRects
    }

    private inline fun <T> write(block: () -> T): T {
        isOwnWrite = true
        try {
            return block()
        } finally {
            isOwnWrite = false
        }
    }

    private fun nameOf(row: Row): String? {
        val data = unicodeStorage.loadedData ?: return null
        return if (row.codePoint >= 0) data.name(row.codePoint).orEmpty() else FavoriteText.name(row.text) { data.name(it) }.orEmpty()
    }

    private fun storeIndex(position: Int): Int {
        var index = position - 1
        for (i in 0 until position - 1) if (rows[i].dimmed) index--
        return index
    }

    private fun neighbour(position: Int, up: Boolean): Int {
        var target = if (up) position - 1 else position + 1
        while (target in 1..rows.size) {
            if (!rows[target - 1].dimmed) return target
            target += if (up) -1 else 1
        }
        return -1
    }

    private fun positionOf(cell: FavoriteCell): Int {
        if (cell.parent !== list) return -1
        return list.getChildViewHolder(cell).bindingAdapterPosition
    }

    private fun announce(cell: FavoriteCell, text: String) = cell.announceStatus(text)

    private fun showToast(text: String, duration: Int) {
        toast?.cancel()
        toast = Toast.makeText(context, text, duration).also { it.show() }
    }

    private companion object {
        const val TYPE_CAPTION = 0
        const val TYPE_ROW = 1
        const val MAX_SETTLE_EXTRA = 8f
        const val MAX_GESTURE_EXCLUSION = 200f
        const val EMPTY_PADDING_Y = 24
        const val KEY_FIRST = "first"
        const val KEY_OFFSET = "offset"
        val NAME_LOADED = Any()
        val GLYPHS_CHANGED = Any()
    }
}
