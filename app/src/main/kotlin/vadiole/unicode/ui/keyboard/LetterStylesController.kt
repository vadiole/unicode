package vadiole.unicode.ui.keyboard

class LetterStylesController(private val output: Output, private val doubleTapTimeout: Long) {

    interface Output {
        fun compose(text: String): Boolean
        fun finish()
        fun commit(text: String): Boolean
        fun restyle(map: IntArray, reversed: Boolean): Boolean
        fun deleteBefore()
        fun enter()
        fun capsFlags(): Int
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
    private val written = StringBuilder(MAX_WRITTEN + MAX_RUN + 1)
    val run: CharSequence
        get() = runText

    val selectionStart: Int
        get() = if (cursor == UNKNOWN || isRelative) minOf(reportedStart, reportedEnd) else selStart
    val selectionEnd: Int
        get() = if (cursor == UNKNOWN || isRelative) maxOf(reportedStart, reportedEnd) else cursor

    private var lastShiftDown = NONE
    private var lastDownArmsLock = false
    private var stateBeforeDown = Shift.OFF
    private var typedDuringHold = 0
    private var isAutoShift = false
    private val captured = ByteArray(LetterStyles.SIZE)

    private var selStart = UNKNOWN
    private var cursor = UNKNOWN
    private var reportedStart = UNKNOWN
    private var reportedEnd = UNKNOWN
    private var wordStart = UNKNOWN
    private var isTracked = false
    private var isRelative = false
    private val pendingPositions = IntArray(RING)
    private val pendingStarts = IntArray(RING)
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
    private var isOpen = false
    private var isCapsDeferred = false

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
        isCapsDeferred = false
        if (!restarting) {
            lastShiftDown = NONE
            setShift(Shift.OFF)
        }
    }

    fun clearRun() {
        spaceAt = NONE
        written.setLength(0)
        if (runText.isEmpty()) return
        clearRunState()
        listener?.onRunChanged()
    }

    fun finishRun() {
        spaceAt = NONE
        if (runText.isEmpty()) return
        output.finish()
        remember(runText)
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
        val hadCase = this.style.hasCase
        setStyle(style, map)
        if (runText.isNotEmpty()) {
            if (runText[runText.length - 1] == ' ') {
                finishRun()
            } else if (!sendRun()) {
                listener?.onRunChanged()
            }
        }
        if (!hadCase && style.hasCase) autoCaps()
    }

    fun restyleSelection(): Boolean {
        if (runText.isNotEmpty() || selectionStart < 0 || selectionStart == selectionEnd) return false
        spaceAt = NONE
        return output.restyle(map, style.isReversed)
    }

    fun updateStyle(style: LetterStyle, map: IntArray) {
        if (style != this.style) {
            chooseStyle(style, map)
            return
        }
        val old = this.map
        this.map = map
        if (runText.isEmpty() || !rendersDifferently(old, map)) return
        if (!sendRun()) listener?.onRunChanged()
    }

    fun open(keepShift: Boolean = false) {
        isOpen = true
        lastShiftDown = NONE
        spaceAt = NONE
        if (!keepShift && shift == Shift.ONCE) setShift(Shift.OFF)
        autoCaps()
    }

    fun close() {
        finishRun()
        isOpen = false
    }

    fun recheckCaps() = autoCaps()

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
                commitTracked(LetterStyles.render(' ', map), ' ')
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
                commitTracked(LetterStyles.render(' ', map), ' ')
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

