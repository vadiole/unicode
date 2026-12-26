package vadiole.unicode.data.config

import android.content.Context
import java.io.File
import vadiole.unicode.InstallSource

class UserConfig(context: Context) {
    companion object {
        private const val key_showUnsupportedChars = "showUnsupportedChars"
        private const val key_firstCrashReport = "firstCrashReport"
        private const val key_crashReportDisabled = "crashReportDisabled"
        private const val key_usedPinchToZoom = "usedPinchToZoom"
        private const val key_usedFastScroll = "usedFastScroll"
        private const val key_collected = "collected"
        private const val key_usedCollect = "usedCollect"
        private const val key_usedCopy = "usedCopy"
        private const val key_recentsEnabled = "recentsEnabled"
        private const val key_dockEnabled = "dockEnabled"
        private const val key_centerTitle = "centerTitle"
        private const val key_mergedDetailsActions = "mergedDetailsActions"
        private const val key_topSearchEligible = "topSearchEligible"
        private const val key_searchAtTop = "searchAtTop"
        private const val key_topSearchEverEnabled = "topSearchEverEnabled"
        private const val key_tableScrollCodePoint = "tableScrollCodePoint"
        private const val key_tableScrollOffset = "tableScrollOffset"
        private const val key_dockScroll = "dockScroll"
        private const val key_tableCharacterScale = "tableCharacterScale"
        private const val key_enlargeSmallChars = "enlargeSmallChars"
        private const val key_characterFonts = "characterFonts"
        private const val key_removedFont = "removedFont"
        private const val key_keyboardStyle = "keyboardStyle"
        private const val key_keyboardUsed = "keyboardUsed"
        private const val key_keyboardLessons = "keyboardLessons"
        private const val key_keyboardRowsPortrait = "keyboardRowsPortrait"
        private const val key_keyboardRowsLandscape = "keyboardRowsLandscape"
        private const val key_keyboardVibration = "keyboardVibration"
        private const val key_keyboardVibrationStrength = "keyboardVibrationStrength"
        private const val key_tableZoomStep = "tableZoomStep"
        private const val key_searchEnabled = "searchEnabled"
        private const val key_blockPickerEnabled = "blockPickerEnabled"
        private const val key_blockSearchEnabled = "blockSearchEnabled"
        private const val key_recentsShown = "recentsShown"
        private const val key_favoritesEnabled = "favoritesEnabled"
        private const val key_favoritesInTable = "favoritesInTable"
        private const val key_fastScrollEnabled = "fastScrollEnabled"
        private const val key_tableZoomEnabled = "tableZoomEnabled"
        private const val key_blockDividersEnabled = "blockDividersEnabled"
        private const val key_tapCopies = "tapCopies"
        private const val key_detailsZoomEnabled = "detailsZoomEnabled"
        private const val key_hapticsEnabled = "hapticsEnabled"
        private const val key_keyboardEnabled = "keyboardEnabled"
        private const val key_keyboardSuggestions = "keyboardSuggestions"
        private const val key_keyboardPopups = "keyboardPopups"
        private const val key_keyboardSpaceCursor = "keyboardSpaceCursor"

        val characterScales = 0.75f..2f
        val allCharacterScales = 0.25f..5f
    }

    private val sharedPreferences = context.getSharedPreferences("unicode", Context.MODE_PRIVATE)
    private val editor = sharedPreferences.edit()

    init {
        if (!sharedPreferences.contains(key_dockEnabled) || !sharedPreferences.contains(key_centerTitle) ||
            !sharedPreferences.contains(key_mergedDetailsActions) || !sharedPreferences.contains(key_topSearchEligible)
        ) {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val isUpdate = info.firstInstallTime != info.lastUpdateTime
            if (!sharedPreferences.contains(key_dockEnabled)) editor.putBoolean(key_dockEnabled, !isUpdate)
            if (!sharedPreferences.contains(key_centerTitle)) editor.putBoolean(key_centerTitle, isUpdate)
            if (!sharedPreferences.contains(key_mergedDetailsActions)) editor.putBoolean(key_mergedDetailsActions, !isUpdate)
            if (!sharedPreferences.contains(key_topSearchEligible)) {
                editor.putBoolean(key_topSearchEligible, sharedPreferences.getBoolean(key_centerTitle, isUpdate))
            }
            editor.apply()
        }
    }

    val topSearchEligible: Boolean
        get() = sharedPreferences.getBoolean(key_topSearchEligible, false)

