package vadiole.unicode.ui.keyboard

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

internal object KeyboardVibration {
    const val SYSTEM = 3
    const val MIN_STRENGTH = 0.05f
    const val MAX_STRENGTH = 1f
    private val defaults = floatArrayOf(0.25f, 0.15f, 0.4f)

    // Android 15 added a keyboard vibration switch that only gates the platform's KEYBOARD_* constants, so a scaled click has to read it
    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/core/java/android/provider/Settings.java?q=KEYBOARD_VIBRATION_ENABLED
    private const val KEYBOARD_VIBRATION_ENABLED = "keyboard_vibration_enabled"

    fun defaultStrength(option: Int): Float = defaults[option.coerceIn(defaults.indices)]

    fun isSystemOn(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 35) return true
        return try {
            Settings.System.getInt(context.contentResolver, KEYBOARD_VIBRATION_ENABLED, 1) != 0
        } catch (_: SecurityException) {
            true
        }
    }
}

internal class ScaledClicks private constructor(
    val strength: Float,
    private val vibrator: Vibrator,
    private val attributes: VibrationAttributes,
    private val press: VibrationEffect,
    private val hold: VibrationEffect,
    private val release: VibrationEffect?,
    private val tick: VibrationEffect?,
    private val step: VibrationEffect?,
) {
    fun press() {
        play(press)
    }

    fun release() {
        play(release)
    }

    fun hold(): Boolean = play(hold)

    fun tick(): Boolean = play(tick)

    fun step(): Boolean = play(step)

    private fun play(effect: VibrationEffect?): Boolean {
        if (effect == null || Build.VERSION.SDK_INT < 33) return false
        vibrator.vibrate(effect, attributes)
        return true
    }

    companion object {
        private const val RELEASE_SHARE = 0.5f
        private const val ACCENT_SHARE = 1.5f

        fun isSupported(context: Context): Boolean =
            Build.VERSION.SDK_INT >= 33 && vibrator(context)?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) == true

        fun create(context: Context, strength: Float): ScaledClicks? {
            if (Build.VERSION.SDK_INT < 33) return null
            val vibrator = vibrator(context) ?: return null
            if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) return null
            val accent = minOf(KeyboardVibration.MAX_STRENGTH, strength * ACCENT_SHARE)
            val ticks = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
            fun effect(primitive: Int, scale: Float) = VibrationEffect.startComposition().addPrimitive(primitive, scale).compose()
            val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
            return ScaledClicks(
                strength = strength,
                vibrator = vibrator,
                attributes = attributes,
                press = effect(VibrationEffect.Composition.PRIMITIVE_CLICK, strength),
                hold = effect(VibrationEffect.Composition.PRIMITIVE_CLICK, accent),
                release = if (ticks) effect(VibrationEffect.Composition.PRIMITIVE_TICK, strength * RELEASE_SHARE) else null,
                tick = if (ticks) effect(VibrationEffect.Composition.PRIMITIVE_TICK, strength) else null,
                step = if (ticks) effect(VibrationEffect.Composition.PRIMITIVE_TICK, accent) else null,
            )
        }

        private fun vibrator(context: Context): Vibrator? {
            if (Build.VERSION.SDK_INT < 31) return null
            return context.applicationContext.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
        }
    }
}
