package vadiole.unicode.ui.keyboard

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import vadiole.unicode.BuildConfig
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.data.config.UserConfig

internal object KeyFeedback {
    private val tickConstant = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    private val tickInterval = if (Build.VERSION.SDK_INT >= 34) 17L else 30L
    private val stepConstant = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    private var lastTick = 0L
    private var isOn = true
    private var scaled: ScaledClicks? = null

    fun load(context: Context, userConfig: UserConfig) {
        isOn = userConfig.keyboardVibration && KeyboardVibration.isSystemOn(context)
        val strength = strength(userConfig)
        val current = scaled
        scaled = when {
            !isOn -> null
            current != null && current.strength == strength -> current
            else -> ScaledClicks.create(context, strength)
        }
    }

    fun strength(userConfig: UserConfig): Float =
        userConfig.keyboardVibrationStrength.takeIf { it >= 0f } ?: KeyboardVibration.DEFAULT_STRENGTH

    fun canScale(context: Context): Boolean = ScaledClicks.isSupported(context)

    fun press(view: View) {
        if (!isOn) return
        val clicks = scaled
        if (clicks != null) clicks.press() else perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun preview(strength: Float) {
        if (isOn) scaled?.pressAt(strength)
    }

    fun hold(view: View) {
        if (!isOn) return
        if (scaled?.hold() != true) perform(view, HapticFeedbackConstants.LONG_PRESS)
    }

    fun tick(view: View) {
        if (!isOn) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < tickInterval) return
        lastTick = now
        if (scaled?.tick() != true) perform(view, tickConstant)
    }

    fun step(view: View) {
        if (!isOn) return
        if (scaled?.step() != true) perform(view, stepConstant)
    }

    private fun perform(view: View, constant: Int) {
        view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }
}

internal object KeyVariants {
    var previewSize = 0
        private set

    fun load(userConfig: UserConfig) {
        if (!BuildConfig.PROTOTYPES) return
        previewSize = userConfig.prototype(Prototype.PreviewSize)
    }
}
