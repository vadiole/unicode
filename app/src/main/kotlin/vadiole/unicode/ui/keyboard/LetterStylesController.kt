package vadiole.unicode.ui.keyboard

class LetterStylesController(private val output: Output, private val doubleTapTimeout: Long) {

    interface Output {
        fun compose(text: String): Boolean
        fun finish()
        fun commit(text: String): Boolean
        fun deleteBefore()
        fun enter()
        fun capsMode(): Boolean
        fun beginBatch()
        fun endBatch()
        fun now(): Long
    }

    interface Listener {
        fun onRunChanged()
        fun onShiftChanged()
    }

    enum class Shift { OFF, ONCE, LOCKED }

    var listener: Listener? = null
    var style = LetterStyle.DEFAULT
        private set
    var map: IntArray = style.base.copyOf()
        private set
    var shift = Shift.OFF
        private set
    var isShiftHeld = false
        private set
    val showsCapitals: Boolean
        get() = style.hasCase && (isShiftHeld || shift != Shift.OFF)
    val showsShiftOn: Boolean
        get() = style.hasCase && (isShiftHeld || shift == Shift.ONCE)

    private var lastShiftDown = NONE
    private var lastDownArmsLock = false
    private var stateBeforeDown = Shift.OFF
    private var typedDuringHold = 0
    private val captured = ByteArray(LetterStyles.SIZE)

    fun startSession() {
        lastShiftDown = NONE
        setShift(Shift.OFF)
    }

    fun setStyle(style: LetterStyle, map: IntArray) {
        this.style = style
        this.map = map
        if (!style.hasCase) setShift(Shift.OFF)
    }

    fun open() {
        lastShiftDown = NONE
        if (shift == Shift.ONCE) setShift(Shift.OFF)
        autoCaps()
    }

    fun commitText(text: String): Boolean = output.commit(text)

    fun deleteBefore() = output.deleteBefore()

    fun enter() = output.enter()

    fun keyDown(char: Char) {
        lastShiftDown = NONE
        if (!isLetter(char)) return
        val shifted = showsCapitals
        var flags = if (shifted) SHIFTED else 0
        if (shifted && isShiftHeld) {
            flags = flags or HELD
            typedDuringHold++
        }
        captured[char.code] = flags.toByte()
    }

    fun key(char: Char) {
        type(char, if (isLetter(char)) captured[char.code].toInt() else 0)
    }

    fun keyAccessibility(char: Char) {
        lastShiftDown = NONE
        type(char, if (isLetter(char) && style.hasCase && shift != Shift.OFF) SHIFTED else 0)
    }

    fun space() {
        output.commit(LetterStyles.render(' ', map))
        autoCaps()
    }

    fun delete() = output.deleteBefore()

    fun enterKey() {
        output.enter()
        autoCaps()
    }

    fun shiftDown() {
        val now = output.now()
        val last = lastShiftDown
        val isDoubleTap = last != NONE && now - last <= doubleTapTimeout && lastDownArmsLock
        stateBeforeDown = shift
        val next = when {
            isDoubleTap -> Shift.LOCKED
            shift == Shift.OFF -> Shift.ONCE
            else -> Shift.OFF
        }
        lastDownArmsLock = !isDoubleTap && shift != Shift.LOCKED
        lastShiftDown = now
        isShiftHeld = true
        typedDuringHold = 0
        shift = next
        listener?.onShiftChanged()
    }

    fun shiftUp() {
        if (!isShiftHeld) return
        isShiftHeld = false
        if (style.hasCase && typedDuringHold > 0) shift = if (stateBeforeDown == Shift.LOCKED) Shift.LOCKED else Shift.OFF
        typedDuringHold = 0
        listener?.onShiftChanged()
    }

    fun shiftAccessibilityClick() {
        lastShiftDown = NONE
        setShift(if (shift == Shift.OFF) Shift.ONCE else Shift.OFF)
    }

    fun lockShift() {
        lastShiftDown = NONE
        setShift(Shift.LOCKED)
    }

    private fun type(char: Char, flags: Int) {
        val shifted = flags and SHIFTED != 0
        val source = if (shifted) char.uppercaseChar() else char
        output.commit(LetterStyles.render(source, map))
        if (shifted && flags and HELD == 0 && shift == Shift.ONCE) setShift(Shift.OFF)
    }

    private fun autoCaps() {
        if (!style.hasCase || shift != Shift.OFF) return
        if (output.capsMode()) setShift(Shift.ONCE)
    }

    private fun setShift(value: Shift) {
        if (!style.hasCase && value != Shift.OFF) return
        if (shift == value) return
        shift = value
        listener?.onShiftChanged()
    }

    private fun isLetter(char: Char) = char in 'a'..'z' || char in 'A'..'Z'

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val SHIFTED = 1
        const val HELD = 2
    }
}
