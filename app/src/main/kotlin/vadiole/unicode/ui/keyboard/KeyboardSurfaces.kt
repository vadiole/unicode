package vadiole.unicode.ui.keyboard

import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import vadiole.unicode.R
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.dp

internal object KeyboardSurfaces {
    const val TONAL = 0
    const val EDGE_ONLY = 1
    const val SAME_AS_APP = 2

    const val FILL = 0
    const val SHADE = 1
    const val BORDER = 2

    const val FADE = 0
    const val FROSTED = 1
    const val CLIP = 2

    const val FROSTED_MIN_SDK = 31
    private const val SHADOW_MIN_SDK = 28
    private val KEY = floatArrayOf(8f, 6f, 10f, 14f)
    private val LETTER = floatArrayOf(8f, 6f, 10f, 9f)
    private val BUBBLE = floatArrayOf(11f, 9f, 13f, 14f)
    private val CHIP = floatArrayOf(8f, 6f, 10f, 12f)

    var version = 0
        private set

    @ColorInt
    var surface = 0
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
    var hasEdge = true
        private set
    var keyRadius = KEY[0]
        private set
    var letterRadius = LETTER[0]
        private set
    var bubbleRadius = BUBBLE[0]
        private set
    var chipRadius = CHIP[0]
        private set
    var keyEdge = FILL
        private set
    var headerEdge = FADE
        private set

    fun load(context: Context, userConfig: UserConfig) {
        val surfaceOption = userConfig.prototype(Prototype.KeyboardSurface)
        val corners = userConfig.prototype(Prototype.KeyCorners).coerceIn(0, KEY.lastIndex)
        val tonal = surfaceOption == TONAL
        val newSurface = context.getColor(if (tonal) R.color.keyboardSurface else R.color.layer0)
        val newKey = context.getColor(if (tonal) R.color.keyboardKey else R.color.layer1)
        val newShade = context.getColor(R.color.keyboardKeyShade)
        val newPress = context.getColor(R.color.keyboardKeyPress)
        val newFloating = context.getColor(if (tonal) R.color.keyboardFloating else R.color.layer1)
        val newFloatingText = context.getColor(if (tonal) R.color.keyboardFloatingTextSecondary else R.color.characterAbbreviation)
        val newBorder = context.getColor(R.color.floatingBorder)
        val hasShadow = Build.VERSION.SDK_INT >= SHADOW_MIN_SDK
        val newShadowKey = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowKey) else 0
        val newShadowAmbient = if (hasShadow) context.getColor(R.color.keyboardBubbleShadowAmbient) else 0
        val newHasEdge = surfaceOption != SAME_AS_APP
        val newKeyEdge = effectiveKeyEdge(surfaceOption, userConfig.prototype(Prototype.KeyEdge))
        val newHeaderEdge = effectiveHeaderEdge(userConfig.prototype(Prototype.HeaderEdge), Build.VERSION.SDK_INT)
        val changed = newSurface != surface || newKey != key || newShade != keyShade || newPress != keyPress || newFloating != floating ||
            newFloatingText != floatingTextSecondary || newBorder != border || newHasEdge != hasEdge ||
            newShadowKey != bubbleShadowKey || newShadowAmbient != bubbleShadowAmbient ||
            KEY[corners] != keyRadius || LETTER[corners] != letterRadius || BUBBLE[corners] != bubbleRadius ||
            CHIP[corners] != chipRadius ||
            newKeyEdge != keyEdge || newHeaderEdge != headerEdge
        if (!changed) return
        surface = newSurface
        key = newKey
        keyShade = newShade
        keyPress = newPress
        floating = newFloating
        floatingTextSecondary = newFloatingText
        border = newBorder
        bubbleShadowKey = newShadowKey
        bubbleShadowAmbient = newShadowAmbient
        hasEdge = newHasEdge
        keyRadius = KEY[corners]
        letterRadius = LETTER[corners]
        bubbleRadius = BUBBLE[corners]
        chipRadius = CHIP[corners]
        keyEdge = newKeyEdge
        headerEdge = newHeaderEdge
        version++
    }

    fun effectiveKeyEdge(surface: Int, keyEdge: Int): Int = if (surface != TONAL && keyEdge != SHADE) BORDER else keyEdge

    fun effectiveHeaderEdge(headerEdge: Int, sdk: Int): Int = if (headerEdge == FROSTED && !isFrostedAvailable(sdk)) FADE else headerEdge

    fun drawnHeaderEdge(headerEdge: Int, touchExploring: Boolean): Int = if (touchExploring) CLIP else headerEdge

    private fun isFrostedAvailable(sdk: Int): Boolean = sdk >= FROSTED_MIN_SDK

    fun forcedOption(prototype: Prototype, userConfig: UserConfig, touchExploring: Boolean): Int? =
        forcedOption(prototype, userConfig::prototype, Build.VERSION.SDK_INT, touchExploring)

    fun forcedOption(prototype: Prototype, picks: (Prototype) -> Int, sdk: Int, touchExploring: Boolean = false): Int? {
        val picked = picks(prototype)
        val effective = when (prototype) {
            Prototype.KeyEdge -> effectiveKeyEdge(picks(Prototype.KeyboardSurface), picked)
            Prototype.HeaderEdge -> drawnHeaderEdge(effectiveHeaderEdge(picked, sdk), touchExploring)
            else -> picked
        }
        return if (effective != picked) effective else null
    }

    fun isOptionAvailable(prototype: Prototype, index: Int, userConfig: UserConfig): Boolean =
        isOptionAvailable(prototype, index, userConfig::prototype, Build.VERSION.SDK_INT)

    fun isOptionAvailable(prototype: Prototype, index: Int, picks: (Prototype) -> Int, sdk: Int): Boolean = when (prototype) {
        Prototype.KeyEdge -> index != FILL || picks(Prototype.KeyboardSurface) == TONAL
        Prototype.HeaderEdge -> index != FROSTED || isFrostedAvailable(sdk)
        else -> true
    }
}

internal fun FloatingSurfaceDrawable.paintAsKey(context: Context) {
    setFill(KeyboardSurfaces.key)
    drawsBorder = KeyboardSurfaces.keyEdge == KeyboardSurfaces.BORDER
    val shade = if (KeyboardSurfaces.keyEdge == KeyboardSurfaces.SHADE) KeyboardSurfaces.keyShade else 0
    setShade(shade, keyShadeOffset(context))
}

internal fun keyShadeOffset(context: Context): Float = maxOf(1f, Math.round(1f.dp(context)).toFloat())

internal fun View.refreshKeySurfaces() {
    when (this) {
        is KeyView -> refreshSurface()
        is StyleChipCell -> refreshSurface()
        is ViewGroup -> for (i in 0 until childCount) getChildAt(i).refreshKeySurfaces()
    }
}
