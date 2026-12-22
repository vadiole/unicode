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
    const val SEND = 4
    const val TARGETS = 5
    const val SLIDE_START = 2500f
    const val SPAN = 8
    const val SEND_AT = 6180f
    const val RISE = 320f
    const val PRESS = 120f
    const val TRAVEL_MIN = 200f
    const val TRAVEL_MAX = 360f
    val FIELD_TEXTS = arrayOf("", "→", "→≈")
    val CODE_POINTS = intArrayOf(0x2192, 0x2260, 0x2248)
    val ROW_1 = intArrayOf(0x2014, 0x2013, 0x2026, 0x00AB, 0x00BB, 0x2192, 0x201C, 0x201D)
    val ROW_2 = intArrayOf(0x00D7, 0x00B1, 0x2260, 0x2248, 0x00B0, 0x2022, 0x2713, 0x221E)
    private const val TYPED_AT = 750f
    private const val STAR_AT = 3900f
    private const val TEXT_OUT = 100f

    class Beat(val at: Float, val field: Int, val mark: Int, val ring: Boolean, val peek: Int, val starFilled: Boolean)

    val BEATS = arrayOf(
        Beat(0f, field = 0, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(600f, field = 0, mark = ARROW, ring = false, peek = NONE, starFilled = false),
        Beat(TYPED_AT, field = 1, mark = ARROW, ring = false, peek = NONE, starFilled = false),
        Beat(900f, field = 1, mark = NONE, ring = false, peek = NONE, starFilled = false),
        Beat(1400f, field = 1, mark = NOT_EQUAL, ring = false, peek = NONE, starFilled = false),
        Beat(2000f, field = 1, mark = NOT_EQUAL, ring = false, peek = NOT_EQUAL, starFilled = false),
        Beat(2700f, field = 1, mark = ALMOST_EQUAL, ring = false, peek = ALMOST_EQUAL, starFilled = false),
        Beat(3300f, field = 1, mark = ALMOST_EQUAL, ring = true, peek = ALMOST_EQUAL, starFilled = false),
        Beat(STAR_AT, field = 1, mark = ALMOST_EQUAL, ring = true, peek = ALMOST_EQUAL, starFilled = true),
        Beat(4800f, field = 1, mark = NONE, ring = false, peek = NONE, starFilled = true),
        Beat(5300f, field = 1, mark = ALMOST_EQUAL, ring = false, peek = NONE, starFilled = true),
        Beat(5450f, field = 2, mark = ALMOST_EQUAL, ring = false, peek = NONE, starFilled = true),
        Beat(5550f, field = 2, mark = NONE, ring = false, peek = NONE, starFilled = true),
        Beat(SEND_AT + TEXT_OUT, field = 0, mark = NONE, ring = false, peek = NONE, starFilled = true),
    )

    private val STOPS = intArrayOf(ARROW, NOT_EQUAL, ALMOST_EQUAL, STAR, ALMOST_EQUAL, SEND)
    private val ARRIVALS = floatArrayOf(480f, 1400f, 2700f, STAR_AT, 5300f, 6030f)
    private val PRESSES = floatArrayOf(600f, 900f, 1400f, 3300f, STAR_AT, 4050f, 5300f, 5550f, 6030f, SEND_AT)
    private const val DOT_IN = 480f
    private const val DOT_OUT = SEND_AT + 120f
    private const val DOT_FADE = 150f
    private const val LAST_FADE = 3300f
    private const val PEEK_IN = 2000f
    private const val PEEK_OUT = 4800f
    private const val STAR_IN = 150f
    private const val STAR_OUT = 120f
    private const val STAR_MIN_SCALE = 0.8f
    private const val POP = 250f
    private const val POP_SCALE = 0.15f
    private const val SEND_FILL_EMPTY = 0.4f
    private const val SEND_FILL_FADE = 120f
    private const val BUBBLE_IN = 0.4f
    private const val BLINK = 500L
    private const val TRAVEL_BASE = 280f
    private const val TRAVEL_REF_DP = 120f

    class Targets {
        val x = FloatArray(TARGETS)
        val y = FloatArray(TARGETS)
        var density = 1f
        var hasStar = true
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
        var sendFill = SEND_FILL_EMPTY
        var sendProgress = 0f
        var sendAlpha = 0f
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
        out.pressed = pressed(t, targets.hasStar)
        out.dotAlpha = dotAlpha(t, last)
        val star = when {
            !targets.hasStar || t < PEEK_IN -> 0f
            t < PEEK_IN + STAR_IN -> decelerate((t - PEEK_IN) / STAR_IN)
            t < PEEK_OUT -> 1f
            t < PEEK_OUT + STAR_OUT -> 1f - (t - PEEK_OUT) / STAR_OUT
            else -> 0f
        }
        out.starAlpha = star
        out.starScale = STAR_MIN_SCALE + (1f - STAR_MIN_SCALE) * star
        if (t >= STAR_AT && t < STAR_AT + POP) out.starScale *= 1f + POP_SCALE * sin(PI.toFloat() * (t - STAR_AT) / POP)
        out.fieldAlpha = if (t < SEND_AT || t >= SEND_AT + TEXT_OUT) 1f else 1f - (t - SEND_AT) / TEXT_OUT
        out.sendFill = SEND_FILL_EMPTY + (1f - SEND_FILL_EMPTY) * when {
            t < TYPED_AT -> 0f
            t < TYPED_AT + SEND_FILL_FADE -> (t - TYPED_AT) / SEND_FILL_FADE
            t < SEND_AT -> 1f
            t < SEND_AT + SEND_FILL_FADE -> 1f - (t - SEND_AT) / SEND_FILL_FADE
            else -> 0f
        }
        val rise = ((t - SEND_AT) / RISE).coerceIn(0f, 1f)
        out.sendProgress = travelCurve(rise)
        out.sendAlpha = (rise / BUBBLE_IN).coerceAtMost(1f)
        out.cursorOn = out.pressed > 0f || (t.toLong() / BLINK) % 2 == 0L
    }

    private fun dot(t: Float, targets: Targets, out: Frame) {
        var stop = STOPS[0]
        for (k in 1 until STOPS.size) {
            val arrival = ARRIVALS[k]
            val from = stop
            val to = STOPS[k]
            if (to == STAR && !targets.hasStar) continue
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

    private fun pressed(t: Float, hasStar: Boolean): Float {
        for (i in PRESSES.indices step 2) {
            val down = PRESSES[i]
            if (down == STAR_AT && !hasStar) continue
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
