package vadiole.unicode.data.font

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset

open class UnreadableFontException(message: String, cause: Throwable? = null) : IOException(message, cause)

class NotAFontException : UnreadableFontException("not a font")

class NoCharactersException : IOException()

class FontFile private constructor(
    val name: String?,
    val family: String?,
    val style: String?,
    val isVariable: Boolean,
    val coverage: Coverage,
) {

    private class Subtable(val platform: Int, val encoding: Int)

    companion object {
        const val MAX_NAME = 64
        private const val TAG_TRUETYPE = 0x00010000
        private const val TAG_OPENTYPE = 0x4F54544F
        private const val TAG_APPLE = 0x74727565
        private const val TAG_COLLECTION = 0x74746366
        private const val TAG_CMAP = 0x636D6170
        private const val TAG_NAME = 0x6E616D65
        private const val TAG_FVAR = 0x66766172
        private const val MAX_CMAP = 8L shl 20
        private const val MAX_NAMES = 1L shl 20
        private const val MAX_CODE_POINT = 0x10FFFF
        private const val PLATFORM_UNICODE = 0
        private const val PLATFORM_MAC = 1
        private const val PLATFORM_WINDOWS = 3
        private const val ENGLISH_US = 0x409
        private val subtables = arrayOf(
            Subtable(3, 10), Subtable(0, 6), Subtable(0, 4), Subtable(3, 1),
            Subtable(0, 3), Subtable(0, 2), Subtable(0, 1), Subtable(0, 0),
        )
        private val fullNameIds = intArrayOf(4, 16, 1)
        private val familyIds = intArrayOf(16, 1)
        private val styleIds = intArrayOf(17, 2)
        private val colorTags = intArrayOf(0x43424454, 0x434F4C52, 0x73626978, 0x53564720)
        private val emojiRange = 0x1F000..0x1FAFF
        private val keycapBases = intArrayOf('#'.code, '*'.code) + IntArray(10) { '0'.code + it }

        fun read(file: File): FontFile = try {
            RandomAccessFile(file, "r").use(::read)
        } catch (e: RuntimeException) {
            throw UnreadableFontException("broken table", e)
        }

        private fun read(file: RandomAccessFile): FontFile {
            var base = 0L
            var header = table(file, 0, 12, 12)
            if (header.getInt(0) == TAG_COLLECTION) {
                if (header.uint(8) == 0L) throw UnreadableFontException("empty collection")
                base = table(file, 12, 4, 4).uint(0)
                header = table(file, base, 12, 12)
            }
            when (header.getInt(0)) {
                TAG_TRUETYPE, TAG_OPENTYPE, TAG_APPLE -> Unit
                else -> throw NotAFontException()
            }
            val count = header.ushort(4)
            val directory = table(file, base + 12, count * 16L, 0xFFFF * 16L)
            var characters: ByteBuffer? = null
            var names: ByteBuffer? = null
            var isColor = false
            var isVariable = false
            for (index in 0 until count) {
                val entry = index * 16
                val offset = directory.uint(entry + 8)
                val length = directory.uint(entry + 12)
                if (offset + length > file.length()) throw UnreadableFontException("cut off")
                when (directory.getInt(entry)) {
                    TAG_CMAP -> characters = table(file, offset, length, MAX_CMAP)
                    TAG_NAME -> names = runCatching { table(file, offset, length, MAX_NAMES) }.getOrNull()
                    TAG_FVAR -> isVariable = true
                    in colorTags -> isColor = true
                }
            }
            val all = readCoverage(characters ?: throw NoCharactersException())
            val coverage = if (isColor && all.containsAny(emojiRange)) all.without(keycapBases) else all
            if (coverage.rangeCount == 0) throw NoCharactersException()
            fun name(ids: IntArray) = names?.let { runCatching { readName(it, ids) }.getOrNull() }
            return FontFile(name(fullNameIds), name(familyIds), name(styleIds), isVariable, coverage)
        }

        private fun table(file: RandomAccessFile, offset: Long, length: Long, limit: Long): ByteBuffer {
            if (length > limit || offset + length > file.length()) throw UnreadableFontException("table out of bounds")
            val bytes = ByteArray(length.toInt())
            file.seek(offset)
            file.readFully(bytes)
            return ByteBuffer.wrap(bytes)
        }

        private fun readCoverage(table: ByteBuffer): Coverage {
            val count = table.ushort(2)
            var best = subtables.size
            var start = 0
            for (index in 0 until count) {
                val record = 4 + index * 8
                val platform = table.ushort(record)
                val encoding = table.ushort(record + 2)
                val offset = table.uint(record + 4)
                val rank = subtables.indexOfFirst { it.platform == platform && it.encoding == encoding }
                if (rank < 0 || rank >= best || offset + 2 > table.capacity()) continue
                val format = table.ushort(offset.toInt())
                if (format != 4 && format != 12) continue
                best = rank
                start = offset.toInt()
            }
            if (best == subtables.size) throw NoCharactersException()
            table.position(start)
            val subtable = table.slice()
            return if (subtable.ushort(0) == 12) readGroups(subtable) else readSegments(subtable)
        }

        private fun readGroups(table: ByteBuffer): Coverage {
            val count = table.uint(12)
            if (16 + count * 12 > table.capacity()) throw UnreadableFontException("groups out of bounds")
            val coverage = Coverage.Builder()
            for (index in 0 until count.toInt()) {
                val group = 16 + index * 12
                val first = table.uint(group)
                val last = table.uint(group + 4)
                if (last < first) throw UnreadableFontException("reversed group")
                if (first > MAX_CODE_POINT) break
                val hasNoGlyph = table.uint(group + 8) == 0L
                coverage.add(first.toInt() + if (hasNoGlyph) 1 else 0, minOf(last, MAX_CODE_POINT.toLong()).toInt())
            }
            return coverage.build()
        }

        private fun readSegments(table: ByteBuffer): Coverage {
            val size = table.ushort(6) and 1.inv()
            val lasts = 14
            val firsts = 16 + size
            val deltas = firsts + size
            val offsets = deltas + size
            if (offsets + size > table.capacity()) throw UnreadableFontException("segments out of bounds")
            val coverage = Coverage.Builder()
            var previous = -1
            for (segment in 0 until size step 2) {
                val first = table.ushort(firsts + segment)
                val last = minOf(table.ushort(lasts + segment), 0xFFFE)
                if (first > last || first <= previous) continue
                previous = last
                val delta = table.ushort(deltas + segment)
                val offset = table.ushort(offsets + segment)
                if (offset == 0) {
                    val empty = -delta and 0xFFFF
                    if (empty in first..last) {
                        coverage.add(first, empty - 1)
                        coverage.add(empty + 1, last)
                    } else {
                        coverage.add(first, last)
                    }
                    continue
                }
                for (codePoint in first..last) {
                    val position = offsets + segment + offset + (codePoint - first) * 2
                    if (position + 2 > table.capacity()) break
                    val glyph = table.ushort(position)
                    if (glyph != 0 && (glyph + delta and 0xFFFF) != 0) coverage.add(codePoint)
                }
            }
            return coverage.build()
        }

        private fun readName(table: ByteBuffer, nameIds: IntArray): String? {
            val count = table.ushort(2)
            val strings = table.ushort(4)
            var bestRank = Int.MAX_VALUE
            var best: String? = null
            for (index in 0 until count) {
                val record = 6 + index * 12
                if (record + 12 > table.capacity()) break
                val platform = table.ushort(record)
                val encoding = table.ushort(record + 2)
                val language = table.ushort(record + 4)
                val id = nameIds.indexOf(table.ushort(record + 6))
                val length = table.ushort(record + 8)
                val offset = strings + table.ushort(record + 10)
                val charset = charsetOf(platform, encoding)
                if (id < 0 || charset == null || offset + length > table.capacity()) continue
                val rank = id * 4 + when {
                    platform == PLATFORM_WINDOWS && language == ENGLISH_US -> 0
                    platform == PLATFORM_UNICODE -> 1
                    platform == PLATFORM_MAC && language == 0 -> 2
                    else -> 3
                }
                if (rank >= bestRank) continue
                val name = cleanName(String(table.array(), offset, length, charset)) ?: continue
                best = name
                bestRank = rank
            }
            return best
        }

        private fun charsetOf(platform: Int, encoding: Int): Charset? = when (platform) {
            PLATFORM_WINDOWS, PLATFORM_UNICODE -> Charsets.UTF_16BE
            PLATFORM_MAC -> if (encoding == 0) Charsets.ISO_8859_1 else null
            else -> null
        }

        fun cleanName(raw: String): String? {
            val name = StringBuilder()
            var index = 0
            while (index < raw.length) {
                val codePoint = raw.codePointAt(index)
                index += Character.charCount(codePoint)
                if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                    if (name.isNotEmpty() && name.last() != ' ') name.append(' ')
                    continue
                }
                when (Character.getType(codePoint).toByte()) {
                    Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED -> continue
                }
                if (codePoint == 0xFFFD) continue
                if (name.length + Character.charCount(codePoint) > MAX_NAME) break
                name.appendCodePoint(codePoint)
            }
            return name.toString().trim().ifEmpty { null }
        }

        private fun ByteBuffer.ushort(offset: Int) = getShort(offset).toInt() and 0xFFFF

        private fun ByteBuffer.uint(offset: Int) = getInt(offset).toLong() and 0xFFFFFFFFL
    }
}
