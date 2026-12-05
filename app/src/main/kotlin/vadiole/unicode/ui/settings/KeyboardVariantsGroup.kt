package vadiole.unicode.ui.settings

import android.content.Context
import android.graphics.drawable.RotateDrawable
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.data.config.KEYBOARD_PROTOTYPES
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.PrototypeCell
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.KeyboardSurfaces

class KeyboardVariantsGroup(context: Context, private val userConfig: UserConfig, private val onChanged: (Prototype) -> Unit) : LinearLayout(context) {
    private val chevron = RotateDrawable().apply {
        drawable = context.getDrawable(R.drawable.ic_chevron_down)
        fromDegrees = 0f
        toDegrees = 180f
    }
    private val chevronSpring = SpringAnimator(
        CHEVRON_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { chevron.level = (it * MAX_LEVEL).toInt() },
    )
    private val expandedState = context.getString(R.string.keyboard_header_expanded)
    private val collapsedState = context.getString(R.string.keyboard_header_collapsed)
    private var isExpanded = userConfig.keyboardVariantsExpanded
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener { refresh() }

    private val header = ActionCell(context, TITLE).apply {
        setIcon(R.drawable.ic_chevron_down)
        setCompoundDrawablesWithIntrinsicBounds(null, null, chevron, null)
        compoundDrawableTintList = context.getColorStateList(R.color.windowTextSecondary)
        onClick = { setExpanded(!isExpanded) }
    }
    private val cells = KEYBOARD_PROTOTYPES.map { prototype ->
        PrototypeCell(context, prototype, userConfig.prototype(prototype)) { option ->
            userConfig.setPrototype(prototype, option)
            refresh()
            updateDescription()
            onChanged(prototype)
        }
    }
    private val body = LinearLayout(context).apply {
        orientation = VERTICAL
        cells.forEachIndexed { index, cell ->
            addView(View(context).apply { setBackgroundColor(context.getColor(R.color.layer0)) }, linearParams(matchParent, hairline(context)))
            cell.cell.setCorners(top = false, bottom = index == cells.lastIndex)
            addView(cell, linearParams(matchParent, wrapContent))
        }
    }

    init {
        orientation = VERTICAL
        addView(header, linearParams(matchParent, wrapContent))
        addView(body, linearParams(matchParent, wrapContent))
        snap(chevronSpring, if (isExpanded) 1f else 0f)
        refresh()
        applyExpanded()
    }

    private fun setExpanded(expanded: Boolean) {
        isExpanded = expanded
        userConfig.keyboardVariantsExpanded = expanded
        chevronSpring.animateTo(if (expanded) 1f else 0f)
        applyExpanded()
    }

    private fun applyExpanded() {
        body.visibility = if (isExpanded) VISIBLE else GONE
        header.setCorners(top = true, bottom = !isExpanded)
        updateDescription()
    }

    private fun refresh() {
        var changed = 0
        for (cell in cells) {
            val prototype = cell.prototype
            val forced = KeyboardSurfaces.forcedOption(prototype, userConfig, accessibility.isTouchExplorationEnabled)
            val unavailable = prototype.options.indices.filterTo(HashSet()) { !KeyboardSurfaces.isOptionAvailable(prototype, it, userConfig) }
            val labels = if (prototype == Prototype.HeaderEdge && KeyboardSurfaces.FROSTED in unavailable) FROSTED_LABELS else emptyMap()
            cell.setConstraint(forced, unavailable, labels)
            if ((forced ?: userConfig.prototype(prototype)) != 0) changed++
        }
        header.value = if (changed == 0) DEFAULTS else "$changed $CHANGED"
    }

    private fun updateDescription() {
        ViewCompat.setStateDescription(header, "${header.value}, ${if (isExpanded) expandedState else collapsedState}")
    }

    private fun snap(spring: SpringAnimator, target: Float) {
        spring.cancel()
        spring.value = target
        spring.target = target
        chevron.level = (target * MAX_LEVEL).toInt()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        chevronSpring.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TITLE = "Keyboard variants"
        const val DEFAULTS = "Defaults"
        const val CHANGED = "changed"
        const val CHEVRON_STIFFNESS = 900f
        const val MAX_LEVEL = 10_000
        val FROSTED_LABELS = mapOf(KeyboardSurfaces.FROSTED to "Frosted (31+)")
    }
}