    // Retained to retire top search later only for users who never enabled it.
    val topSearchEverEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_topSearchEverEnabled, false)

    var searchAtTop: Boolean
        get() = topSearchEligible && sharedPreferences.getBoolean(key_searchAtTop, false)
        set(value) {
            if (!topSearchEligible) return
            editor.putBoolean(key_searchAtTop, value)
            if (value) editor.putBoolean(key_topSearchEverEnabled, true)
            editor.apply()
        }

    val mergedDetailsActions: Boolean
        get() = sharedPreferences.getBoolean(key_mergedDetailsActions, false)

    val centerTitle: Boolean
        get() = sharedPreferences.getBoolean(key_centerTitle, false)

    var showUnsupportedChars: Boolean
        get() = sharedPreferences.getBoolean(key_showUnsupportedChars, false)
        set(value) = editor.putBoolean(key_showUnsupportedChars, value).apply()

    private val crashFlags = File(context.filesDir, "crash")

    var firstCrashReport: Boolean
        get() = readCrashFlag(key_firstCrashReport, true)
        set(value) = writeCrashFlag(key_firstCrashReport, value)

    var crashReportDisabled: Boolean
        get() = readCrashFlag(key_crashReportDisabled, false)
        set(value) = writeCrashFlag(key_crashReportDisabled, value)

    var crashReportsEnabled: Boolean
        get() = !crashReportDisabled
        set(value) {
            crashReportDisabled = !value
        }

    val canReportCrashes: Boolean by lazy { !InstallSource.isGooglePlay(context.applicationContext) }

    val reportsCrashes: Boolean
        get() = canReportCrashes && crashReportsEnabled

    private fun readCrashFlag(key: String, default: Boolean): Boolean {
        val file = File(crashFlags, key)
        if (!file.exists()) return sharedPreferences.getBoolean(key, default)
        return runCatching { file.readText() == "1" }.getOrDefault(default)
    }

    private fun writeCrashFlag(key: String, value: Boolean) {
        runCatching {
            crashFlags.mkdirs()
            File(crashFlags, key).writeText(if (value) "1" else "0")
        }
    }

    var usedPinchToZoom: Boolean
        get() = sharedPreferences.getBoolean(key_usedPinchToZoom, false)
        set(value) = editor.putBoolean(key_usedPinchToZoom, value).apply()

    var usedFastScroll: Boolean
        get() = sharedPreferences.getBoolean(key_usedFastScroll, false)
        set(value) = editor.putBoolean(key_usedFastScroll, value).apply()

    var collected: String
        get() = sharedPreferences.getString(key_collected, "") ?: ""
        set(value) = editor.putString(key_collected, value).apply()

    var usedCollect: Boolean
        get() = sharedPreferences.getBoolean(key_usedCollect, false)
        set(value) = editor.putBoolean(key_usedCollect, value).apply()

    var usedCopy: Boolean
        get() = sharedPreferences.getBoolean(key_usedCopy, false)
        set(value) = editor.putBoolean(key_usedCopy, value).apply()

    var recentsEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_recentsEnabled, true)
        set(value) = editor.putBoolean(key_recentsEnabled, value).apply()

    var recentsShown: Boolean
        get() = sharedPreferences.getBoolean(key_recentsShown, true)
        set(value) = editor.putBoolean(key_recentsShown, value).apply()

    val recentsActive: Boolean
        get() = recentsShown && recentsEnabled

    var tableCharacterScale: Float
        get() = sharedPreferences.getFloat(key_tableCharacterScale, 1f).coerceIn(allCharacterScales)
        set(value) = editor.putFloat(key_tableCharacterScale, value).apply()

    val keyboardCharacterScale: Float
        get() = tableCharacterScale.coerceIn(characterScales)

    var enlargeSmallChars: Boolean
        get() = sharedPreferences.getBoolean(key_enlargeSmallChars, false)
        set(value) = editor.putBoolean(key_enlargeSmallChars, value).apply()

    var characterFonts: String?
        get() = sharedPreferences.getString(key_characterFonts, null)
        set(value) = editor.putString(key_characterFonts, value).apply()

    var removedFont: String?
        get() = sharedPreferences.getString(key_removedFont, null)
        set(value) = editor.putString(key_removedFont, value).apply()

    var keyboardStyle: String
        get() = sharedPreferences.getString(key_keyboardStyle, "bold") ?: "bold"
        set(value) = editor.putString(key_keyboardStyle, value).apply()

    var keyboardUsed: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardUsed, false)
        set(value) = editor.putBoolean(key_keyboardUsed, value).apply()

    var keyboardLessons: Int
        get() = sharedPreferences.getInt(key_keyboardLessons, 0)
        set(value) = editor.putInt(key_keyboardLessons, value).apply()

    var keyboardRowsPortrait: Int
        get() = sharedPreferences.getInt(key_keyboardRowsPortrait, 0)
        set(value) = editor.putInt(key_keyboardRowsPortrait, value).apply()

    var keyboardRowsLandscape: Int
        get() = sharedPreferences.getInt(key_keyboardRowsLandscape, 0)
        set(value) = editor.putInt(key_keyboardRowsLandscape, value).apply()

    var keyboardVibration: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardVibration, true)
        set(value) = editor.putBoolean(key_keyboardVibration, value).apply()

    var keyboardVibrationStrength: Float
        get() = sharedPreferences.getFloat(key_keyboardVibrationStrength, -1f)
        set(value) = editor.putFloat(key_keyboardVibrationStrength, value).apply()

    var dockEnabled: Boolean
        get() = !tapCopies && sharedPreferences.getBoolean(key_dockEnabled, true)
        set(value) {
            editor.putBoolean(key_dockEnabled, value)
            if (value) editor.putBoolean(key_tapCopies, false)
            editor.apply()
        }

    var tableScrollCodePoint: Int
        get() = sharedPreferences.getInt(key_tableScrollCodePoint, -1)
        set(value) = editor.putInt(key_tableScrollCodePoint, value).apply()

    var tableScrollOffset: Int
        get() = sharedPreferences.getInt(key_tableScrollOffset, 0)
        set(value) = editor.putInt(key_tableScrollOffset, value).apply()

    var tableZoomStep: Int
        get() = sharedPreferences.getInt(key_tableZoomStep, 0)
        set(value) = editor.putInt(key_tableZoomStep, value).apply()

    var dockScroll: Int
        get() = sharedPreferences.getInt(key_dockScroll, -1)
        set(value) = editor.putInt(key_dockScroll, value).apply()

    var searchEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_searchEnabled, true)
        set(value) = editor.putBoolean(key_searchEnabled, value).apply()

    var blockPickerEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_blockPickerEnabled, true)
        set(value) = editor.putBoolean(key_blockPickerEnabled, value).apply()

    var favoritesEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_favoritesEnabled, true)
        set(value) = editor.putBoolean(key_favoritesEnabled, value).apply()

    var favoritesInTable: Boolean
        get() = sharedPreferences.getBoolean(key_favoritesInTable, true)
        set(value) = editor.putBoolean(key_favoritesInTable, value).apply()

    var fastScrollEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_fastScrollEnabled, true)
        set(value) = editor.putBoolean(key_fastScrollEnabled, value).apply()

    var tableZoomEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_tableZoomEnabled, true)
        set(value) = editor.putBoolean(key_tableZoomEnabled, value).apply()

    var blockDividersEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_blockDividersEnabled, true)
        set(value) = editor.putBoolean(key_blockDividersEnabled, value).apply()

    var tapCopies: Boolean
        get() = sharedPreferences.getBoolean(key_tapCopies, false)
        set(value) = editor.putBoolean(key_tapCopies, value).apply()

    var detailsZoomEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_detailsZoomEnabled, true)
        set(value) = editor.putBoolean(key_detailsZoomEnabled, value).apply()

    var hapticsEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_hapticsEnabled, true)
        set(value) = editor.putBoolean(key_hapticsEnabled, value).apply()

    var keyboardEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardEnabled, true)
        set(value) = editor.putBoolean(key_keyboardEnabled, value).apply()

    var keyboardSuggestions: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardSuggestions, recentsEnabled)
        set(value) = editor.putBoolean(key_keyboardSuggestions, value).apply()

    var keyboardPopups: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardPopups, true)
        set(value) = editor.putBoolean(key_keyboardPopups, value).apply()

    var blockSearchEnabled: Boolean
        get() = sharedPreferences.getBoolean(key_blockSearchEnabled, true)
        set(value) = editor.putBoolean(key_blockSearchEnabled, value).apply()

    var keyboardSpaceCursor: Boolean
        get() = sharedPreferences.getBoolean(key_keyboardSpaceCursor, true)
        set(value) = editor.putBoolean(key_keyboardSpaceCursor, value).apply()

    val isAdvancedDefault: Boolean
        get() = advancedChanges().none { it }

    fun advancedChanges(): BooleanArray = booleanArrayOf(
        !searchEnabled,
        !blockPickerEnabled,
        !recentsShown,
        !favoritesEnabled,
        !favoritesInTable,
        !tableZoomEnabled,
        tableZoomStep != 0,
        tableCharacterScale != 1f,
        !blockDividersEnabled,
        !fastScrollEnabled,
        showUnsupportedChars,
        tapCopies,
        !detailsZoomEnabled,
        !hapticsEnabled,
        !keyboardEnabled,
        keyboardSuggestions != recentsEnabled,
        !keyboardPopups,
        !keyboardSpaceCursor,
        canReportCrashes && !crashReportsEnabled,
        !blockSearchEnabled,
    )

    fun resetAdvanced() {
        if (canReportCrashes && !crashReportsEnabled) crashReportsEnabled = true
        editor
            .remove(key_searchEnabled)
            .remove(key_blockPickerEnabled)
            .remove(key_blockSearchEnabled)
            .remove(key_recentsShown)
            .remove(key_favoritesEnabled)
            .remove(key_favoritesInTable)
            .remove(key_tableZoomEnabled)
            .remove(key_tableZoomStep)
            .remove(key_tableCharacterScale)
            .remove(key_blockDividersEnabled)
            .remove(key_fastScrollEnabled)
            .remove(key_showUnsupportedChars)
            .remove(key_tapCopies)
            .remove(key_detailsZoomEnabled)
            .remove(key_hapticsEnabled)
            .remove(key_keyboardEnabled)
            .remove(key_keyboardSuggestions)
            .remove(key_keyboardPopups)
            .remove(key_keyboardSpaceCursor)
            .apply()
    }
}
