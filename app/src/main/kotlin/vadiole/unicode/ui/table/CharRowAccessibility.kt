package vadiole.unicode.ui.table

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.LocaleSpan
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider
import vadiole.unicode.ui.common.announceStatus
import java.util.Locale
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.config.FavoriteText
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.ui.table.CharRow.FavoriteState

class CharRowAccessibility(private val row: CharRow) : AccessibilityNodeProvider() {
    private val manager = row.context.getSystemService(AccessibilityManager::class.java)
    private val bounds = Rect()
    private val location = IntArray(2)
    private var focused = INVALID
    private var hovered = INVALID
    private val resources = row.resources
    private val favoriteStateText = resources.getString(R.string.favorite_state)
    private val addLabel = resources.getString(R.string.favorites_add)
    private val removeLabel = resources.getString(R.string.favorites_remove)

    @Suppress("DEPRECATION")
    override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
        if (virtualViewId == HOST_VIEW_ID) {
            val info = AccessibilityNodeInfo.obtain(row)
            row.onInitializeAccessibilityNodeInfo(info)
            info.isClickable = false
            info.isLongClickable = false
            info.removeAction(AccessibilityAction.ACTION_CLICK)
            info.removeAction(AccessibilityAction.ACTION_LONG_CLICK)
            for (index in 0 until row.cellCount) info.addChild(row, index)
            return info
        }
        if (virtualViewId !in 0 until row.cellCount) return null
        val info = AccessibilityNodeInfo.obtain(row, virtualViewId)
        info.packageName = row.context.packageName
        info.className = View::class.java.name
        info.setSource(row, virtualViewId)
        info.setParent(row)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.isHeading = row.startedBlockName(virtualViewId) != null
        val favorite = row.favoriteState(virtualViewId)
        info.contentDescription = description(virtualViewId, favorite)
        if (favorite == FavoriteState.ON && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) info.stateDescription = favoriteStateText
        row.cellBounds(virtualViewId, bounds)
        info.setBoundsInParent(bounds)
        row.getLocationOnScreen(location)
        bounds.offset(location[0], location[1])
        info.setBoundsInScreen(bounds)
        info.isEnabled = true
        info.isVisibleToUser = row.isShown
        info.isClickable = true
        info.addAction(AccessibilityAction.ACTION_CLICK)
        if (row.hasHoldAction) {
            info.isLongClickable = true
            info.addAction(AccessibilityAction.ACTION_LONG_CLICK)
        }
        if (favorite != FavoriteState.NONE) {
            info.addAction(AccessibilityAction(R.id.action_toggle_favorite, if (favorite == FavoriteState.OFF) addLabel else removeLabel))
        }
        addRowActions(info)
        if (focused == virtualViewId) {
            info.isAccessibilityFocused = true
            info.addAction(AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        } else {
            info.addAction(AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
        }
        return info
    }

    override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
        if (virtualViewId == HOST_VIEW_ID) return row.performAccessibilityAction(action, arguments)
        if (virtualViewId !in 0 until row.cellCount) return false
        return when (action) {
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                if (focused == virtualViewId) return false
                if (focused != INVALID) send(focused, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                focused = virtualViewId
                row.invalidate()
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                true
            }

            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                if (focused != virtualViewId) return false
                focused = INVALID
                row.invalidate()
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                true
            }

            AccessibilityNodeInfo.ACTION_CLICK -> {
                row.clickCell(virtualViewId)
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                true
            }

            AccessibilityNodeInfo.ACTION_LONG_CLICK -> {
                if (!row.hasHoldAction) return false
                row.longClickCell(virtualViewId)
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
                true
            }

            R.id.action_toggle_favorite -> {
                if (row.favoriteState(virtualViewId) == FavoriteState.NONE) return false
                val announcement = when (row.toggleFavorite(virtualViewId)) {
                    FavoriteToggle.ADDED -> R.string.favorites_added
                    FavoriteToggle.REMOVED -> R.string.favorites_removed
                    FavoriteToggle.FULL -> R.string.favorites_full_hint
                    FavoriteToggle.NONE -> return false
                }
                onContentChanged()
                row.announceStatus(resources.getString(announcement))
                true
            }

            else -> isRowAction(action) && row.performAccessibilityAction(action, arguments)
        }
    }

    @Suppress("DEPRECATION")
    private fun addRowActions(info: AccessibilityNodeInfo) {
        val host = AccessibilityNodeInfo.obtain(row)
        row.onInitializeAccessibilityNodeInfo(host)
        for (action in host.actionList) if (isRowAction(action.id)) info.addAction(action)
        host.recycle()
    }

    private fun isRowAction(id: Int) = id ushr 24 == APP_PACKAGE_ID && id != R.id.action_toggle_favorite

    fun focus(index: Int) {
        performAction(index, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }

    fun clearFocus() {
        val index = focused
        if (index == INVALID) return
        focused = INVALID
        send(index, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
    }

    fun onHover(event: MotionEvent): Boolean {
        if (!manager.isEnabled || !manager.isTouchExplorationEnabled) return false
        return when (event.action) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val index = row.indexAt(event.x)
                setHovered(if (index in 0 until row.cellCount) index else INVALID)
                hovered != INVALID
            }

            MotionEvent.ACTION_HOVER_EXIT -> {
                val wasHovered = hovered != INVALID
                setHovered(INVALID)
                wasHovered
            }

            else -> false
        }
    }

    fun onContentChanged() {
        if (!manager.isEnabled) return
        if (focused >= row.cellCount) focused = INVALID
        if (hovered >= row.cellCount) hovered = INVALID
        row.parent?.notifySubtreeAccessibilityStateChanged(row, row, AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE)
    }

    private fun setHovered(index: Int) {
        if (hovered == index) return
        val previous = hovered
        hovered = index
        if (index != INVALID) send(index, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        if (previous != INVALID) send(previous, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
    }

    private fun send(index: Int, type: Int) {
        if (!manager.isEnabled || index !in 0 until row.cellCount) return
        val parent = row.parent ?: return
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(type)
        event.packageName = row.context.packageName
        event.className = View::class.java.name
        event.contentDescription = description(index, row.favoriteState(index))
        event.isEnabled = true
        event.setSource(row, index)
        parent.requestSendAccessibilityEvent(row, event)
    }

    private fun description(index: Int, favorite: FavoriteState): CharSequence {
        val character = row.sequenceAt(index)?.let(::spokenSequence) ?: spokenName(row.codePointAt(index).value)
        val name = row.startedBlockName(index)?.let {
            if (row.isStartedBlockLocalized) TextUtils.concat(it, ", ", character) else inEnglish("$it, $character")
        } ?: character
        if (favorite != FavoriteState.ON || Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return name
        val template = resources.getString(R.string.favorite_cell_description, NAME_SLOT)
        val start = template.indexOf(NAME_SLOT)
        if (start < 0) return template
        return SpannableStringBuilder(template).replace(start, start + NAME_SLOT.length, name)
    }

    private companion object {
        const val INVALID = Int.MIN_VALUE
        const val APP_PACKAGE_ID = 0x7f
        const val NAME_SLOT = "\u0000"
    }
}

internal fun spokenSequence(text: String): CharSequence =
    inEnglish(FavoriteText.flagName(text)?.lowercase(Locale.ROOT) ?: FavoriteText.namedCodePoints(text).joinToString(", ") { nameText(it) })

internal fun spokenName(codePoint: Int): CharSequence = inEnglish(nameText(codePoint))

internal fun inEnglish(text: String): CharSequence =
    SpannableString(text).apply { setSpan(LocaleSpan(Locale.ENGLISH), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

private fun nameText(codePoint: Int): String =
    UnicodeApp.unicodeStorage.loadedData?.name(codePoint)?.lowercase(Locale.ROOT)
        ?: "U+" + Integer.toHexString(codePoint).uppercase(Locale.ROOT).padStart(4, '0')
