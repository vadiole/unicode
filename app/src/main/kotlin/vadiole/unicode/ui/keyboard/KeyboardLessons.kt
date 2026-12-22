package vadiole.unicode.ui.keyboard

class KeyboardLessons(initial: Int, private val save: (Int) -> Unit) {
    fun interface Listener {
        fun onLessonDone(lesson: Int)
    }

    private val listeners = ArrayList<Listener>()

    private var bits = initial

    fun isDone(lesson: Int): Boolean = bits and lesson != 0

    fun done(lesson: Int) {
        if (isDone(lesson)) return
        bits = bits or lesson
        save(bits)
        for (listener in listeners.toTypedArray()) listener.onLessonDone(lesson)
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    companion object {
        const val HOLD = 1
        const val SLIDE = 1 shl 1
        const val STAR = 1 shl 2
        const val SPACE = 1 shl 3
        const val STYLES = 1 shl 4
        const val ROLL = 1 shl 5
    }
}
