package vadiole.unicode.data

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Process
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object Threads {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerCount = maxOf(2, Runtime.getRuntime().availableProcessors())
    val main = Executor { task -> Message.obtain(mainHandler, task).apply { isAsynchronous = true }.sendToTarget() }
    val storage: Executor = Executors.newSingleThreadExecutor()
    val workers: Executor = ThreadPoolExecutor(workerCount, workerCount, 60, TimeUnit.SECONDS, LinkedBlockingQueue()).apply {
        allowCoreThreadTimeOut(true)
    }
    val revalidation: Executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "revalidate")
    }
}

class Tasks(private val main: Executor = Threads.main, private val onError: (Throwable) -> Unit = { throw it }) {
    @Volatile
    private var generation = 0

    fun <T> start(executor: Executor, work: () -> T, onResult: (T) -> Unit): Task {
        val task = Task()
        executor.execute {
            if (!task.isActive) return@execute
            val result = runCatching(work)
            main.execute { finish(task, result, onResult) }
        }
        return task
    }

    fun cancelAll() {
        generation++
    }

    private fun <T> finish(task: Task, result: Result<T>, onResult: (T) -> Unit) {
        if (!task.isActive && result.isSuccess) return
        task.cancel()
        try {
            onResult(result.getOrThrow())
        } catch (e: Throwable) {
            onError(e)
        }
    }

    inner class Task {
        private val startedIn = generation
        @Volatile
        private var isFinished = false
        val isActive: Boolean
            get() = !isFinished && startedIn == generation

        fun cancel() {
            isFinished = true
        }
    }
}