    fun delete(isRepeat: Boolean = false) {
        spaceAt = NONE
        val length = runText.length
        if (length == 0) {
            deleteBefore()
            afterDelete(isRepeat)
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
        afterDelete(isRepeat)
    }

    fun deleteEnd() {
        if (!isCapsDeferred) return
        isCapsDeferred = false
        autoCaps()
    }

    private fun afterDelete(isRepeat: Boolean) {
        isCapsDeferred = isRepeat
        if (!isRepeat) autoCaps()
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
        isAutoShift = false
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
        if (candidatesStart != UNKNOWN) {
            canCompose = true
            if (isRelative && findExact(newSelEnd) < 0) resolveFrame(candidatesStart, candidatesEnd - candidatesStart)
        }
        if (!isRelative && runText.isNotEmpty() && candidatesStart != UNKNOWN && wordStart == candidatesStart) {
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
            pendingSize > 0 && isUnplaced(kindAt(0)) -> {
                dropPending(1)
                if (pendingSize == 0 && (!isRelative || runText.isEmpty())) adopt(newSelStart, newSelEnd)
            }

            pendingSize == 0 && (cursor == UNKNOWN || (isRelative && runText.isEmpty())) -> adopt(newSelStart, newSelEnd)
            pendingSize == 0 && !isRelative && newSelEnd == cursor -> Unit
            else -> outside(newSelStart, newSelEnd)
        }
        return false
    }

    private fun resolveFrame(candidatesStart: Int, length: Int) {
        var anchor = UNKNOWN
        for (i in 0 until pendingSize) {
            val index = (pendingHead + i) % RING
            if (pendingKinds[index] == RELATIVE_COMPOSE && pendingPositions[index] - pendingStarts[index] == length) {
                anchor = candidatesStart - pendingStarts[index]
                break
            }
        }
        if (anchor < 0) return
        for (i in 0 until pendingSize) {
            val index = (pendingHead + i) % RING
            val kind = pendingKinds[index].toInt()
            if (kind and RELATIVE == 0) continue
            pendingPositions[index] += anchor
            pendingStarts[index] += anchor
            pendingKinds[index] = (kind and RELATIVE.inv()).toByte()
        }
        selStart += anchor
        cursor += anchor
        if (wordStart != UNKNOWN) wordStart += anchor
        isRelative = false
    }

    private fun endFrame() {
        if (!isRelative) return
        isRelative = false
        for (i in 0 until pendingSize) {
            val index = (pendingHead + i) % RING
            if (pendingKinds[index].toInt() and RELATIVE != 0) pendingKinds[index] = ANY
        }
    }

    private fun outside(newSelStart: Int, newSelEnd: Int) {
        adopt(newSelStart, newSelEnd)
        clearPending()
        spaceAt = NONE
        val hadRun = runText.isNotEmpty()
        if (hadRun) {
            output.finish()
            clearRunState()
            listener?.onRunChanged()
        }
        if (hadRun || isOpen) autoCaps()
    }

    private fun enterDirect() {
        isDirect = true
        output.finish()
        written.setLength(0)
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
        if (isDirect || (runText.isEmpty() && isUndecided && !style.isReversed)) {
            val batch = beginEdit(false)
            commitTracked(LetterStyles.render(source, map), source)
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
        val rendered = LetterStyles.render(runText, map, style.isReversed)
        if (!output.compose(rendered)) {
            clearRunState()
            return false
        }
        if (wordStart == UNKNOWN) {
            if (selStart == UNKNOWN) {
                isRelative = true
                selStart = 0
                cursor = 0
            }
            wordStart = selStart
            isTracked = true
        }
        appendExact(wordStart + rendered.length, COMPOSE, wordStart)
        return true
    }

    private fun endRunWithEmptyCompose() {
        if (!output.compose("")) {
            clearRunState()
            return
        }
        if (wordStart != UNKNOWN) appendExact(wordStart, OTHER, wordStart) else forgetSelection()
        output.finish()
        clearRunState()
    }

    private fun commitTracked(text: String, source: Char = NO_SOURCE): Boolean {
        val start = selStart
        val isCollapsed = start == cursor
        if (!output.commit(text)) {
            clearRun()
            return false
        }
        if (start == UNKNOWN) {
            appendAny()
            return true
        }
        appendExact(start + text.length, OTHER, start)
        if (isCollapsed && source != NO_SOURCE) remember(source) else written.setLength(0)
        return true
    }

    private fun deleteTracked() {
        val start = selStart
        val end = cursor
        output.deleteBefore()
        written.setLength(0)
        if (start != UNKNOWN && start != end) appendExact(start, OTHER, start) else appendAny()
    }

    private fun remember(text: CharSequence) {
        written.append(text)
        trimWritten()
    }

    private fun remember(char: Char) {
        written.append(char)
        trimWritten()
    }

    private fun trimWritten() {
        if (written.length > MAX_WRITTEN) written.delete(0, written.length - MAX_WRITTEN)
    }

    private fun clearRunState() {
        runText.setLength(0)
        wordStart = UNKNOWN
        isTracked = false
    }

    private fun rendersDifferently(old: IntArray, new: IntArray): Boolean {
        for (i in runText.indices) {
            val char = runText[i]
            if (LetterStyles.codePoint(char, old) != LetterStyles.codePoint(char, new)) return true
        }
        return false
    }

    private fun adopt(start: Int, end: Int) {
        if (start < 0 || end < 0) {
            forgetSelection()
        } else {
            written.setLength(0)
            endFrame()
            selStart = minOf(start, end)
            cursor = maxOf(start, end)
        }
    }

    private fun forgetSelection() {
        written.setLength(0)
        endFrame()
        selStart = UNKNOWN
        cursor = UNKNOWN
    }

    private fun appendExact(position: Int, kind: Byte, start: Int) {
        append(position, kind, start)
        selStart = position
        cursor = position
    }

    private fun appendAny() {
        append(UNKNOWN, ANY, UNKNOWN)
        forgetSelection()
    }

    private fun append(position: Int, kind: Byte, start: Int) {
        if (pendingSize == RING) {
            clearPending()
            isTracked = false
        }
        val index = (pendingHead + pendingSize) % RING
        pendingPositions[index] = position
        pendingStarts[index] = start
        pendingKinds[index] = if (isRelative && kind != ANY) (kind.toInt() or RELATIVE).toByte() else kind
        pendingSize++
    }

    private fun kindAt(offset: Int): Byte = pendingKinds[(pendingHead + offset) % RING]

    private fun isUnplaced(kind: Byte) = kind == ANY || kind.toInt() and RELATIVE != 0

    private fun findExact(position: Int): Int {
        for (i in 0 until pendingSize) {
            val index = (pendingHead + i) % RING
            val kind = pendingKinds[index]
            if (!isUnplaced(kind) && pendingPositions[index] == position) return i
        }
        return -1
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
        if (!style.hasCase || isShiftHeld || shift == Shift.LOCKED || (shift == Shift.ONCE && !isAutoShift)) return
        val caps = wantsCaps()
        when {
            caps && shift == Shift.OFF -> setShift(Shift.ONCE, automatic = true)
            !caps && shift == Shift.ONCE -> setShift(Shift.OFF)
        }
    }

    private fun wantsCaps(): Boolean {
        val flags = output.capsFlags()
        if (flags == 0) return false
        if (flags and CAPS_CHARACTERS != 0) return true
        return when (runCaps(flags)) {
            CAPS_YES -> true
            CAPS_NO -> false
            else -> output.capsMode()
        }
    }

    private fun runCaps(flags: Int): Int {
        var i = written.length + runText.length
        while (i > 0 && textAt(i - 1) == '\'') i--
        var j = i
        while (j > 0 && textAt(j - 1) == ' ') j--
        if (j == 0) return CAPS_FIELD
        if (flags and CAPS_SENTENCES == 0) return if (i != j) CAPS_YES else CAPS_NO
        if (i == j) return CAPS_NO
        while (j > 0 && textAt(j - 1) == '\'') j--
        if (j == 0) return CAPS_FIELD
        val end = textAt(j - 1)
        if (end != '.' && end != '?' && end != '!') return CAPS_NO
        if (end == '.') {
            for (k in j - 2 downTo 0) {
                val char = textAt(k)
                if (char == '.') return CAPS_NO
                if (!char.isLetter()) break
            }
        }
        return CAPS_YES
    }

    private fun textAt(index: Int): Char = if (index < written.length) written[index] else runText[index - written.length]

    private fun setShift(value: Shift, automatic: Boolean = false) {
        if (!style.hasCase && value != Shift.OFF) return
        isAutoShift = automatic && value == Shift.ONCE
        if (shift == value) return
        shift = value
        listener?.onShiftChanged()
    }

    private fun isLetter(char: Char) = char in 'a'..'z' || char in 'A'..'Z'

    companion object {
        const val CAPS_CHARACTERS = 1
        const val CAPS_WORDS = 2
        const val CAPS_SENTENCES = 4
        private const val NONE = Long.MIN_VALUE
        private const val UNKNOWN = -1
        private const val SHIFTED = 1
        private const val HELD = 2
        private const val MAX_RUN = 150
        private const val MAX_WRITTEN = 32
        private const val NO_SOURCE = '\u0000'
        private const val RING = 32
        private const val DOUBLE_SPACE_TIMEOUT = 1_100L
        private const val COMPOSE: Byte = 0
        private const val OTHER: Byte = 1
        private const val ANY: Byte = 2
        private const val RELATIVE = 4
        private const val RELATIVE_COMPOSE: Byte = 4
        private const val CAPS_NO = 0
        private const val CAPS_YES = 1
        private const val CAPS_FIELD = 2
    }
}
