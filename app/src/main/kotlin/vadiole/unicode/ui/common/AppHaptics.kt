package vadiole.unicode.ui.common

import android.view.View
import androidx.core.view.ViewCompat

object AppHaptics {
    var isOn = true
}

fun View.playHaptic(constant: Int) {
    if (AppHaptics.isOn) ViewCompat.performHapticFeedback(this, constant)
}

fun View.gateSystemHaptics() {
    isHapticFeedbackEnabled = AppHaptics.isOn
}
