package vadiole.unicode.ui.common

import android.content.res.Configuration
import android.content.res.Resources
import androidx.core.os.ConfigurationCompat
import java.text.NumberFormat
import java.util.Locale

val Configuration.isDarkMode: Boolean
    get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

val Configuration.isLandscape: Boolean
    get() = orientation == Configuration.ORIENTATION_LANDSCAPE

val Configuration.latinDigitsLocale: Locale
    get() = Locale.Builder().setLocale(ConfigurationCompat.getLocales(this)[0] ?: Locale.getDefault()).setUnicodeLocaleKeyword("nu", "latn").build()

fun Resources.formatNumber(value: Int): String = NumberFormat.getIntegerInstance(configuration.latinDigitsLocale).format(value)

fun String.withLatinDigits(): String {
    val latin = StringBuilder(this)
    for (index in indices) if (this[index].isDigit()) latin.setCharAt(index, '0' + Character.digit(this[index], 10))
    return latin.toString()
}
