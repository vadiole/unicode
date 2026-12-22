package vadiole.unicode.ui.settings

import vadiole.unicode.data.config.UserConfig

object ConfigCode {
    private const val VERSION = 1
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun encode(config: UserConfig): String {
        val base = encodeBase(config)
        return if (config.isAdvancedDefault) base else base + "-" + encodeAdvanced(config)
    }

    private fun encodeAdvanced(config: UserConfig): String = encodeBits(bitsOf(config.advancedChanges()), 3)

    private fun encodeBase(config: UserConfig): String {
        val flags = booleanArrayOf(
            config.dockEnabled,
            config.topSearchEligible,
            config.searchAtTop,
            config.topSearchEverEnabled,
            config.showUnsupportedChars,
            config.recentsEnabled,
            !config.crashReportDisabled,
            config.mergedDetailsActions,
            config.centerTitle,
            config.usedCollect,
            config.usedCopy,
            config.usedFastScroll,
            config.usedPinchToZoom,
        )
        val payload = (VERSION shl 15) or bitsOf(flags)
        val check = payload % 31
        return encodeBits((payload shl 5) or check, 5)
    }

    private fun bitsOf(flags: BooleanArray): Int {
        var bits = 0
        flags.forEachIndexed { index, flag -> if (flag) bits = bits or (1 shl index) }
        return bits
    }

    private fun encodeBits(value: Int, length: Int): String {
        val chars = CharArray(length)
        for (i in 0 until length) chars[i] = ALPHABET[(value ushr ((length - 1 - i) * 5)) and 31]
        return String(chars)
    }
}
