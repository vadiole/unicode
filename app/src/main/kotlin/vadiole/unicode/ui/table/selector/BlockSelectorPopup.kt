package vadiole.unicode.ui.table.selector

import android.content.Context
import android.view.View
import android.view.WindowManager
import android.widget.PopupWindow
import vadiole.unicode.ui.common.setRootDirection

open class BlockSelectorPopup(val view: BlockSelectorView, val hasSearch: Boolean, x: Int, y: Int) :
    PopupWindow(BlockSelectorSurfaceView(view.context, view, hasSearch), x, y) {

    private val surfaceView: BlockSelectorSurfaceView
        get() = contentView as BlockSelectorSurfaceView
    val windowWidth: Int
        get() = surfaceView.windowWidth
    private val windowManager: WindowManager
        get() = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    init {
        contentView.setRootDirection()
        animationStyle = 0
        isOutsideTouchable = true
        isClippingEnabled = true
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        surfaceView.onOverflowChanged = { overflow ->
            val anchor = anchor
            if (anchor != null && isShowing) update(anchor, xOffset, yOffset - overflow, -1, -1)
        }
    }

    private var anchor: View? = null
    private var xOffset = 0
    private var yOffset = 0

    fun resetSearch() = surfaceView.resetSearch()

    fun setKeyboardTop(y: Int) {
        surfaceView.keyboardTop = y
    }

    private fun dimBehind() {
        val container = contentView.rootView
        val layoutParams = (container.layoutParams as WindowManager.LayoutParams).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
            dimAmount = 0.32f
        }
        windowManager.updateViewLayout(container, layoutParams)
    }

    private fun dismissDim() {
        val container = contentView.rootView
        val layoutParams = container.layoutParams as? WindowManager.LayoutParams ?: return
        if (layoutParams.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND == 0) return
        layoutParams.flags = layoutParams.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
        layoutParams.dimAmount = 0f
        try {
            windowManager.updateViewLayout(container, layoutParams)
        } catch (ignore: Exception) {
        }
    }

    fun setAnchorX(x: Float) {
        surfaceView.anchorX = x
    }

    private var isDismissing = false
    val isOpen: Boolean
        get() = isShowing && !isDismissing

    override fun dismiss() {
        if (isDismissing) return
        isDismissing = true
        setTouchInteractive(false)
        surfaceView.hideKeyboard()
        dismissDim()
        surfaceView.dismiss {
            isDismissing = false
            super.dismiss()
        }
    }

    fun reopen() {
        if (!isDismissing) return
        isDismissing = false
        setTouchInteractive(true)
        dimBehind()
        surfaceView.show()
    }

    private fun setTouchInteractive(interactive: Boolean) {
        isTouchable = interactive
        isFocusable = interactive
        update()
    }

    override fun showAsDropDown(anchor: View?, xoff: Int, yoff: Int, gravity: Int) {
        isTouchable = true
        isFocusable = true
        this.anchor = anchor
        xOffset = xoff
        yOffset = yoff
        super.showAsDropDown(anchor, xoff, yoff, gravity)
        dimBehind()
        surfaceView.show()
    }
}
