package vadiole.unicode.ui.settings

import vadiole.unicode.ui.keyboard.KeyboardLessons

object LessonOrder {
    private val ORDER = listOf(
        KeyboardLessons.HOLD,
        KeyboardLessons.SLIDE,
        KeyboardLessons.STAR,
        KeyboardLessons.STYLES,
        KeyboardLessons.ROLL,
        KeyboardLessons.SPACE,
    )
    private val TALKBACK = listOf(KeyboardLessons.STAR, KeyboardLessons.STYLES)

    fun upNext(isDone: (Int) -> Boolean, talkBack: Boolean, skipped: Int = 0, limit: Int = 2): List<Int> =
        (if (talkBack) TALKBACK else ORDER).filterNot { isDone(it) || skipped and it != 0 }.take(limit)
}
