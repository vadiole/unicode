package vadiole.unicode.ui.keyboard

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

    fun press(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun hold(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun tick(view: View) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < tickInterval) return
        lastTick = now
        view.performHapticFeedback(tickConstant)
    }

    fun step(view: View) {
        view.performHapticFeedback(stepConstant)
    }
}

internal object KeyVariants {
    var cellHapticOnDown = false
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
    var hapticStrength = 0
        private set
    var spaceCursorStepWide = false
        private set
    var bottomLeftMenu = false
        private set

    fun load(userConfig: UserConfig) {
        if (!BuildConfig.PROTOTYPES) return
        cellHapticOnDown = userConfig.prototype(Prototype.CellHaptic) == 1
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
        hapticStrength = userConfig.prototype(Prototype.HapticStrength)
        spaceCursorStepWide = userConfig.prototype(Prototype.SpaceCursorStep) == 1
        bottomLeftMenu = userConfig.prototype(Prototype.BottomLeftKey) == 1
    }
}
