package vadiole.unicode.ui.common

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi

internal fun lowTickVibrator(context: Context): Vibrator? {
    if (Build.VERSION.SDK_INT < 33) return null
    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return null
    return if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) vibrator else null
}

@RequiresApi(33)
internal fun lowTickEffect(intensity: Float): VibrationEffect = VibrationEffect.startComposition()
    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, intensity)
    .compose()

val frequentTick = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
val frequentTickInterval = if (Build.VERSION.SDK_INT >= 34) 17L else 30L

class TickHaptic(private val view: View, intensity: Float) {
    private val vibrator = lowTickVibrator(view.context)
    private val effect = if (Build.VERSION.SDK_INT >= 33 && vibrator != null) lowTickEffect(intensity) else null
    private val attributes = if (Build.VERSION.SDK_INT >= 33) {
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    } else null

    fun perform() {
        if (!AppHaptics.isOn) return
        if (Build.VERSION.SDK_INT >= 33 && effect != null && attributes != null) {
            vibrator?.vibrate(effect, attributes)
        } else {
            view.performHapticFeedback(frequentTick)
        }
    }
}
