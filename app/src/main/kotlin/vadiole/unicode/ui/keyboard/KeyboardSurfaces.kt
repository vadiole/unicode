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
    const val BLUR_SIGMA = 4f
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

    @ColorInt
    var scrim = 0
        private set

    fun load(context: Context) {
        val before = colors()
        surface = context.getColor(R.color.keyboardSurface)
        glass = context.getColor(R.color.keyboardGlass)
        glassFlat = context.getColor(R.color.keyboardGlassFlat)
        key = context.getColor(R.color.keyboardKey)
        keyShade = context.getColor(R.color.keyboardKeyShade)
        keyPress = context.getColor(R.color.keyboardKeyPress)
        keySelected = context.getColor(R.color.keyboardKeySelected)
        keySelectedIcon = context.getColor(R.color.keyboardKeySelectedIcon)
        floating = context.getColor(R.color.keyboardFloating)
        floatingTextSecondary = context.getColor(R.color.keyboardFloatingTextSecondary)
        border = context.getColor(R.color.floatingBorder)
        val hasShadow = Build.VERSION.SDK_INT >= SHADOW_MIN_SDK
        bubbleShadowKey = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowKey) else 0
        bubbleShadowAmbient = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowAmbient) else 0
        scrim = context.getColor(R.color.keyboardScrim)
        if (!colors().contentEquals(before)) version++
    }

    private fun colors() = intArrayOf(
        surface, glass, glassFlat, key, keyShade, keyPress, keySelected, keySelectedIcon,
        floating, floatingTextSecondary, border, bubbleShadowKey, bubbleShadowAmbient, scrim,
    )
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
