package vadiole.unicode.ui.common

import android.content.Context
import android.util.TypedValue
import kotlin.math.ceil

const val DISABLED_ALPHA = 0.38f

fun Float.dp(context: Context) = this * context.resources.displayMetrics.density

fun Int.dp(context: Context): Int = ceil(this * context.resources.displayMetrics.density).toInt()

fun borderWidth(context: Context) = if (context.resources.configuration.isDarkMode) 1f.dp(context) else 1f

fun Float.sp(context: Context) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, this, context.resources.displayMetrics)

fun hairline(context: Context): Int = maxOf(1, Math.round(0.5f.dp(context)))

fun maxContentWidth(context: Context): Int = 600.dp(context)

fun groupRadius(context: Context): Int = 13.dp(context)
