package vadiole.unicode.data.config

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray

class RecentRepository(private val context: Context, private val userConfig: UserConfig) {

    companion object {
        private const val PREFS_NAME = "recents"
        private const val KEY_RECENTS = "recents"
        private const val MAX_RECENTS = 200
        private const val FLUSH_DELAY_MS = 2_000L
    }

    private var sharedPreferences: SharedPreferences? = null
    private var loaded = false
    private val recents: MutableList<Int> = mutableListOf()
    private var dirty = false
    private val handler = Handler(Looper.getMainLooper())
    private val flushRunnable = Runnable { flush() }

    fun load() {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sharedPreferences = prefs
        val raw = prefs.getString(KEY_RECENTS, null)
        if (!raw.isNullOrEmpty()) {
            try {
                raw.split(',').mapTo(recents) { it.toInt() }
            } catch (_: NumberFormatException) {
                // corrupted data, start fresh
            }
        }
    }

    fun record(codePoint: CodePoint) {
        if (!userConfig.recentsEnabled) return
        if (!loaded) load()
        recents.remove(codePoint.value)
        recents.add(0, codePoint.value)
        if (recents.size > MAX_RECENTS) {
            recents.removeAt(recents.size - 1)
        }
        dirty = true
        handler.removeCallbacks(flushRunnable)
        handler.postDelayed(flushRunnable, FLUSH_DELAY_MS)
    }

    fun flush(sync: Boolean = false) {
        if (!dirty) return
        saveToDisk(sync)
    }

    fun getRecents(): CodePointArray {
        if (!userConfig.recentsEnabled) return CodePointArray(0)
        if (!loaded) load()
        return CodePointArray(recents.size) { index -> CodePoint(recents[index]) }
    }

    fun clear() {
        if (!loaded) load()
        recents.clear()
        saveToDisk()
    }

    @SuppressLint("ApplySharedPref")
    private fun saveToDisk(sync: Boolean = false) {
        dirty = false
        handler.removeCallbacks(flushRunnable)
        val raw = recents.joinToString(",")
        val editor = sharedPreferences?.edit()?.putString(KEY_RECENTS, raw) ?: return
        if (sync) editor.commit() else editor.apply()
    }
}
