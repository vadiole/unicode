package vadiole.unicode.ui.keyboard

interface KeyboardPanel {
    var isInteractive: Boolean
    fun open()
    fun close()
    fun reset()
}
