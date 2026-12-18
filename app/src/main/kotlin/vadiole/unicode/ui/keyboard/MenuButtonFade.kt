package vadiole.unicode.ui.keyboard

import android.view.View
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.cancelTouches

internal class MenuButtonFade(private val button: View, private val onProgress: (Float) -> Unit) {
    private val spring = SpringAnimator(
        KeyboardView.SLOT_IN_STIFFNESS,
        minVisibleChange = 0.002f,
        value = 1f,
        onUpdate = { applyProgress(it) },
        onEnd = { canceled -> if (!canceled) settle() },
    )

    fun hide() {
        if (spring.target == 0f && !spring.isRunning) return
        if (button.isPressed) button.cancelTouches()
        spring.snapTo(0f)
    }

    fun show(animate: Boolean) {
        if (spring.target == 1f && (animate || !spring.isRunning)) return
        button.visibility = View.VISIBLE
        if (animate) spring.animateTo(1f) else spring.snapTo(1f)
    }

    private fun applyProgress(progress: Float) {
        button.alpha = progress
        button.isEnabled = progress >= ENABLED_AT
        onProgress(progress)
    }

    private fun settle() {
        val alpha = button.alpha
        button.visibility = if (alpha == 0f) View.INVISIBLE else View.VISIBLE
        button.importantForAccessibility = if (alpha == 1f) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private companion object {
        const val ENABLED_AT = 0.5f
    }
}
