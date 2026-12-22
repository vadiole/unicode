package vadiole.unicode.data

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TasksTest {
    private class Lane : Executor {
        private val queue = ArrayDeque<Runnable>()
        val size: Int
            get() = queue.size

        override fun execute(command: Runnable) {
            queue.add(command)
        }

        fun run() = repeat(queue.size) { queue.remove().run() }
    }

    private val lane = Lane()
    private val main = Lane()
    private val log = ArrayList<String>()
    private val errors = ArrayList<Throwable>()
    private val failure = IllegalStateException("failed")
    private val tasks = Tasks(main) { errors += it }

    @Test
    fun `a result arrives only through main`() {
        tasks.start(lane, { log += "work"; 1 }) { log += "result $it" }
        assertEquals(emptyList<String>(), log)

        lane.run()
        assertEquals(listOf("work"), log)

        main.run()
        assertEquals(listOf("work", "result 1"), log)
    }

    @Test
    fun `a task cancelled before its work never runs`() {
        val task = tasks.start(lane, { log += "work" }) { log += "result" }
        task.cancel()
        lane.run()

        assertEquals(0, main.size)
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `a task cancelled after its work delivers nothing`() {
        val task = tasks.start(lane, { log += "work" }) { log += "result" }
        lane.run()
        task.cancel()
        main.run()

        assertEquals(listOf("work"), log)
        assertEquals(emptyList<Throwable>(), errors)
    }

    @Test
    fun `cancelAll drops queued and undelivered tasks and accepts new ones`() {
        tasks.start(lane, { log += "first" }) { log += "first result" }
        lane.run()
        tasks.start(lane, { log += "second" }) { log += "second result" }
        tasks.cancelAll()
        tasks.start(lane, { log += "third" }) { log += "third result" }
        lane.run()
        main.run()

        assertEquals(listOf("first", "third", "third result"), log)
    }

    @Test
    fun `a work failure reaches onError on main`() {
        tasks.start<Unit>(lane, { throw failure }) { log += "result" }
        lane.run()
        assertEquals(emptyList<Throwable>(), errors)

        main.run()
        assertEquals(listOf<Throwable>(failure), errors)
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `a work failure reaches onError after cancel`() {
        val cancelled = tasks.start<Unit>(lane, { throw failure }) { log += "result" }
        tasks.start<Unit>(lane, { throw failure }) { log += "result" }
        lane.run()
        cancelled.cancel()
        tasks.cancelAll()
        main.run()

        assertEquals(listOf<Throwable>(failure, failure), errors)
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `a callback failure reaches onError once`() {
        tasks.start(lane, { 1 }) { throw failure }
        lane.run()
        main.run()

        assertEquals(listOf<Throwable>(failure), errors)
    }

    @Test
    fun `the default onError rethrows the same throwable on main`() {
        val tasks = Tasks(main)
        tasks.start<Unit>(lane, { throw failure }) { log += "result" }
        lane.run()

        assertSame(failure, assertThrows(IllegalStateException::class.java) { main.run() })
    }

    @Test
    fun `a task is active until its callback starts`() {
        var task: Tasks.Task? = null
        var wasActiveInCallback = true
        task = tasks.start(lane, { 1 }) { wasActiveInCallback = task!!.isActive }
        assertTrue(task.isActive)

        lane.run()
        assertTrue(task.isActive)

        main.run()
        assertFalse(wasActiveInCallback)
        assertFalse(task.isActive)
    }

    @Test
    fun `a failed task is not active`() {
        val task = tasks.start<Unit>(lane, { throw failure }) { log += "result" }
        lane.run()
        main.run()

        assertFalse(task.isActive)
    }

    @Test
    fun `a callback can start the next stage`() {
        tasks.start(lane, { 1 }) { first ->
            tasks.start(lane, { first + 1 }) { log += "result $it" }
        }
        lane.run()
        main.run()
        lane.run()
        main.run()

        assertEquals(listOf("result 2"), log)
    }

    @Test
    fun `a bare task is active until cancelAll`() {
        val token = tasks.Task()
        assertTrue(token.isActive)

        tasks.cancelAll()
        assertFalse(token.isActive)
        assertTrue(tasks.Task().isActive)
    }
}
