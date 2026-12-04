package vadiole.unicode.ui.table

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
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
) {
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
    private var anchorU = 0f
    private var anchorV = 0f
    private var anchorY = 0f
    private var anchorOffset = 0f
    private var q = 0f
    private var qRaw = 0f
    private var qStartRaw = 0f
    private var startIndex = 0
    private var target = 0
    private var pairIndex = 0
    private var isDirectPair = false
    private var pairLo = 0
    private var pairHi = 0
    private var third = -1
    private var shownLo = -1
    private var shownHi = -1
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
    private var tickedIndex = 0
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
    private var lastT = 0f
    private var lastVelocity = 0f

    init {
        overlay.readout = this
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
        val lower = if (current > 0) current - 1 else -1
        val higher = if (current < ladder.lastIndex) current + 1 else -1
        if (!overlay.beginPrepare(current, lower, higher, anchorIndex, anchorU, anchorV, focalY)) return
        startIndex = current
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
        val grew = span > span0
        anchorY = focalY
        anchorOffset = 0f
        span0 = span
        startIndex = current
        target = current
        qStartRaw = ladder.logSteps[current]
        qRaw = qStartRaw
        q = qStartRaw
        tickedIndex = current
        isDirectPair = false
        pairIndex = (if (grew) current - 1 else current).coerceIn(0, ladder.lastIndex - 1)
        third = -1
        shownLo = -1
        shownHi = -1
        announcePending = false
        clearSamples()
        pushHistory(ev, ev.findPointerIndex(pointer0), ev.findPointerIndex(pointer1))
        pushSample(ev.eventTime, qStartRaw)
        overlay.claim(current, anchorIndex, anchorU, anchorV, anchorY)
        list.suppressLayout(true)
        list.alpha = 0f
        state = PINCHING
        render()
        return true
    }

    private fun grab(ev: MotionEvent) {
        pointer0 = ev.getPointerId(0)
        pointer1 = ev.getPointerId(1)
        if (!measure(ev)) return
        spring.cancel()
        swallowUntilUp = false
        val sigma = sigma(q)
        startIndex = currentIndex
        qStartRaw = unband(q)
        qRaw = qStartRaw
        span0 = span
        anchorOffset = anchorY - focalY
        tickedIndex = restingTarget(sigma)
        announcePending = false
        clearSamples()
        pushSample(ev.eventTime, qStartRaw)
        list.parent?.requestDisallowInterceptTouchEvent(true)
        state = PINCHING
        overlay.settleIndex = -1
        if (isDirectPair) {
            isDirectPair = false
            pairIndex = floor(sigma).toInt().coerceIn(0, ladder.lastIndex - 1)
            render()
        }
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
                anchorY = focalY + anchorOffset
                pushSample(ev.eventTime, qRaw)
                val sigma = sigma(q)
                render()
                tick(sigma)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val lifting = ev.actionIndex
                if (!isTracked(ev.getPointerId(lifting))) return
                if (ev.pointerCount > 2 && repair(ev, lifting)) {
                    qStartRaw = qRaw
                    span0 = span
                    anchorOffset = anchorY - focalY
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
        val velocity = if (useVelocity) velocity(eventTime) else 0f
        lastVelocity = velocity
        val sigma = sigma(q)
        val next = projectTarget(sigma, velocity.coerceIn(-MAX_PROJECTION_VELOCITY, MAX_PROJECTION_VELOCITY))
        if (next != tickedIndex) haptic()
        if (!animatorsEnabled) {
            target = next
            commit(next)
            return
        }
        overlay.ensureSlot(next, sigma)
        overlay.bindVisible(next, q, anchorY)
        overlay.bindVisible(next, ladder.logSteps[next], anchorY)
        settleTo(next, qRaw, velocity)
    }

    private fun projectTarget(sigma: Float, velocity: Float): Int {
        val nearest = sigma.roundToInt()
        val projected = sigma(q + velocity * PROJECTION_SECONDS).roundToInt()
            .coerceIn(nearest - 1, nearest + 1)
            .coerceIn(0, ladder.lastIndex)
        if (projected != startIndex) return projected
        val resting = restingTarget(sigma)
        return if ((resting - startIndex) * velocity >= -BIAS_VELOCITY) resting else projected
    }

    private fun restingTarget(sigma: Float): Int {
        val nearest = sigma.roundToInt().coerceIn(0, ladder.lastIndex)
        val offset = sigma - startIndex
        if (nearest != startIndex || abs(offset) < COMMIT_BIAS || abs(offset) >= 1f) return nearest
        return ladder.next(startIndex, if (offset > 0f) 1 else -1)
    }

    private fun settleTo(index: Int, from: Float, velocity: Float) {
        state = SETTLING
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
        overlay.settleIndex = index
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

    private fun tick(sigma: Float) {
        val outcome = restingTarget(sigma - if (sigma > tickedIndex) TICK_HYSTERESIS else -TICK_HYSTERESIS)
        if (outcome != tickedIndex && haptic()) tickedIndex = outcome
    }

    private fun haptic(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastHaptic < hapticInterval) return false
        list.performHapticFeedback(tickHaptic)
        lastHaptic = now
        return true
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
            retarget(next)
            return
        }
        if (!host.canZoom()) return
        val current = currentIndex
        if (current < 0) return
        val next = ladder.next(current, direction)
        if (next == current) return
        val started = if (state == REVEAL_PENDING || !animatorsEnabled) stepInstantly(next, x, y) else startSettle(current, next, x, y)
        if (started) announcePending = announcePending || announce
    }

    private fun stepInstantly(next: Int, x: Float, y: Float): Boolean {
        if (state != REVEAL_PENDING) {
            list.stopScroll()
            if (!pickAnchor(x, y)) return false
            anchorY = y
        }
        commitAt(next, (anchorY - anchorV * (list.rowWidth / ladder.steps[next])).roundToInt())
        return true
    }

    private fun startSettle(current: Int, next: Int, x: Float, y: Float): Boolean {
        list.stopScroll()
        if (!pickAnchor(x, y)) return false
        val other = current - (next - current)
        isDirectPair = abs(next - current) > 1
        val second = if (isDirectPair || other !in 0..ladder.lastIndex) -1 else other
        if (!overlay.beginPrepare(current, next, second, anchorIndex, anchorU, anchorV, y)) return false
        cancelTouches()
        anchorY = y
        target = next
        q = ladder.logSteps[current]
        third = -1
        shownLo = -1
        shownHi = -1
        if (isDirectPair) {
            pairLo = minOf(current, next)
            pairHi = maxOf(current, next)
        } else {
            pairIndex = (if (next > current) current else current - 1).coerceIn(0, ladder.lastIndex - 1)
        }
        overlay.bindVisible(current, q, anchorY)
        overlay.bindVisible(current, ladder.logSteps[next], anchorY)
        overlay.bindVisible(next, q, anchorY)
        overlay.bindVisible(next, ladder.logSteps[next], anchorY)
        list.suppressLayout(true)
        list.alpha = 0f
        state = SETTLING
        render()
        settleTo(next, q, 0f)
        return true
    }

    private fun retarget(next: Int) {
        val previous = target
        target = next
        val sigma = sigma(q)
        if (isDirectPair && next != pairLo && next != pairHi) {
            val t = (q - ladder.logSteps[pairLo]) / (ladder.logSteps[pairHi] - ladder.logSteps[pairLo])
            val dominant = if (t < 0.5f) pairLo else pairHi
            pairLo = minOf(dominant, next)
            pairHi = maxOf(dominant, next)
        }
        val ahead = when {
            isDirectPair -> next
            next > pairIndex + 1 -> pairIndex + 2
            next < pairIndex -> pairIndex - 1
            else -> next
        }
        overlay.ensureSlot(ahead, sigma)
        bindToward(ahead, next)
        bindToward(previous, next)
        render()
        animateTo(next)
    }

    private fun bindToward(index: Int, toward: Int) {
        val end = when {
            isDirectPair -> toward
            toward > index -> index + 1
            toward < index -> index - 1
            else -> index
        }
        overlay.bindVisible(index, q, anchorY)
        overlay.bindVisible(index, ladder.logSteps[end], anchorY)
    }

    private fun render() {
        val sigma = sigma(q)
        val lo: Int
        val hi: Int
        val t: Float
        if (isDirectPair) {
            lo = pairLo
            hi = pairHi
            t = (q - ladder.logSteps[lo]) / (ladder.logSteps[hi] - ladder.logSteps[lo])
        } else {
            if (sigma < pairIndex - PAIR_HYSTERESIS || sigma > pairIndex + 1 + PAIR_HYSTERESIS) {
                pairIndex = floor(sigma).toInt().coerceIn(0, ladder.lastIndex - 1)
            }
            lo = pairIndex
            hi = pairIndex + 1
            t = sigma - pairIndex
        }
        third = when {
            isDirectPair -> -1
            state == SETTLING && target > hi -> hi + 1
            state == SETTLING && target < lo -> lo - 1
            else -> speculativeThird(lo, hi, t)
        }
        val clamped = t.coerceIn(0f, 1f)
        lastT = clamped
        val cover = if (isDirectPair) overlay.coverRange / (ladder.logSteps[hi] - ladder.logSteps[lo]) else 1f
        val fade = if (cover > 0f && cover < 1f) (clamped / cover).coerceAtMost(1f) else clamped
        val alphaS: Float
        val alphaL: Float
        when (dissolveVariant) {
            1 -> {
                alphaS = ((fade - PAIR_HYSTERESIS) / (1f - 2f * PAIR_HYSTERESIS)).coerceIn(0f, 1f)
                alphaL = 1f - alphaS
            }
            2 -> {
                alphaS = smoothstep(0.3f, 0.7f, fade)
                alphaL = 1f - alphaS
            }
            3 -> {
                val angle = smoothstep(0.2f, 0.8f, fade) * HALF_PI
                alphaS = sin(angle)
                alphaL = cos(angle)
            }
            else -> {
                alphaS = smoothstep(0.15f, 0.85f, fade)
                alphaL = 1f - alphaS
            }
        }
        overlay.render(q, lo, hi, third, sigma, alphaS, alphaL, anchorY)
        if (lo != shownLo || hi != shownHi) {
            shownLo = lo
            shownHi = hi
            overlay.bindVisible(lo, q, anchorY)
            overlay.bindVisible(hi, q, anchorY)
        }
    }

    private fun speculativeThird(lo: Int, hi: Int, t: Float) = when {
        t > THIRD_HIGH && hi < ladder.lastIndex -> hi + 1
        t < THIRD_LOW && lo > 0 -> lo - 1
        third == hi + 1 || third == lo - 1 -> third
        t >= 0.5f && hi < ladder.lastIndex -> hi + 1
        lo > 0 -> lo - 1
        else -> -1
    }

    fun nextRowToSharpen(): CharRow? = if (state == SETTLING) overlay.nextRowToSharpen(target) else null

    fun appendReadout(out: StringBuilder) {
        out.append(STATE_NAMES[state]).append(' ').append(DISSOLVE_NAMES[dissolveVariant])
            .append("  t ").appendFixed(lastT, 2)
            .append("  vq ").appendFixed(lastVelocity, 2)
    }

    private fun sigma(q: Float): Float {
        val steps = ladder.logSteps
        var index = 0
        while (index < ladder.lastIndex - 1 && q > steps[index + 1]) index++
        return index + (q - steps[index]) / (steps[index + 1] - steps[index])
    }

    private fun onSpringUpdate(value: Float) {
        if (state != SETTLING) return
        q = if (bandSpring) band(value) else value
        render()
    }

    private fun onSpringEnd(canceled: Boolean) {
        if (!canceled && state == SETTLING) commit(target)
    }

    private fun commit(index: Int) {
        q = ladder.logSteps[index]
        render()
        commitAt(index, overlay.anchorRowTop(ladder.steps[index]))
    }

    private fun commitAt(index: Int, rowTop: Int) {
        val columns = ladder.steps[index]
        list.suppressLayout(false)
        host.commitColumns(columns, anchorIndex / columns, rowTop - list.paddingTop)
        awaitReveal()
    }

    private fun awaitReveal() {
        if (state == REVEAL_PENDING) return
        state = REVEAL_PENDING
        revealDeferred = false
        list.postOnAnimation(revealFallback)
    }

    fun finishNow(forceReveal: Boolean = false) {
        when (state) {
            ARMED -> disarm()
            PINCHING -> {
                target = sigma(q).roundToInt().coerceIn(0, ladder.lastIndex)
                swallowUntilUp = true
                commit(target)
            }
            SETTLING -> {
                spring.cancel()
                commit(target)
            }
        }
        if (forceReveal && state == REVEAL_PENDING) reveal()
    }

    fun reveal() {
        list.removeCallbacks(revealFallback)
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
        val position = (x - list.paddingLeft) / cell
        val column = floor(position).toInt().coerceIn(0, columns - 1)
        anchorIndex = (row * columns + column).coerceAtMost(host.totalChars - 1)
        anchorU = (position - column).coerceIn(0f, MAX_U)
        anchorV = if (child.height > 0) ((y - child.top) / child.height).coerceIn(0f, 1f) else 0f
        return true
    }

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
        var dissolveVariant = 0
        val DISSOLVE_NAMES = arrayOf("smooth", "linear", "tight", "power")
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
        private const val PAIR_HYSTERESIS = 0.1f
        private const val THIRD_LOW = 0.4f
        private const val THIRD_HIGH = 0.6f
        private const val TICK_HYSTERESIS = 0.05f
        private const val MAX_U = 0.999f
        private const val SAMPLES = 16
        private const val VELOCITY_WINDOW_MS = 80L
        private const val VELOCITY_STALE_MS = 50L
        private const val MAX_VELOCITY = 10f
        private const val MAX_PROJECTION_VELOCITY = 4f
        private const val PROJECTION_SECONDS = 0.15f
        private const val COMMIT_BIAS = 0.35f
        private const val BIAS_VELOCITY = 0.15f
        private const val BAND_SLOPE = 0.55f
        private const val MAX_STRETCH = 0.999f
        private val BAND = ln(1.12f)
        private const val HALF_PI = (PI / 2).toFloat()
        private val STATE_NAMES = arrayOf("idle", "armed", "pinching", "settling", "reveal")

        private fun stretch(overshoot: Float) = BAND * (1f - 1f / (overshoot * BAND_SLOPE / BAND + 1f))

        private fun unstretch(shown: Float) = BAND / BAND_SLOPE * (1f / (1f - (shown / BAND).coerceAtMost(MAX_STRETCH)) - 1f)

        private fun smoothstep(start: Float, end: Float, t: Float): Float {
            val x = ((t - start) / (end - start)).coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }
    }
}
