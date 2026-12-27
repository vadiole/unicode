package vadiole.unicode.ui.settings

import android.annotation.SuppressLint
import android.view.View
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.wrapContent

@SuppressLint("ViewConstructor")
class SettingsFold(
    private val head: ToggleCell,
    private val isHeadFirst: Boolean,
    rows: List<View>,
    open: Boolean,
    private val endsCard: Boolean = true,
) : FoldBox(head.context, 0) {
    private var isHeadLast: Boolean? = null
    private val spring = SpringAnimator(STIFFNESS, minVisibleChange = MIN_VISIBLE_CHANGE, onUpdate = { applyProgress(it) })

    init {
        addView(SettingsGroup(context, rows, continuesCard = true), frameParams(matchParent, wrapContent))
        if (!endsCard) {
            (rows.last() as? ToggleCell)?.cell?.setCorners(top = false, bottom = false)
            head.cell.setCorners(top = isHeadFirst, bottom = false)
        }
        spring.snapTo(if (open) 1f else 0f)
    }

    fun setOpen(open: Boolean) {
        val target = if (open) 1f else 0f
        if (animatorsEnabled) spring.animateTo(target) else spring.snapTo(target)
    }

    private fun applyProgress(progress: Float) {
        fraction = progress
        alpha = ((progress - MIDPOINT) / (1f - MIDPOINT)).coerceIn(0f, 1f)
        visibility = if (progress > 0f) VISIBLE else GONE
        val isLast = alpha == 0f
        if (!endsCard || isHeadLast == isLast) return
        isHeadLast = isLast
        head.cell.setCorners(top = isHeadFirst, bottom = isLast)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (spring.isRunning) spring.snapTo(spring.target)
    }

    private companion object {
        const val STIFFNESS = 500f
        const val MIN_VISIBLE_CHANGE = 0.001f
        const val MIDPOINT = 0.5f
    }
}
