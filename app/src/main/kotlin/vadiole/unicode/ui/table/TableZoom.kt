package vadiole.unicode.ui.table

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.animatorDurationScale
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp

class TableZoom(
    private val list: TableView,
    private val overlay: ZoomOverlay,
    private val ladder: ZoomLadder,
    private val host: Host,
) : ZoomSwap.Listener {
    interface Host {
        val totalChars: Int
        val characterScale: Float
        val enlargeSmallChars: Boolean
        fun canZoom(): Boolean
        fun commitColumns(columns: Int, anchorRow: Int, rowTopOffset: Int)
        fun onZoomFinished(announce: Boolean)
    }

    private var state = IDLE
    private var swallowUntilUp = false
    private var restArmed = false
    private var isTouchDown = false
    private var anchorIndex = 0
    private var anchorRow = 0
    private var anchorTop = 0
    private var anchorV = 0f
    private var targetY = 0f
    private var offset = 0f
    private var fingerX = 0f
    private var aimX = 0f
    private var q = 0f
    private var lastQ = 0f
    private var qRaw = 0f
    private var qStartRaw = 0f
    private var target = 0
    private var visible = 0
    private var partner = -1
    private var rowV = 0
    private var rowP = 0
    private var previousRow = 0
    private var segment = 0
    private var latchedSegment = -1
    private var inBand = false
    private var bandFx = 0f
    private var pivotJ = 0
    private var pivotX = 0f
    private var glideFrom = 0
    private var glideFx = 0f
    private var txV = 0f
    private var txP = 0f
    private var columns = 1.0
    private var pitch = 0.0
    private var topUnclamped = 0.0
    private var top = 0.0
    private var fromFingers = false
    private var springDone = false
    private var bandSpring = true
    private var announcePending = false
    private var pointer0 = -1
    private var pointer1 = -1
    private var span = 0f
    private var focalX = 0f
    private var focalY = 0f
    private var span0 = 0f
    private var focal0X = 0f
    private var focal0Y = 0f
    private var lastEventTime = 0L
    private var lastHaptic = 0L
    private val sampleTime = LongArray(SAMPLES)
    private val sampleQ = FloatArray(SAMPLES)
    private var sampleHead = 0
    private var sampleCount = 0
    private val touchSlop = ViewConfiguration.get(list.context).scaledTouchSlop.toFloat()
    private val minSpan = 48f.dp(list.context)
    private val hapticInterval = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) 17L else 30L
    private val tickHaptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.SEGMENT_TICK
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    private val spring = SpringAnimator(SETTLE_STIFFNESS, 1f, SETTLE_MIN_CHANGE, onUpdate = ::onSpringUpdate, onEnd = ::onSpringEnd)
    private val swap = ZoomSwap(overlay, this)
    private var revealDeferred = false
    private val revealFallback = object : Runnable {
        override fun run() {
            if (state != REVEAL_PENDING) return
            if (!revealDeferred && list.isLayoutRequested && list.isAttachedToWindow) {
                revealDeferred = true
                list.postOnAnimation(this)
            } else {
                reveal()
            }
        }
    }
    private var lastVelocity = 0f

    init {
        overlay.zoom = this
    }

    val isActive: Boolean
        get() = state != IDLE

    val isSettling: Boolean
        get() = state == SETTLING

    val isRevealPending: Boolean
        get() = state == REVEAL_PENDING

    private val currentIndex: Int
        get() = ladder.indexOf(list.spanCount)

    val canStepIn: Boolean
        get() = currentIndex > 0

    val canStepOut: Boolean
        get() = currentIndex < ladder.lastIndex

    val debugPivotX: Float
        get() = if (inBand) bandFx else pivotX

    fun onTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            if (state == ARMED || state == PINCHING) finishNow()
            swallowUntilUp = false
            isTouchDown = true
        }
        val isEnd = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (isEnd) isTouchDown = false
        if (swallowUntilUp) {
            if (isGrab(ev, action)) {
                grab(ev)
            } else if (isRestPinch(ev, action)) {
                armFromRest(ev)
            } else if (isEnd) {
                swallowUntilUp = false
            }
            return true
        }
        return when (state) {
            IDLE -> {
                if (action == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount == 2) arm(ev)
                false
            }
            ARMED -> {
                val fromRest = restArmed
                onArmed(ev, action) || fromRest
            }
            PINCHING -> {
                onPinching(ev, action)
                true
            }
            else -> {
                if (isGrab(ev, action)) {
                    grab(ev)
                } else if (!isEnd) {
                    swallowUntilUp = true
                }
                true
            }
        }
    }

    private fun isGrab(ev: MotionEvent, action: Int) =
        action == MotionEvent.ACTION_POINTER_DOWN && state == SETTLING && ev.pointerCount == 2

    private fun isRestPinch(ev: MotionEvent, action: Int) =
        action == MotionEvent.ACTION_POINTER_DOWN && (state == IDLE || state == REVEAL_PENDING) && ev.pointerCount == 2

    private fun armFromRest(ev: MotionEvent) {
        if (state == REVEAL_PENDING) reveal()
        arm(ev)
        if (state != ARMED) return
        restArmed = true
        swallowUntilUp = false
    }

    private fun arm(ev: MotionEvent) {
        if (!host.canZoom()) return
        val current = currentIndex
        if (current < 0) return
        pointer0 = ev.getPointerId(0)
        pointer1 = ev.getPointerId(1)
        if (!measure(ev) || !pickAnchor(focalX, focalY)) return
        if (!overlay.beginPrepare(current, anchorIndex, anchorV, anchoredY())) return
        span0 = span
        focal0X = focalX
        focal0Y = focalY
        cancelRowPresses()
        state = ARMED
    }

    private fun onArmed(ev: MotionEvent, action: Int): Boolean {
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                if (!measure(ev)) {
                    disarm()
                    return false
                }
                val spanDelta = abs(span - span0)
                val focalDelta = hypot(focalX - focal0X, focalY - focal0Y)
                if (focalDelta > touchSlop && focalDelta > 2f * spanDelta) {
                    rebaseArmed()
                    overlay.hideWarm()
                } else if (spanDelta > touchSlop) {
                    return claim(ev)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val lifting = ev.actionIndex
                if (isTracked(ev.getPointerId(lifting))) {
                    if (ev.pointerCount > 2 && repair(ev, lifting)) rebaseArmed() else disarm()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> disarm()
        }
        return false
    }

    private fun rebaseArmed() {
        span0 = span
        focal0X = focalX
        focal0Y = focalY
    }

    private fun disarm() {
        if (restArmed) swallowUntilUp = true
        restArmed = false
        finishTeardown()
    }

    private fun finishTeardown() {
        state = IDLE
        overlay.hideAll()
        EmojiGlyphs.unpinAll()
        list.onZoomFinished()
    }

    private fun claim(ev: MotionEvent): Boolean {
        val current = currentIndex
        list.stopScroll()
        if (current < 0 || !pickAnchor(focalX, focalY)) {
            disarm()
            return false
        }
        if (!restArmed) {
            val cancel = MotionEvent.obtain(ev)
            cancel.action = MotionEvent.ACTION_CANCEL
            list.dispatchToList(cancel)
            cancel.recycle()
        }
        restArmed = false
        list.parent?.requestDisallowInterceptTouchEvent(true)
        targetY = anchoredY()
        offset = targetY - focalY
        fingerX = focalX - list.paddingLeft
        aimX = fingerX
        span0 = span
        qStartRaw = ladder.logSteps[current]
        qRaw = qStartRaw
        begin(current, current)
        fromFingers = true
        announcePending = false
        clearSamples()
        pushHistory(ev, ev.findPointerIndex(pointer0), ev.findPointerIndex(pointer1))
        pushSample(ev.eventTime, qStartRaw)
        lastEventTime = ev.eventTime
        list.suppressLayout(true)
        list.alpha = 0f
        state = PINCHING
        render()
        return true
    }

    private fun begin(current: Int, next: Int) {
        q = ladder.logSteps[current]
        lastQ = q
        visible = current
        partner = -1
        rowV = anchorRow
        target = next
        latchedSegment = -1
        inBand = false
        springDone = false
        overlay.claim(current, anchorIndex, anchorV, targetY)
        swap.reset(current)
    }

    private fun grab(ev: MotionEvent) {
        pointer0 = ev.getPointerId(0)
        pointer1 = ev.getPointerId(1)
        if (!measure(ev)) return
        spring.cancel()
        springDone = false
        swallowUntilUp = false
        qStartRaw = unband(q)
        qRaw = qStartRaw
        span0 = span
        offset = targetY - focalY
        fromFingers = true
        announcePending = false
        clearSamples()
        pushSample(ev.eventTime, qStartRaw)
        lastEventTime = ev.eventTime
        list.parent?.requestDisallowInterceptTouchEvent(true)
        state = PINCHING
    }

    private fun onPinching(ev: MotionEvent, action: Int) {
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                val index0 = ev.findPointerIndex(pointer0)
                val index1 = ev.findPointerIndex(pointer1)
                if (index0 < 0 || index1 < 0) {
                    release(ev.eventTime, useVelocity = false)
                    swallowUntilUp = true
                    return
                }
                pushHistory(ev, index0, index1)
                measure(ev)
                qRaw = rawQ(span)
                q = band(qRaw)
                targetY = focalY + offset
                fingerX = focalX - list.paddingLeft
                aimX = fingerX
                lastEventTime = ev.eventTime
                pushSample(ev.eventTime, qRaw)
                render()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val lifting = ev.actionIndex
                if (!isTracked(ev.getPointerId(lifting))) return
                if (ev.pointerCount > 2 && repair(ev, lifting)) {
                    qStartRaw = qRaw
                    span0 = span
                    offset = targetY - focalY
                } else {
                    release(ev.eventTime, useVelocity = true)
                    swallowUntilUp = true
                }
            }
            MotionEvent.ACTION_UP -> release(ev.eventTime, useVelocity = true)
            MotionEvent.ACTION_CANCEL -> release(ev.eventTime, useVelocity = false)
        }
    }

    private fun release(eventTime: Long, useVelocity: Boolean) {
        val measured = if (useVelocity) velocity(eventTime) else 0f
        lastVelocity = measured
        var next = visible
        if (abs(measured) >= FLICK_VELOCITY) {
            val projected = q + measured.coerceIn(-MAX_PROJECTION_VELOCITY, MAX_PROJECTION_VELOCITY) * PROJECTION_SECONDS
            if (measured > 0f && visible < ladder.lastIndex && projected >= ladder.thresholds[visible] + SWAP_HYSTERESIS) next = visible + 1
            if (measured < 0f && visible > 0 && projected <= ladder.thresholds[visible - 1] - SWAP_HYSTERESIS) next = visible - 1
        }
        val velocity = if (next == visible && (q - ladder.logSteps[visible]) * measured > 0f) 0f else measured
        if (!animatorsEnabled) {
            target = next
            if (next != visible) trySwap(next, force = true)
            commit()
            return
        }
        settleTo(next, qRaw, velocity)
    }

    private fun settleTo(index: Int, from: Float, velocity: Float) {
        state = SETTLING
        springDone = false
        val shown = band(from)
        bandSpring = shown == from
        val slope = if (bandSpring) 1f else bandSlope(from)
        val cap = maxOf(MAX_PROJECTION_VELOCITY, sqrt(settleStiffness(index, shown)) * abs(ladder.logSteps[index] - shown))
        val wasRunning = spring.isRunning
        q = shown
        spring.value = shown
        spring.velocity = (velocity * slope).coerceIn(-cap, cap)
        animateTo(index)
        val durationScale = animatorDurationScale
        if (!wasRunning && durationScale > 0f) {
            val refreshRate = list.display?.refreshRate?.takeIf { it > 0f } ?: 60f
            spring.advance(1.0 / refreshRate / durationScale)
        }
    }

    private fun animateTo(index: Int) {
        target = index
        spring.stiffness = settleStiffness(index, q)
        spring.animateTo(ladder.logSteps[index])
        list.scheduleRefineEmoji(0L)
    }

    private fun bandSlope(raw: Float): Float {
        val overshoot = maxOf(ladder.logSteps[0] - raw, raw - ladder.logSteps[ladder.lastIndex])
        val stretched = 1f + overshoot * BAND_SLOPE / BAND
        return BAND_SLOPE / (stretched * stretched)
    }

    private fun settleStiffness(index: Int, from: Float): Float {
        val distance = abs(ladder.logSteps[index] - from)
        if (distance == 0f) return MAX_STIFFNESS
        return (SETTLE_STIFFNESS * STEP_REF / distance).coerceIn(MIN_STIFFNESS, MAX_STIFFNESS)
    }

    private fun velocity(releaseTime: Long): Float {
        if (sampleCount == 0) return 0f
        val newest = (sampleHead - 1 + SAMPLES) % SAMPLES
        val newestTime = sampleTime[newest]
        if (releaseTime - newestTime > VELOCITY_STALE_MS) return 0f
        var n = 0
        var sumT = 0.0
        var sumQ = 0.0
        var sumTT = 0.0
        var sumTQ = 0.0
        for (i in 0 until sampleCount) {
            val slot = (newest - i + SAMPLES) % SAMPLES
            val time = sampleTime[slot]
            if (releaseTime - time > VELOCITY_WINDOW_MS) break
            val t = (time - newestTime) / 1000.0
            val value = sampleQ[slot].toDouble()
            sumT += t
            sumQ += value
            sumTT += t * t
            sumTQ += t * value
            n++
        }
        if (n < 3) return 0f
        val denominator = n * sumTT - sumT * sumT
        if (denominator <= 1e-12) return 0f
        val slope = (n * sumTQ - sumT * sumQ) / denominator
        return slope.toFloat().coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
    }

    private fun pushHistory(ev: MotionEvent, index0: Int, index1: Int) {
        for (h in 0 until ev.historySize) {
            val dx = ev.getHistoricalX(index1, h) - ev.getHistoricalX(index0, h)
            val dy = ev.getHistoricalY(index1, h) - ev.getHistoricalY(index0, h)
            pushSample(ev.getHistoricalEventTime(h), rawQ(hypot(dx, dy)))
        }
    }

    private fun pushSample(time: Long, value: Float) {
        sampleTime[sampleHead] = time
        sampleQ[sampleHead] = value
        sampleHead = (sampleHead + 1) % SAMPLES
        if (sampleCount < SAMPLES) sampleCount++
    }

    private fun clearSamples() {
        sampleHead = 0
        sampleCount = 0
    }

    override fun onCut() {
        if (fromFingers) haptic()
    }

    fun onPrepared() {
        if (state == PINCHING && latchTarget() != visible) render()
    }

    override fun onIdle() {
        if (state == SETTLING && springDone) commit()
    }

    private fun haptic() {
        val now = SystemClock.uptimeMillis()
        if (now - lastHaptic < hapticInterval) return
        list.performHapticFeedback(tickHaptic)
        lastHaptic = now
    }

    private fun isTracked(id: Int) = id == pointer0 || id == pointer1

    private fun repair(ev: MotionEvent, lifting: Int): Boolean {
        val keep = if (ev.getPointerId(lifting) == pointer0) pointer1 else pointer0
        for (index in 0 until ev.pointerCount) {
            if (index == lifting) continue
            val id = ev.getPointerId(index)
            if (id == keep) continue
            pointer0 = keep
            pointer1 = id
            return measure(ev)
        }
        return false
    }

    private fun measure(ev: MotionEvent): Boolean {
        val index0 = ev.findPointerIndex(pointer0)
        val index1 = ev.findPointerIndex(pointer1)
        if (index0 < 0 || index1 < 0) return false
        val x0 = ev.getX(index0)
        val y0 = ev.getY(index0)
        val x1 = ev.getX(index1)
        val y1 = ev.getY(index1)
        span = hypot(x1 - x0, y1 - y0)
        focalX = (x0 + x1) / 2f
        focalY = (y0 + y1) / 2f
        return true
    }

    private fun rawQ(span: Float) = qStartRaw - ln(maxOf(span, minSpan) / maxOf(span0, minSpan))

    private fun band(raw: Float): Float {
        val min = ladder.logSteps[0]
        val max = ladder.logSteps[ladder.lastIndex]
        return when {
            raw < min -> min - stretch(min - raw)
            raw > max -> max + stretch(raw - max)
            else -> raw
        }
    }

    private fun unband(value: Float): Float {
        val min = ladder.logSteps[0]
        val max = ladder.logSteps[ladder.lastIndex]
        return when {
            value < min -> min - unstretch(min - value)
            value > max -> max + unstretch(value - max)
            else -> value
        }
    }

    fun stepAtCenter(direction: Int, announce: Boolean) {
        val x = list.paddingLeft + list.rowWidth / 2f
        val y = list.paddingTop + (list.height - list.paddingTop - list.paddingBottom) / 2f
        step(direction, x, y, announce)
    }

    fun step(direction: Int, x: Float, y: Float, announce: Boolean) {
        if (state == ARMED || state == PINCHING) return
        if (state == SETTLING) {
            val next = ladder.next(target, direction)
            if (next == target) return
            announcePending = announcePending || announce
            if (abs(next - target) > 1) {
                finishNow()
                stepInstantly(next, x, y)
            } else {
                fromFingers = false
                aimX = x - list.paddingLeft
                animateTo(next)
            }
            return
        }
        if (!host.canZoom()) return
        val current = currentIndex
        if (current < 0) return
        val next = ladder.next(current, direction)
        if (next == current) return
        val instant = state == REVEAL_PENDING || !animatorsEnabled || abs(next - current) > 1
        val started = if (instant) stepInstantly(next, x, y) else startSettle(current, next, x, y)
        if (started) announcePending = announcePending || announce
    }

    private fun stepInstantly(next: Int, x: Float, y: Float): Boolean {
        if (state != REVEAL_PENDING) {
            list.stopScroll()
            if (!pickAnchor(x, y)) return false
            targetY = anchoredY()
        }
        val columns = ladder.steps[next]
        commitAt(columns, anchorIndex / columns, (targetY - anchorV * (list.rowWidth / columns)).roundToInt())
        return true
    }

    private fun startSettle(current: Int, next: Int, x: Float, y: Float): Boolean {
        list.stopScroll()
        if (!pickAnchor(x, y)) return false
        targetY = anchoredY()
        if (!overlay.beginPrepare(current, anchorIndex, anchorV, targetY)) return false
        cancelTouches()
        offset = 0f
        fingerX = x - list.paddingLeft
        aimX = fingerX
        begin(current, next)
        fromFingers = false
        overlay.bindAhead(next, current)
        list.suppressLayout(true)
        list.alpha = 0f
        state = SETTLING
        render()
        settleTo(next, q, 0f)
        return true
    }

    private fun render() {
        updateSegment()
        val wanted = latchTarget()
        if (wanted != visible) trySwap(wanted, force = false)
        layout()
        lastQ = q
    }

    private fun updateSegment() {
        val steps = ladder.logSteps
        if (q < steps[0] || q > steps[ladder.lastIndex]) {
            if (!inBand) {
                inBand = true
                bandFx = aimX.coerceIn(0f, overlay.rowWidth.toFloat())
            }
            return
        }
        inBand = false
        var s = 0
        while (s < ladder.lastIndex - 1 && q >= steps[s + 1]) s++
        if (s > 0 && q == steps[s] && visible == s - 1) s--
        segment = s
        if (q != steps[s] && q != steps[s + 1] && s != latchedSegment) latch(s)
    }

    private fun latch(s: Int) {
        val width = overlay.rowWidth.toFloat()
        val delta = ladder.steps[s + 1] - ladder.steps[s]
        val fx = aimX.coerceIn(0f, width)
        latchedSegment = s
        pivotJ = (fx * delta / width).roundToInt().coerceIn(0, delta)
        pivotX = pivotJ * width / delta
        glideFrom = if (lastQ <= ladder.logSteps[s]) s else s + 1
        glideFx = fx
    }

    private fun latchTarget(): Int {
        var wanted = visible
        val thresholds = ladder.thresholds
        if (state == PINCHING) {
            while (wanted < ladder.lastIndex && q >= thresholds[wanted] + SWAP_HYSTERESIS) wanted++
            while (wanted > 0 && q <= thresholds[wanted - 1] - SWAP_HYSTERESIS) wanted--
        } else {
            while (target > wanted && q >= thresholds[wanted]) wanted++
            while (target < wanted && q <= thresholds[wanted - 1]) wanted--
        }
        return wanted
    }

    private fun trySwap(index: Int, force: Boolean) {
        computeLayout()
        val tx = translation(index)
        val row = if (swap.isFadingOut && index == swap.shown) previousRow else partnerRow(index, tx)
        val backstop = if (index > visible) {
            q >= ladder.thresholds[visible] + 2f * SWAP_HYSTERESIS
        } else {
            q <= ladder.thresholds[visible - 1] - 2f * SWAP_HYSTERESIS
        }
        if (!overlay.ready(index, row, top, pitch, force || index != partner, backstop)) return
        val landed = overlay.clampTop(topUnclamped, row, overlay.rowCount(index), pitch)
        if (abs(landed - top) > CLAMP_EPSILON) {
            val absorbed = (top - topUnclamped).toFloat()
            offset += absorbed
            targetY += absorbed
        }
        previousRow = rowV
        rowV = row
        visible = index
        overlay.ensureNeighbours(index)
        swap.start(index, if (ZoomSwap.variant != ZoomSwap.DIP) 0f else if (state == PINCHING) velocity(lastEventTime) else spring.velocity)
    }

    private fun layout() {
        computeLayout()
        overlay.render(visible, rowV, txV, partner, rowP, txP, q, pitch, top, targetY)
    }

    private fun computeLayout() {
        columns = exp(q.toDouble())
        val onStep = q == ladder.logSteps[visible]
        pitch = when {
            onStep -> overlay.rowHeight(visible).toDouble()
            inBand -> overlay.rowHeight(visible) * ladder.steps[visible] / columns
            else -> {
                val lo = segment
                val logLo = ladder.logSteps[lo]
                val t = (q - logLo) / (ladder.logSteps[lo + 1] - logLo)
                val pitchLo = ln(overlay.rowHeight(lo).toDouble())
                exp(pitchLo + t * (ln(overlay.rowHeight(lo + 1).toDouble()) - pitchLo))
            }
        }
        topUnclamped = targetY - anchorV * pitch
        top = overlay.clampTop(topUnclamped, rowV, overlay.rowCount(visible), pitch)
        txV = translation(visible)
        partner = when {
            onStep || inBand -> -1
            visible == segment -> segment + 1
            visible == segment + 1 -> segment
            else -> -1
        }
        if (partner < 0) return
        txP = translation(partner)
        rowP = if (swap.isFadingOut && partner == swap.shown) previousRow else partnerRow(partner, txP)
    }

    private fun translation(index: Int): Float {
        val count = ladder.steps[index]
        if (inBand) return (bandFx * (1.0 - count / columns)).toFloat()
        val lo = segment
        if (ZoomSwap.variant != ZoomSwap.GLIDE || glideFx == pivotX) return (pivotX * (1.0 - count / columns)).toFloat()
        val from = glideFrom
        val to = if (from == lo) lo + 1 else lo
        val countFrom = ladder.steps[from].toDouble()
        val u = ((q - ladder.logSteps[from]) / (ladder.logSteps[to] - ladder.logSteps[from])).toDouble().coerceIn(0.0, 1.0)
        val fromX = glideFx * (1.0 - countFrom / columns) + (pivotX - glideFx) * (1.0 - countFrom / ladder.steps[to]) * u * u
        val shift = pivotJ * overlay.rowWidth / columns
        val loX = if (from == lo) fromX else fromX + shift
        return (if (index == lo) loX else loX - shift).toFloat()
    }

    private fun partnerRow(index: Int, tx: Float): Int {
        val count = ladder.steps[index]
        val cell = overlay.rowWidth / columns
        val column = floor((fingerX - tx) / cell).toInt().coerceIn(0, count - 1)
        val nearest = floor((2.0 * (anchorIndex - column) + count) / (2.0 * count)).toInt()
        return overlay.clampRow(nearest, overlay.rowCount(index), top, pitch)
    }

    fun nextRowToSharpen(): CharRow? {
        if (state != SETTLING) return null
        val row = when (target) {
            visible -> rowV
            partner -> rowP
            else -> anchorIndex / ladder.steps[target]
        }
        return overlay.nextRowToSharpen(target, row)
    }

    fun appendReadout(out: StringBuilder, line: Int) {
        if (line == 0) {
            out.append(STATE_NAMES[state]).append(' ').append(ZoomSwap.NAMES[ZoomSwap.variant])
                .append("  vq ").appendFixed(lastVelocity, 2)
                .append("  c ").appendFixed(columns.toFloat(), 2)
            return
        }
        out.append("V ").append(ladder.steps[visible])
            .append("  P ").append(if (partner >= 0) ladder.steps[partner] else 0)
        if (inBand) {
            out.append("  band")
        } else {
            out.append("  j ").append(pivotJ).append('/').append(ladder.steps[segment + 1] - ladder.steps[segment])
        }
        out.append("  pitch ").appendFixed(pitch.toFloat(), 1)
    }

    private fun onSpringUpdate(value: Float) {
        if (state != SETTLING) return
        q = if (bandSpring) band(value) else value
        render()
    }

    private fun onSpringEnd(canceled: Boolean) {
        if (canceled || state != SETTLING) return
        springDone = true
        if (visible != target) {
            trySwap(target, force = true)
            swap.end()
        }
        if (swap.isIdle) commit()
    }

    private fun commit() {
        swap.end()
        q = ladder.logSteps[visible]
        layout()
        val row = rowV.coerceIn(0, overlay.rowCount(visible) - 1)
        commitAt(ladder.steps[visible], row, (top + (row - rowV) * pitch).roundToInt())
    }

    private fun commitAt(columns: Int, row: Int, rowTop: Int) {
        list.suppressLayout(false)
        host.commitColumns(columns, row, rowTop - list.paddingTop)
        awaitReveal()
    }

    private fun awaitReveal() {
        if (state == REVEAL_PENDING) return
        state = REVEAL_PENDING
        revealDeferred = false
        list.postOnAnimation(revealFallback)
    }

    fun finishNow(forceReveal: Boolean = false) {
        fromFingers = false
        when (state) {
            ARMED -> disarm()
            PINCHING -> {
                target = visible
                swallowUntilUp = true
                commit()
            }
            SETTLING -> {
                spring.cancel()
                if (visible != target) trySwap(target, force = true)
                commit()
            }
        }
        if (forceReveal && state == REVEAL_PENDING) reveal()
    }

    fun reveal() {
        list.removeCallbacks(revealFallback)
        swap.end()
        if (list.alpha != 1f) list.alpha = 1f
        finishTeardown()
        val announce = announcePending
        announcePending = false
        host.onZoomFinished(announce)
    }

    private fun cancelRowPresses() {
        for (index in 0 until list.childCount) (list.getChildAt(index) as CharRow).cancelPress()
    }

    private fun cancelTouches() {
        cancelRowPresses()
        if (!isTouchDown) return
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        list.dispatchToList(cancel)
        cancel.recycle()
        swallowUntilUp = true
    }

    private fun pickAnchor(x: Float, y: Float): Boolean {
        val child = list.findChildViewUnder(x, y)?.takeIf { list.getChildAdapterPosition(it) != RecyclerView.NO_POSITION }
            ?: nearestChild(y)
            ?: return false
        val row = list.getChildAdapterPosition(child)
        val columns = list.spanCount
        val cell = list.rowWidth.toFloat() / columns
        val column = floor((x - list.paddingLeft) / cell).toInt().coerceIn(0, columns - 1)
        anchorRow = row
        anchorTop = child.top
        anchorIndex = (row * columns + column).coerceAtMost(host.totalChars - 1)
        anchorV = if (child.height > 0) ((y - child.top) / child.height).coerceIn(0f, 1f) else 0f
        return true
    }

    private fun anchoredY() = anchorTop + anchorV * (list.rowWidth / list.spanCount)

    private fun nearestChild(y: Float): View? {
        var nearest: View? = null
        var nearestDistance = Float.MAX_VALUE
        for (index in 0 until list.childCount) {
            val child = list.getChildAt(index)
            if (list.getChildAdapterPosition(child) == RecyclerView.NO_POSITION) continue
            val distance = when {
                y < child.top -> child.top - y
                y > child.bottom -> y - child.bottom
                else -> 0f
            }
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = child
            }
        }
        return nearest
    }

    companion object {
        private const val IDLE = 0
        private const val ARMED = 1
        private const val PINCHING = 2
        private const val SETTLING = 3
        private const val REVEAL_PENDING = 4
        private const val SETTLE_STIFFNESS = 700f
        private const val MIN_STIFFNESS = 350f
        private const val MAX_STIFFNESS = 1400f
        private val STEP_REF = ln(1.25f)
        private const val SETTLE_MIN_CHANGE = 0.0004f
        private const val SWAP_HYSTERESIS = 0.025f
        private const val CLAMP_EPSILON = 1e-3
        private const val FLICK_VELOCITY = 1.6f
        private const val SAMPLES = 16
        private const val VELOCITY_WINDOW_MS = 80L
        private const val VELOCITY_STALE_MS = 50L
        private const val MAX_VELOCITY = 10f
        private const val MAX_PROJECTION_VELOCITY = 4f
        private const val PROJECTION_SECONDS = 0.15f
        private const val BAND_SLOPE = 0.55f
        private const val MAX_STRETCH = 0.999f
        private val BAND = ln(1.12f)
        private val STATE_NAMES = arrayOf("idle", "armed", "pinching", "settling", "reveal")

        private fun stretch(overshoot: Float) = BAND * (1f - 1f / (overshoot * BAND_SLOPE / BAND + 1f))

        private fun unstretch(shown: Float) = BAND / BAND_SLOPE * (1f / (1f - (shown / BAND).coerceAtMost(MAX_STRETCH)) - 1f)
    }
}
