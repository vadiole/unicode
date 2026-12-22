package vadiole.unicode.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.animation.PathInterpolator

@Volatile
private var settingsScale = 1f

fun watchAnimatorScale(context: Context) {
    if (Build.VERSION.SDK_INT >= 33) return
    val resolver = context.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    val read = { settingsScale = Settings.Global.getFloat(resolver, key, 1f) }
    read()
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = read()
    }
    resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
}

val animatorsEnabled: Boolean
    get() = animatorDurationScale > 0f

val animatorDurationScale: Float
    get() = when {
        Build.VERSION.SDK_INT >= 33 -> ValueAnimator.getDurationScale()
        Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled() -> 0f
        else -> settingsScale
    }

val strongEaseOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
