package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.View
import vadiole.unicode.R
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.dp

private const val MIN_SCALE = 0.8f

internal fun heldStarButton(context: Context, onClick: View.OnClickListener) = IconButton(
    context,
    icon = context.getDrawable(R.drawable.ic_star)!!,
    size = KeyboardView.STAR_WIDTH.dp(context),
    floating = false,
    pressScale = false,
    altIcon = context.getDrawable(R.drawable.ic_star_filled)!!,
).apply {
    checkable = true
    showsTooltip = false
    contentDescription = context.getString(R.string.favorite)
    setOnClickListener(onClick)
}

internal fun View.applyStarProgress(progress: Float) {
    val scale = MIN_SCALE + (1f - MIN_SCALE) * progress
    alpha = progress
    scaleX = scale
    scaleY = scale
}
