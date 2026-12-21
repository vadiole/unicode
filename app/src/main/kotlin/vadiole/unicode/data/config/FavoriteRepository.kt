package vadiole.unicode.data.config

import android.content.Context
import android.util.Log
import vadiole.unicode.BuildConfig
import vadiole.unicode.data.CodePoint

enum class FavoriteToggle { NONE, ADDED, REMOVED, FULL }

class FavoriteRepository(context: Context) {

    fun interface Listener {
        fun onFavoritesChanged()
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var decoded: FavoriteList? = null
    private val listeners = ArrayList<Listener>()

    var taught: Boolean
        get() = prefs.getBoolean(KEY_TAUGHT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TAUGHT, value).apply()
        }

    val hintDays: Int
        get() = prefs.getInt(KEY_HINT_DAYS, 0)

    fun countHintDay(day: Long) {
        if (prefs.getLong(KEY_HINT_DAY, -1L) == day) return
        prefs.edit().putLong(KEY_HINT_DAY, day).putInt(KEY_HINT_DAYS, hintDays + 1).apply()
    }

    val size: Int
        get() = list().size

    fun load() {
        list()
    }

    fun entries(): List<String> = list().entries()

    fun codePoints(): IntArray = list().codePoints()

    fun sortedCodePoints(): IntArray = list().sortedCodePoints()

    fun contains(codePoint: Int): Boolean = list().contains(codePoint)

    fun contains(codePoint: CodePoint): Boolean = list().contains(codePoint.value)

    fun indexOf(text: String): Int = list().indexOf(text)

    fun add(codePoint: CodePoint): Int = add(codePoint.char)

    fun add(text: String): Int = list().add(text).also { if (it >= 0) changed() }

    fun remove(codePoint: CodePoint): Int = remove(codePoint.char)

    fun remove(text: String): Int = list().remove(text).also { if (it >= 0) changed() }

    fun insert(text: String, index: Int): Int = list().insert(text, index).also { if (it >= 0) changed() }

    fun toggle(text: String): FavoriteToggle = when {
        indexOf(text) >= 0 -> if (remove(text) >= 0) FavoriteToggle.REMOVED else FavoriteToggle.NONE
        add(text) == FavoriteList.FULL -> FavoriteToggle.FULL
        else -> FavoriteToggle.ADDED
    }

    fun move(from: Int, to: Int) {
        if (list().move(from, to)) changed()
    }

    fun replaceAll(raw: String) {
        decoded = decode(raw)
        changed()
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun list(): FavoriteList = decoded ?: decode(prefs.getString(KEY_FAVORITES, null)).also { decoded = it }

    private fun decode(raw: String?): FavoriteList {
        val result = FavoriteList.decode(raw)
        if (BuildConfig.DEBUG && result.dropped > 0) Log.w(TAG, "dropped ${result.dropped} unreadable or extra favorites")
        return result.list
    }

    private fun changed() {
        prefs.edit().putString(KEY_FAVORITES, list().encode()).putInt(KEY_VERSION, FORMAT_VERSION).apply()
        for (listener in listeners.toTypedArray()) listener.onFavoritesChanged()
    }

    private companion object {
        const val TAG = "Favorites"
        const val PREFS_NAME = "favorites"
        const val KEY_FAVORITES = "favorites"
        const val KEY_VERSION = "version"
        const val KEY_TAUGHT = "taught"
        const val KEY_HINT_DAY = "hintDay"
        const val KEY_HINT_DAYS = "hintDays"
        const val FORMAT_VERSION = 1
    }
}
