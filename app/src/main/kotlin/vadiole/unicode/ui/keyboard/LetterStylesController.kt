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

    private val runText = StringBuilder(MAX_RUN + 1)
    val run: CharSequence
        get() = runText

    val selectionStart: Int
        get() = if (cursor == UNKNOWN) minOf(reportedStart, reportedEnd) else selStart
    val selectionEnd: Int
        get() = if (cursor == UNKNOWN) maxOf(reportedStart, reportedEnd) else cursor

    private var lastShiftDown = NONE
    private var lastDownArmsLock = false
    private var stateBeforeDown = Shift.OFF
    private var typedDuringHold = 0
    private val captured = ByteArray(LetterStyles.SIZE)

    private var selStart = UNKNOWN
    private var cursor = UNKNOWN
    private var reportedStart = UNKNOWN
    private var reportedEnd = UNKNOWN
    private var wordStart = UNKNOWN
    private var isComposed = false
    private var isTracked = false
    private val pendingPositions = IntArray(RING)
    private val pendingKinds = ByteArray(RING)
    private var pendingHead = 0
    private var pendingSize = 0
    private var canCompose = false
    private var isDirect = false
    private var sawUpdate = false
    private var isEdited = false
    private var foreignStart = UNKNOWN
    private var foreignEnd = UNKNOWN
    private var spaceAt = NONE

    fun startSession(initialSelStart: Int, initialSelEnd: Int, restarting: Boolean) {
        clearRun()
        clearPending()
        adopt(initialSelStart, initialSelEnd)
        reportedStart = initialSelStart
        reportedEnd = initialSelEnd
        canCompose = false
        isDirect = false
        sawUpdate = false
        isEdited = false
        foreignStart = UNKNOWN
        foreignEnd = UNKNOWN
        if (!restarting) {
            lastShiftDown = NONE
            setShift(Shift.OFF)
        }
    }

    fun clearRun() {
        spaceAt = NONE
        if (runText.isEmpty()) return
        clearRunState()
        listener?.onRunChanged()
    }

    fun finishRun() {
        spaceAt = NONE
        if (runText.isEmpty()) return
        output.finish()
        clearRunState()
        listener?.onRunChanged()
    }

    fun setStyle(style: LetterStyle, map: IntArray) {
        this.style = style
        this.map = map
        if (!style.hasCase) setShift(Shift.OFF)
    }

    fun chooseStyle(style: LetterStyle, map: IntArray) {
        spaceAt = NONE
        setStyle(style, map)
        if (runText.isEmpty()) return
        if (runText[runText.length - 1] == ' ') {
            finishRun()
        } else if (!sendRun()) {
            listener?.onRunChanged()
        }
    }

    fun open() {
        lastShiftDown = NONE
        spaceAt = NONE
        if (shift == Shift.ONCE) setShift(Shift.OFF)
        autoCaps()
    }

    fun commitText(text: String): Boolean {
        val batch = beginEdit(runText.isNotEmpty())
        finishRun()
        val isCommitted = commitTracked(text)
        if (batch) output.endBatch()
        return isCommitted
    }

    fun deleteBefore() {
        val batch = beginEdit(runText.isNotEmpty())
        finishRun()
        deleteTracked()
        if (batch) output.endBatch()
    }

    fun enter() {
        val batch = beginEdit(runText.isNotEmpty())
        finishRun()
        output.enter()
        appendAny()
        if (batch) output.endBatch()
    }

    fun keyDown(char: Char) {
        lastShiftDown = NONE
        if (char != ' ') spaceAt = NONE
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

    fun heldCodePoint(char: Char): Int {
        val shifted = isLetter(char) && captured[char.code].toInt() and SHIFTED != 0
        return LetterStyles.codePoint(if (shifted) char.uppercaseChar() else char, map)
    }

    fun accessibilityCodePoint(char: Char): Int {
        val shifted = isLetter(char) && style.hasCase && shift != Shift.OFF
        return LetterStyles.codePoint(if (shifted) char.uppercaseChar() else char, map)
    }

    fun space() {
        val now = output.now()
        val length = runText.length
        when {
            isDirect || length == 0 -> {
                spaceAt = NONE
                val batch = beginEdit(false)
                commitTracked(LetterStyles.render(' ', map))
                if (batch) output.endBatch()
            }

            spaceAt != NONE && now - spaceAt <= DOUBLE_SPACE_TIMEOUT && length in 2 until MAX_RUN &&
                runText[length - 1] == ' ' && runText[length - 2].isLetterOrDigit() -> {
                spaceAt = NONE
                runText.setLength(length - 1)
                runText.append(". ")
                sendRun()
                listener?.onRunChanged()
            }

            length >= MAX_RUN -> {
                spaceAt = NONE
                output.beginBatch()
                finishRun()
                commitTracked(LetterStyles.render(' ', map))
                output.endBatch()
            }

            else -> {
                runText.append(' ')
                spaceAt = if (sendRun()) now else NONE
                listener?.onRunChanged()
            }
        }
        autoCaps()
    }

    fun delete() {
        spaceAt = NONE
        val length = runText.length
        if (length == 0) {
            deleteBefore()
            return
        }
        runText.setLength(length - 1)
        if (runText.isNotEmpty()) {
            sendRun()
        } else {
            output.beginBatch()
            endRunWithEmptyCompose()
            output.endBatch()
        }
        listener?.onRunChanged()
    }

    fun enterKey() {
        spaceAt = NONE
        enter()
        autoCaps()
    }

    fun shiftDown() {
        spaceAt = NONE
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
        spaceAt = NONE
        setShift(if (shift == Shift.OFF) Shift.ONCE else Shift.OFF)
    }

    fun lockShift() {
        lastShiftDown = NONE
        spaceAt = NONE
        setShift(Shift.LOCKED)
    }

    fun updateSelection(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        sawUpdate = true
        reportedStart = newSelStart
        reportedEnd = newSelEnd
        val wasEmpty = runText.isEmpty()
        val isClaimed = decide(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        when {
            candidatesStart == UNKNOWN -> {
                foreignStart = UNKNOWN
                foreignEnd = UNKNOWN
            }

            !isClaimed && wasEmpty && (candidatesStart != foreignStart || candidatesEnd != foreignEnd) -> {
                foreignStart = candidatesStart
                foreignEnd = candidatesEnd
                output.finish()
            }
        }
    }

    private fun decide(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int): Boolean {
        if (newSelStart != newSelEnd) {
            outside(newSelStart, newSelEnd)
            return false
        }
        if (candidatesStart != UNKNOWN && newSelEnd != candidatesEnd) {
            outside(newSelStart, newSelEnd)
            return false
        }
        if (candidatesStart != UNKNOWN) canCompose = true
        if (runText.isNotEmpty() && candidatesStart != UNKNOWN && (wordStart == UNKNOWN || wordStart == candidatesStart)) {
            if (wordStart == UNKNOWN) {
                wordStart = candidatesStart
                selStart = wordStart + renderedLength()
                cursor = selStart
            }
            val match = findExact(newSelEnd)
            if (match >= 0) {
                dropPending(match + 1)
            } else if (isTracked) {
                outside(newSelStart, newSelEnd)
                return true
            }
            while (pendingSize > 0 && kindAt(0) == ANY) dropPending(1)
            return true
        }
        val match = findExact(newSelEnd)
        if (match >= 0) {
            val kind = kindAt(match)
            dropPending(match + 1)
            if (kind == COMPOSE && runText.isNotEmpty() && candidatesStart == UNKNOWN && !canCompose) enterDirect()
            return true
        }
        when {
            pendingSize > 0 && kindAt(0) == ANY -> {
                dropPending(1)
                if (!hasExact()) adopt(newSelStart, newSelEnd)
            }

            pendingSize == 0 && cursor == UNKNOWN -> adopt(newSelStart, newSelEnd)
            pendingSize == 0 && newSelEnd == cursor -> Unit
            else -> outside(newSelStart, newSelEnd)
        }
        return false
    }

    private fun outside(newSelStart: Int, newSelEnd: Int) {
        adopt(newSelStart, newSelEnd)
        clearPending()
        spaceAt = NONE
        if (runText.isEmpty()) return
        output.finish()
        clearRunState()
        listener?.onRunChanged()
        autoCaps()
    }

    private fun enterDirect() {
        isDirect = true
        output.finish()
        clearRunState()
        listener?.onRunChanged()
    }

    private fun type(char: Char, flags: Int) {
        val shifted = flags and SHIFTED != 0
        val source = if (shifted) char.uppercaseChar() else char
        insert(source)
        if (shifted && flags and HELD == 0 && shift == Shift.ONCE) setShift(Shift.OFF)
    }

    private fun insert(source: Char) {
        spaceAt = NONE
        val isUndecided = cursor == UNKNOWN && !canCompose
        if (isDirect || (runText.isEmpty() && isUndecided)) {
            val batch = beginEdit(false)
            commitTracked(LetterStyles.render(source, map))
            if (batch) output.endBatch()
            return
        }
        val isFull = runText.length >= MAX_RUN
        val batch = beginEdit(isFull)
        if (isFull) finishRun()
        runText.append(source)
        sendRun()
        if (batch) output.endBatch()
        listener?.onRunChanged()
    }

    private fun beginEdit(needsBatch: Boolean): Boolean {
        val needsFinish = !isEdited && !sawUpdate
        isEdited = true
        val batch = needsBatch || needsFinish
        if (batch) output.beginBatch()
        if (needsFinish) output.finish()
        return batch
    }

    private fun sendRun(): Boolean {
        val rendered = LetterStyles.render(runText, map)
        if (!output.compose(rendered)) {
            clearRunState()
            return false
        }
        if (!isComposed) {
            isComposed = true
            wordStart = selStart
            isTracked = wordStart != UNKNOWN
        }
        if (wordStart != UNKNOWN) {
            appendExact(wordStart + rendered.length, COMPOSE)
        } else {
            forgetSelection()
        }
        return true
    }

    private fun endRunWithEmptyCompose() {
        if (!output.compose("")) {
            clearRunState()
            return
        }
        if (wordStart != UNKNOWN) appendExact(wordStart, OTHER) else forgetSelection()
        output.finish()
        clearRunState()
    }

    private fun commitTracked(text: String): Boolean {
        val start = selStart
        if (!output.commit(text)) {
            clearRun()
            return false
        }
        if (start != UNKNOWN) appendExact(start + text.length, OTHER) else appendAny()
        return true
    }

    private fun deleteTracked() {
        val start = selStart
        val end = cursor
        output.deleteBefore()
        if (start != UNKNOWN && start != end) appendExact(start, OTHER) else appendAny()
    }

    private fun clearRunState() {
        runText.setLength(0)
        wordStart = UNKNOWN
        isComposed = false
        isTracked = false
    }

    private fun renderedLength(): Int {
        var length = 0
        for (i in runText.indices) length += Character.charCount(LetterStyles.codePoint(runText[i], map))
        return length
    }

    private fun adopt(start: Int, end: Int) {
        if (start < 0 || end < 0) {
            forgetSelection()
        } else {
            selStart = minOf(start, end)
            cursor = maxOf(start, end)
        }
    }

    private fun forgetSelection() {
        selStart = UNKNOWN
        cursor = UNKNOWN
    }

    private fun appendExact(position: Int, kind: Byte) {
        append(position, kind)
        selStart = position
        cursor = position
    }

    private fun appendAny() {
        append(UNKNOWN, ANY)
        forgetSelection()
    }

    private fun append(position: Int, kind: Byte) {
        if (pendingSize == RING) {
            clearPending()
            forgetSelection()
            isTracked = false
        }
        val index = (pendingHead + pendingSize) % RING
        pendingPositions[index] = position
        pendingKinds[index] = kind
        pendingSize++
    }

    private fun kindAt(offset: Int): Byte = pendingKinds[(pendingHead + offset) % RING]

    private fun findExact(position: Int): Int {
        for (i in 0 until pendingSize) {
            val index = (pendingHead + i) % RING
            if (pendingKinds[index] != ANY && pendingPositions[index] == position) return i
        }
        return -1
    }

    private fun hasExact(): Boolean {
        for (i in 0 until pendingSize) if (kindAt(i) != ANY) return true
        return false
    }

    private fun dropPending(count: Int) {
        pendingHead = (pendingHead + count) % RING
        pendingSize -= count
    }

    private fun clearPending() {
        pendingHead = 0
        pendingSize = 0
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
        const val UNKNOWN = -1
        const val SHIFTED = 1
        const val HELD = 2
        const val MAX_RUN = 150
        const val RING = 32
        const val DOUBLE_SPACE_TIMEOUT = 1_100L
        const val COMPOSE: Byte = 0
        const val OTHER: Byte = 1
        const val ANY: Byte = 2
    }
}
