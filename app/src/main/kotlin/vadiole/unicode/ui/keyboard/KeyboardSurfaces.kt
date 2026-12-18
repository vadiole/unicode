package vadiole.unicode.ui.keyboard

import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.dp

internal object KeyboardSurfaces {
    private const val SHADOW_MIN_SDK = 28
    const val KEY_RADIUS = 8f
    const val BUBBLE_RADIUS = 11f
    const val CHIP_RADIUS = 8f
    const val BLUR_SIGMA = 12f
    const val EDGE_BLUR_SIGMA = 3f

    var version = 0
        private set

    @ColorInt
    var surface = 0
        private set

    @ColorInt
    var glass = 0
        private set

    @ColorInt
    var glassFlat = 0
        private set

    @ColorInt
    var key = 0
        private set

    @ColorInt
    var keyShade = 0
        private set

    @ColorInt
    var keyPress = 0
        private set

    @ColorInt
    var keySelected = 0
        private set

    @ColorInt
    var keySelectedIcon = 0
        private set

    @ColorInt
    var floating = 0
        private set

    @ColorInt
    var floatingTextSecondary = 0
        private set

    @ColorInt
    var border = 0
        private set

    @ColorInt
    var bubbleShadowKey = 0
        private set

    @ColorInt
    var bubbleShadowAmbient = 0
        private set

    fun load(context: Context) {
        val newSurface = context.getColor(R.color.keyboardSurface)
        val newGlass = context.getColor(R.color.keyboardGlass)
        val newGlassFlat = context.getColor(R.color.keyboardGlassFlat)
        val newKey = context.getColor(R.color.keyboardKey)
        val newShade = context.getColor(R.color.keyboardKeyShade)
        val newPress = context.getColor(R.color.keyboardKeyPress)
        val newSelected = context.getColor(R.color.keyboardKeySelected)
        val newSelectedIcon = context.getColor(R.color.keyboardKeySelectedIcon)
        val newFloating = context.getColor(R.color.keyboardFloating)
        val newFloatingText = context.getColor(R.color.keyboardFloatingTextSecondary)
        val newBorder = context.getColor(R.color.floatingBorder)
        val hasShadow = Build.VERSION.SDK_INT >= SHADOW_MIN_SDK
        val newShadowKey = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowKey) else 0
        val newShadowAmbient = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowAmbient) else 0
        val changed = newSurface != surface || newGlass != glass || newGlassFlat != glassFlat ||
            newKey != key || newShade != keyShade || newPress != keyPress ||
            newSelected != keySelected || newSelectedIcon != keySelectedIcon || newFloating != floating ||
            newFloatingText != floatingTextSecondary || newBorder != border ||
            newShadowKey != bubbleShadowKey || newShadowAmbient != bubbleShadowAmbient
        if (!changed) return
        surface = newSurface
        glass = newGlass
        glassFlat = newGlassFlat
        key = newKey
        keyShade = newShade
        keyPress = newPress
        keySelected = newSelected
        keySelectedIcon = newSelectedIcon
        floating = newFloating
        floatingTextSecondary = newFloatingText
        border = newBorder
        bubbleShadowKey = newShadowKey
        bubbleShadowAmbient = newShadowAmbient
        version++
    }
}

internal fun FloatingSurfaceDrawable.paintAsKey(context: Context) {
    setFill(KeyboardSurfaces.key)
    drawsBorder = false
    setShade(KeyboardSurfaces.keyShade, keyShadeOffset(context))
}

internal fun keyShadeOffset(context: Context): Float = maxOf(1f, Math.round(1f.dp(context)).toFloat())

internal fun View.refreshKeySurfaces() {
    when (this) {
        is KeyView -> refreshSurface()
        is StyleChipCell -> refreshSurface()
        is ViewGroup -> for (i in 0 until childCount) getChildAt(i).refreshKeySurfaces()
    }
}
