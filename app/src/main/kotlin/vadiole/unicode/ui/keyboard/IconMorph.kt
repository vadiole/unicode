package vadiole.unicode.ui.keyboard

internal class IconMorph {
    var progress = 1f
    private var inFrom = 1f
    private var outFrom = 0f

    val inAlpha: Float
        get() = inFrom + (1f - inFrom) * ((progress - IN_START) / SPAN).coerceIn(0f, 1f)

    val outAlpha: Float
        get() = outFrom * (1f - (progress / SPAN).coerceIn(0f, 1f))

    fun retarget(toPrevious: Boolean): Swap {
        val incoming = inAlpha
        val outgoing = outAlpha
        progress = 0f
        return when {
            toPrevious -> {
                inFrom = outgoing
                outFrom = incoming
                Swap.REVERSE
            }

            incoming >= outgoing -> {
                inFrom = 0f
                outFrom = incoming
                Swap.PUSH
            }

            else -> {
                inFrom = 0f
                outFrom = outgoing
                Swap.REPLACE
            }
        }
    }

    fun snap() {
        progress = 1f
        inFrom = 1f
        outFrom = 0f
    }

    enum class Swap { REVERSE, PUSH, REPLACE }

    companion object {
        private const val SPAN = 0.6f
        private const val IN_START = 1f - SPAN
        private const val MIN_SCALE = 0.8f

        fun scale(alpha: Float): Float = MIN_SCALE + (1f - MIN_SCALE) * alpha
    }
}
