package vadiole.unicode.ui.keyboard

import android.icu.util.LocaleData
import android.icu.util.ULocale
import android.os.Build
import java.util.Currency
import java.util.Locale

object KeyboardStarters {
    val FALLBACK_QUOTES = arrayOf("“", "”", "‘", "’")

    private val BEFORE_QUOTES = intArrayOf(0x2014, 0x2013, 0x2026)
    private val BEFORE_CURRENCY = intArrayOf(0x00A0, 0x2192, 0x2190, 0x00D7, 0x00B1, 0x2260, 0x2248, 0x00B0)
    private val AFTER_CURRENCY = intArrayOf(0x2022, 0x2713, 0x2605, 0x00F7, 0x2264, 0x2265, 0x202F, 0x200B)
    private val byLocale = HashMap<Locale, IntArray>()

    fun of(quotes: Array<String>, currency: String?): IntArray {
        val out = IntArray(BEFORE_QUOTES.size + quotes.size + BEFORE_CURRENCY.size + 1 + AFTER_CURRENCY.size)
        var count = 0
        fun add(codePoint: Int) {
            if (codePoint < 0x80) return
            for (i in 0 until count) if (out[i] == codePoint) return
            out[count++] = codePoint
        }
        BEFORE_QUOTES.forEach(::add)
        for (quote in quotes) add(singleCodePoint(quote))
        BEFORE_CURRENCY.forEach(::add)
        add(singleCodePoint(currency))
        AFTER_CURRENCY.forEach(::add)
        return out.copyOf(count)
    }

    fun forLocale(locale: Locale): IntArray = byLocale.getOrPut(locale) { of(quotesOf(locale), currencyOf(locale)) }

    private fun singleCodePoint(text: String?): Int =
        if (!text.isNullOrEmpty() && text.codePointCount(0, text.length) == 1) text.codePointAt(0) else -1

    private fun quotesOf(locale: Locale): Array<String> {
        // LocaleData is API 28, not 24 like the rest of android.icu: https://developer.android.com/reference/android/icu/util/LocaleData
        if (Build.VERSION.SDK_INT < 28) return FALLBACK_QUOTES
        return try {
            val data = LocaleData.getInstance(ULocale.forLocale(locale))
            arrayOf(
                data.getDelimiter(LocaleData.QUOTATION_START).orEmpty(),
                data.getDelimiter(LocaleData.QUOTATION_END).orEmpty(),
                data.getDelimiter(LocaleData.ALT_QUOTATION_START).orEmpty(),
                data.getDelimiter(LocaleData.ALT_QUOTATION_END).orEmpty(),
            )
        } catch (e: RuntimeException) {
            FALLBACK_QUOTES
        }
    }

    private fun currencyOf(locale: Locale): String? {
        if (locale.country.isEmpty()) return null
        return try {
            Currency.getInstance(locale)?.getSymbol(locale)
        } catch (e: RuntimeException) {
            null
        }
    }
}
