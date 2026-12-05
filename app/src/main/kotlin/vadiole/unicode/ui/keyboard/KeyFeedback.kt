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
    private val releaseConstant = if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_RELEASE else -1
    private var lastTick = 0L
    private var isOn = true
    private var scaled: ScaledClicks? = null

    fun load(context: Context, userConfig: UserConfig) {
        isOn = userConfig.keyboardVibration && KeyboardVibration.isSystemOn(context)
        val strength = if (KeyVariants.vibrationSystem) -1f else strength(userConfig)
        val current = scaled
        scaled = when {
            strength < 0f || !isOn -> null
            current != null && current.strength == strength -> current
            else -> ScaledClicks.create(context, strength)
        }
    }

    fun strength(userConfig: UserConfig): Float =
        userConfig.keyboardVibrationStrength.takeIf { it >= 0f } ?: KeyboardVibration.defaultStrength(KeyVariants.vibrationDefault)

    fun canScale(context: Context): Boolean = ScaledClicks.isSupported(context)

    fun press(view: View) {
        if (!isOn) return
        val clicks = scaled
        if (clicks != null) clicks.press() else perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun release(view: View) {
        if (!isOn || !KeyVariants.hapticRelease) return
        val clicks = scaled
        if (clicks != null) clicks.release() else if (releaseConstant >= 0) perform(view, releaseConstant)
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
    var cellHapticOnDown = true
        private set
    var hapticRelease = false
        private set
    var fillFades = false
        private set
    var previewLingers = false
        private set
    var favoritesHintAlways = false
        private set
    var holdHidesPreview = false
        private set
    var spaceHold = 0
        private set
    var blockRoll = 0
        private set
    var blockRollStep = 0
        private set
    var defaultHeight = 0
        private set
    var showControls = false
        private set
    var suggestedOnlyWhenEmpty = false
        private set
    var typedEchoOff = false
        private set
    var reopenPlace = 0
        private set
    var backspaceGrapheme = false
        private set
    var previewSize = 0
        private set
    var vibrationDefault = 0
        private set
    val vibrationSystem: Boolean
        get() = vibrationDefault == KeyboardVibration.SYSTEM
    var spaceCursorFine = false
        private set
    var bottomLeftMenu = false
        private set

    fun load(userConfig: UserConfig) {
        if (!BuildConfig.PROTOTYPES) return
        val timing = userConfig.prototype(Prototype.HapticTiming)
        cellHapticOnDown = timing != 2
        hapticRelease = timing == 1
        fillFades = userConfig.prototype(Prototype.FillRelease) == 1
        previewLingers = userConfig.prototype(Prototype.PreviewExit) == 1
        favoritesHintAlways = userConfig.prototype(Prototype.FavoritesHint) == 1
        holdHidesPreview = userConfig.prototype(Prototype.HoldPreview) == 1
        spaceHold = userConfig.prototype(Prototype.SpaceHold)
        blockRoll = userConfig.prototype(Prototype.BlockRoll)
        blockRollStep = userConfig.prototype(Prototype.BlockRollStep)
        defaultHeight = userConfig.prototype(Prototype.DefaultHeight)
        showControls = userConfig.prototype(Prototype.KeyboardControls) == 1
        suggestedOnlyWhenEmpty = userConfig.prototype(Prototype.SuggestedFill) == 1
        typedEchoOff = userConfig.prototype(Prototype.TypedEcho) == 1
        reopenPlace = userConfig.prototype(Prototype.ReopenPlace)
        backspaceGrapheme = userConfig.prototype(Prototype.Backspace) == 1
        previewSize = userConfig.prototype(Prototype.PreviewSize)
        vibrationDefault = userConfig.prototype(Prototype.VibrationDefault)
        spaceCursorFine = userConfig.prototype(Prototype.SpaceCursorStep) == 1
        bottomLeftMenu = userConfig.prototype(Prototype.BottomLeftKey) == 1
    }
}
