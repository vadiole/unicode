package vadiole.unicode.ui.keyboard

import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class EdgeGestureExclusion(private val view: View) {
    private val left = Rect()
    private val right = Rect()
    private val rects = ArrayList<Rect>(2)
    private val location = IntArray(2)

    init {
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            update()
            insets
        }
    }

    fun update() {
        if (Build.VERSION.SDK_INT < 29 || view.width == 0) return
        val insets = ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.systemGestures())
        rects.clear()
        if (insets != null) {
            view.getLocationInWindow(location)
            val height = view.height
            val leftEdge = insets.left - location[0]
            if (insets.left > 0 && leftEdge > 0) {
                left.set(0, 0, minOf(leftEdge, view.width), height)
                rects.add(left)
            }
            val rightEdge = view.rootView.width - insets.right - location[0]
            if (insets.right > 0 && rightEdge < view.width) {
                right.set(maxOf(0, rightEdge), 0, view.width, height)
                rects.add(right)
            }
        }
        view.systemGestureExclusionRects = rects
    }
}
