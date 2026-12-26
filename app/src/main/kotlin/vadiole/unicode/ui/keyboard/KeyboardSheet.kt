package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent

internal class KeyboardSheet(
    context: Context,
    content: View,
    onBack: () -> Unit,
    onTitle: (() -> Unit)? = null,
) : LinearLayout(context), KeyboardPanel {
    private val header = KeyboardHeader(context, chevron = false, ripple = onTitle != null, expanded = onTitle != null).apply {
        id = generateViewId()
        leadingInset = KeyboardView.MENU_INSET.dp(context).toFloat()
        if (onTitle != null) {
            setOnClickListener { onTitle() }
            ViewCompat.setAccessibilityDelegate(this, PlainHeading)
        }
    }
    private val backButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_arrow_back)!!,
        size = 44.dp(context),
        floating = false,
        pressScale = false,
    ).apply {
        setPadding(KeyboardView.MENU_BUTTON_START.dp(context), 0, 0, 0)
        contentDescription = context.getString(R.string.settings_back)
        accessibilityTraversalBefore = header.id
        setOnClickListener { onBack() }
    }

    var title: String
        get() = header.title
        set(value) {
            header.title = value
        }

    override var isInteractive = false
        set(value) {
            if (field && !value) cancelTouches()
            field = value
        }

    override val bottomStart: View? = null

    init {
        orientation = VERTICAL
        val headerRow = FrameLayout(context).apply {
            addView(header, frameParams(matchParent, matchParent))
            addView(backButton, frameParams(KeyboardView.MENU_SLOT_WIDTH.dp(context), matchParent, gravity = Gravity.START))
        }
        addView(headerRow, linearParams(matchParent, KeyboardView.HEADER_HEIGHT.dp(context)))
        addView(content, linearParams(matchParent, 0, weight = 1f))
    }

    private val divider = HeaderDivider(context)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        divider.draw(canvas, width, KeyboardView.HEADER_HEIGHT.dp(context))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = true

    override fun open() = Unit

    override fun close() = Unit

    override fun reset() = Unit

    override fun flush() = Unit

    private object PlainHeading : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.isClickable = false
            info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
        }
    }
}
