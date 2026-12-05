package vadiole.unicode.ui.settings

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal object PreviewScript {
    const val DURATION = 7200L
    const val STILL_T = 3450f
    const val NONE = -1
    const val ARROW = 0
    const val NOT_EQUAL = 1
    const val ALMOST_EQUAL = 2
    const val STAR = 3
    const val TARGETS = 4
    const val SLIDE_START = 2500f
    const val MIN_SPAN = 7
    const val MAX_SPAN = 12
    const val PRESS = 120f
    const val TRAVEL_MIN = 200f
    const val TRAVEL_MAX = 360f
    val FIELD_TEXTS = arrayOf("", "→", "→≈")
    val CODE_POINTS = intArrayOf(0x2192, 0x2260, 0x2248)
    val ROW_1 = intArrayOf(0x2014, 0x2013, 0x2026, 0x00AB, 0x00BB, 0x201C, 0x201D, 0x2192, 0x2190, 0x2018, 0x2019, 0x2191)
    val ROW_2 = intArrayOf(0x00D7, 0x00B1, 0x2260, 0x2248, 0x00B0, 0x2022, 0x2713, 0x2605, 0x221E, 0x00F7, 0x2264, 0x2265)
    private val KEPT = intArrayOf(0x2192, 0x2260, 0x2248, 0x2605)

    class Beat(val at: Float, val field: Int, val mark: Int, val ring: Boolean, val peek: Int, val starFilled: Boolean)

    val BEATS = arrayOf(
        Beat(0f, field = 0, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(600f, field = 0, mark = ARROW, ring = false, peek = NONE, starFilled = false),
        Beat(750f, field = 1, mark = ARROW, ring = false, peek = NONE, starFilled = false),
        Beat(900f, field = 1, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(1400f, field = 1, mark = NOT_EQUAL, ring = false, peek = NONE, starFilled = false),
        Beat(2000f, field = 1, mark = NOT_EQUAL, ring = false, peek = NOT_EQUAL, starFilled = false),
        Beat(2700f, field = 1, mark = ALMOST_EQUAL, ring = false, peek = ALMOST_EQUAL, starFilled = false),
        Beat(3300f, field = 1, mark = ALMOST_EQUAL, ring = true, peek = ALMOST_EQUAL, starFilled = false),
        Beat(3900f, field = 1, mark = ALMOST_EQUAL, ring = true, peek = ALMOST_EQUAL, starFilled = true),
        Beat(4800f, field = 1, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(5300f, field = 1, mark = ALMOST_EQUAL, ring = false, peek = NONE, starFilled = false),
        Beat(5450f, field = 2, mark = ALMOST_EQUAL, ring = false, peek = NONE, starFilled = false),
        Beat(5550f, field = 2, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(6650f, field = 0, mark = NONE, ring = false, peek = NONE, starFilled = false),
    )

    private val STOPS = intArrayOf(ARROW, NOT_EQUAL, ALMOST_EQUAL, STAR, ALMOST_EQUAL)
    private val ARRIVALS = floatArrayOf(480f, 1400f, 2700f, 3900f, 5300f)
    private val PRESSES = floatArrayOf(600f, 900f, 1400f, 3300f, 3900f, 4050f, 5300f, 5550f)
    private const val DOT_IN = 480f
    private const val DOT_OUT = 5670f
    private const val DOT_FADE = 150f
    private const val LAST_FADE = 3300f
    private const val PEEK_IN = 2000f
    private const val PEEK_OUT = 4800f
    private const val STAR_IN = 150f
    private const val STAR_OUT = 120f
    private const val STAR_MIN_SCALE = 0.8f
    private const val POP_AT = 3900f
    private const val POP = 250f
    private const val POP_SCALE = 0.15f
    private const val FIELD_FADE_START = 6400f
    private const val FIELD_FADE_END = 6650f
    private const val BLINK = 500L
    private const val TRAVEL_BASE = 280f
    private const val TRAVEL_REF_DP = 120f

    class Targets {
        val x = FloatArray(TARGETS)
        val y = FloatArray(TARGETS)
        var density = 1f
    }

    class Frame {
        var beat = 0
        var dotX = 0f
        var dotY = 0f
        var dotAlpha = 0f
        var pressed = 0f
        var starAlpha = 0f
        var starScale = 1f
        var fieldAlpha = 1f
        var cursorOn = true
    }

    fun span(widthPx: Int, cellPx: Int): Int = (widthPx / cellPx.coerceAtLeast(1)).coerceIn(MIN_SPAN, MAX_SPAN)

    fun fit(row: IntArray, span: Int): IntArray {
        val keep = BooleanArray(row.size) { true }
        var drop = row.size - span
        for (index in row.indices.reversed()) {
            if (drop <= 0) break
            if (row[index] !in KEPT) {
                keep[index] = false
                drop--
            }
        }
        val fitted = IntArray(keep.count { it })
        var next = 0
        for (index in row.indices) if (keep[index]) fitted[next++] = row[index]
        return fitted
    }

    fun travel(distancePx: Float, density: Float): Float =
        (TRAVEL_BASE * sqrt(distancePx / density / TRAVEL_REF_DP)).coerceIn(TRAVEL_MIN, TRAVEL_MAX)

    fun beatAt(t: Float): Int {
        var beat = 0
        while (beat + 1 < BEATS.size && t >= BEATS[beat + 1].at) beat++
        return beat
    }

    fun frame(t: Float, last: Boolean, targets: Targets, out: Frame) {
        out.beat = beatAt(t)
        dot(t, targets, out)
        out.pressed = pressed(t)
        out.dotAlpha = dotAlpha(t, last)
        val star = when {
            t < PEEK_IN -> 0f
            t < PEEK_IN + STAR_IN -> decelerate((t - PEEK_IN) / STAR_IN)
            t < PEEK_OUT -> 1f
            t < PEEK_OUT + STAR_OUT -> 1f - (t - PEEK_OUT) / STAR_OUT
            else -> 0f
        }
        out.starAlpha = star
        out.starScale = STAR_MIN_SCALE + (1f - STAR_MIN_SCALE) * star
        if (t >= POP_AT && t < POP_AT + POP) out.starScale *= 1f + POP_SCALE * sin(PI.toFloat() * (t - POP_AT) / POP)
        out.fieldAlpha = when {
            t < FIELD_FADE_START || t >= FIELD_FADE_END -> 1f
            else -> 1f - (t - FIELD_FADE_START) / (FIELD_FADE_END - FIELD_FADE_START)
        }
        out.cursorOn = out.pressed > 0f || (t.toLong() / BLINK) % 2 == 0L
    }

    private fun dot(t: Float, targets: Targets, out: Frame) {
        var stop = STOPS[0]
        for (k in 1 until STOPS.size) {
            val arrival = ARRIVALS[k]
            val from = STOPS[k - 1]
            val to = STOPS[k]
            val duration = if (to == ALMOST_EQUAL && from == NOT_EQUAL) {
                arrival - SLIDE_START
            } else {
                travel(hypot(targets.x[to] - targets.x[from], targets.y[to] - targets.y[from]), targets.density)
            }
            if (t >= arrival) {
                stop = to
                continue
            }
            val start = arrival - duration
            if (t <= start) break
            val p = travelCurve((t - start) / duration)
            out.dotX = targets.x[from] + (targets.x[to] - targets.x[from]) * p
            out.dotY = targets.y[from] + (targets.y[to] - targets.y[from]) * p
            return
        }
        out.dotX = targets.x[stop]
        out.dotY = targets.y[stop]
    }

    private fun pressed(t: Float): Float {
        for (i in PRESSES.indices step 2) {
            val down = PRESSES[i]
            val up = PRESSES[i + 1]
            when {
                t < down -> return 0f
                t < down + PRESS -> return decelerate((t - down) / PRESS)
                t < up -> return 1f
                t < up + PRESS -> return 1f - decelerate((t - up) / PRESS)
            }
        }
        return 0f
    }

    private fun dotAlpha(t: Float, last: Boolean): Float = when {
        t < DOT_IN -> 0f
        t < DOT_IN + PRESS -> decelerate((t - DOT_IN) / PRESS)
        last && t >= LAST_FADE -> 1f - ((t - LAST_FADE) / DOT_FADE).coerceIn(0f, 1f)
        t < DOT_OUT -> 1f
        t < DOT_OUT + DOT_FADE -> 1f - (t - DOT_OUT) / DOT_FADE
        else -> 0f
    }

    fun decelerate(x: Float): Float = 1f - (1f - x) * (1f - x)

    private fun travelCurve(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
}
