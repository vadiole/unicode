package vadiole.unicode.ui.keyboard

import android.view.View

interface KeyboardPanel {
    var isInteractive: Boolean
    val bottomStart: View?
    fun open()
    fun close()
    fun reset()
    fun flush()
}
