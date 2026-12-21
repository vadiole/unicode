package vadiole.unicode.ui.keyboard

class KeyboardQueryEdit(private val maxLength: Int) {
    var text = ""
        private set
    var isReplacing = false
        private set
    private var swallowsRepeat = false
    private var remembered = ""

    fun open() {
        text = remembered
        isReplacing = text.isNotEmpty()
        swallowsRepeat = false
    }

    fun close() {
        remembered = text
    }

    fun forget() {
        remembered = ""
    }

    fun remember(value: String) {
        remembered = value
    }

    fun reset() {
        text = ""
        isReplacing = false
        swallowsRepeat = false
    }

    fun set(value: String) {
        text = value.take(maxLength)
        isReplacing = false
    }

    fun type(input: String): Boolean {
        if (input == " ") {
            val dropped = placeCaret()
            if (text.isEmpty() || text.endsWith(' ') || text.length + 1 > maxLength) return dropped
            text += input
            return true
        }
        if (isReplacing) {
            set(input)
            return true
        }
        if (text.length + input.length > maxLength) return false
        text += input
        return true
    }

    fun delete(isRepeat: Boolean): Boolean {
        if (swallowsRepeat) {
            if (isRepeat) return false
            swallowsRepeat = false
        }
        if (isReplacing) {
            set("")
            swallowsRepeat = true
            return true
        }
        if (text.isEmpty()) return false
        text = text.dropLast(1)
        return true
    }

    fun placeCaret(): Boolean {
        if (!isReplacing) return false
        isReplacing = false
        return true
    }
}
