package vadiole.unicode.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueueTest {
    private val queue = SearchQueue()
    private val app = queue.session()
    private val keyboard = queue.session()
    private val ignore: (SearchResults) -> Unit = {}

    @Test
    fun `each session keeps its own pending query`() {
        queue.submit(app, "arrow", 64, ignore)
        queue.submit(keyboard, "star", 64, ignore)

        assertEquals("star", queue.take()?.query)
        assertEquals("arrow", queue.take()?.query)
        assertNull(queue.take())
    }

    @Test
    fun `a newer query replaces the session's pending one`() {
        val old = queue.submit(app, "ar", 64, ignore)
        queue.submit(keyboard, "star", 64, ignore)
        queue.submit(app, "arrow", 64, ignore)

        assertFalse(queue.isCurrent(old))
        assertEquals("arrow", queue.take()?.query)
        assertEquals("star", queue.take()?.query)
        assertFalse(queue.hasPending)
    }

    @Test
    fun `another session's search does not drop a page load in flight`() {
        queue.submit(app, "arrow", 64, ignore)
        queue.take()
        val page = queue.submit(app, "arrow", 0, ignore)
        val taken = queue.take()

        queue.submit(keyboard, "s", 64, ignore)

        assertSame(page, taken)
        assertTrue(queue.isCurrent(page))
    }

    @Test
    fun `a keystroke runs before the other session's queued page load`() {
        val page = queue.submit(app, "arrow", 0, ignore)
        val keystroke = queue.submit(keyboard, "s", 64, ignore)

        assertSame(keystroke, queue.take())
        assertSame(page, queue.take())
        assertTrue(queue.isCurrent(page))
    }

    @Test
    fun `cancel affects only its own session`() {
        val appRequest = queue.submit(app, "arrow", 64, ignore)
        val keyboardRequest = queue.submit(keyboard, "star", 64, ignore)

        queue.cancel(keyboard)

        assertFalse(queue.isCurrent(keyboardRequest))
        assertTrue(queue.isCurrent(appRequest))
        assertSame(appRequest, queue.take())
        assertNull(queue.take())
    }

    @Test
    fun `a new index reruns every active query once`() {
        val appRequest = queue.submit(app, "arrow", 0, ignore)
        val keyboardRequest = queue.submit(keyboard, "star", 64, ignore)
        val other = queue.session()
        queue.submit(other, "heart", 64, ignore)
        queue.cancel(other)
        queue.take()

        queue.requeueActive()

        assertSame(keyboardRequest, queue.take())
        assertSame(appRequest, queue.take())
        assertNull(queue.take())
        assertTrue(queue.isCurrent(appRequest))
        assertTrue(queue.isCurrent(keyboardRequest))
    }

    @Test
    fun `a session can search again after cancel`() {
        queue.submit(app, "arrow", 64, ignore)
        queue.cancel(app)
        val next = queue.submit(app, "star", 64, ignore)

        assertTrue(queue.isCurrent(next))
        assertSame(next, queue.take())
    }
}
