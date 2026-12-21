package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLessonsTest {
    private val saved = ArrayList<Int>()
    private val heard = ArrayList<Int>()

    private fun lessons(initial: Int = 0) = KeyboardLessons(initial) { saved.add(it) }.apply { addListener { heard.add(it) } }

    @Test
    fun doneSavesAndNotifiesOnce() {
        val lessons = lessons()
        lessons.done(KeyboardLessons.HOLD)
        lessons.done(KeyboardLessons.HOLD)
        assertEquals(listOf(KeyboardLessons.HOLD), saved)
        assertEquals(listOf(KeyboardLessons.HOLD), heard)
    }

    @Test
    fun bitsAreIndependent() {
        val lessons = lessons()
        lessons.done(KeyboardLessons.SPACE)
        lessons.done(KeyboardLessons.STAR)
        assertTrue(lessons.isDone(KeyboardLessons.SPACE))
        assertTrue(lessons.isDone(KeyboardLessons.STAR))
        for (lesson in listOf(KeyboardLessons.HOLD, KeyboardLessons.SLIDE, KeyboardLessons.STYLES, KeyboardLessons.ROLL)) {
            assertFalse(lessons.isDone(lesson))
        }
        assertEquals(listOf(KeyboardLessons.SPACE, KeyboardLessons.SPACE or KeyboardLessons.STAR), saved)
    }

    @Test
    fun savedLessonsStayDoneWithoutWriting() {
        val lessons = lessons(KeyboardLessons.STYLES or KeyboardLessons.ROLL)
        lessons.done(KeyboardLessons.STYLES)
        assertTrue(lessons.isDone(KeyboardLessons.ROLL))
        assertTrue(saved.isEmpty())
        assertTrue(heard.isEmpty())
    }

    @Test
    fun removedListenerHearsNothing() {
        val lessons = KeyboardLessons(0) { saved.add(it) }
        val listener = KeyboardLessons.Listener { heard.add(it) }
        lessons.addListener(listener)
        lessons.addListener(listener)
        lessons.done(KeyboardLessons.HOLD)
        lessons.removeListener(listener)
        lessons.done(KeyboardLessons.SLIDE)
        assertEquals(listOf(KeyboardLessons.HOLD), heard)
        assertEquals(2, saved.size)
    }
}
