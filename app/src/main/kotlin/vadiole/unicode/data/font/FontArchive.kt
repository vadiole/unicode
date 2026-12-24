package vadiole.unicode.data.font

import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class FontTooLargeException : IOException()

class UnsafeArchiveException(message: String) : IOException(message)

class FontArchive private constructor(val fonts: List<Entry>, val failed: Int, val hasFontFiles: Boolean) {

    class Entry(val file: File, val id: String, val font: FontFile)

    class Limits(
        val maxEntries: Int = 2000,
        val maxEntrySize: Long = MAX_FONT_SIZE,
        val maxTotalSize: Long = 512L shl 20,
    )

    private class Candidate(val entry: Entry, val rank: Int)

    private class Budget(var left: Long)

    companion object {
        const val MAX_FONT_SIZE = 64_000_000L
        private val fontExtensions = arrayOf(".ttf", ".otf", ".ttc", ".otc")
        private val regularStyles = setOf("regular", "normal", "roman")
        private val slopeWords = setOf("italic", "oblique")
        private val styleWords = setOf(
            "thin", "hairline", "light", "book", "regular", "normal", "roman", "medium", "bold", "black", "heavy",
            "extralight", "ultralight", "semilight", "demilight", "semibold", "demibold", "extrabold", "ultrabold", "extrablack", "ultrablack",
            "italic", "oblique", "condensed", "semicondensed", "extracondensed", "ultracondensed",
            "expanded", "semiexpanded", "extraexpanded", "ultraexpanded", "narrow", "wide", "compressed",
        )
        private val stylePrefixes = setOf("extra", "ultra", "semi", "demi")

        fun isArchive(header: ByteArray, size: Int): Boolean =
            size >= 4 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte() && header[2] == 3.toByte() && header[3] == 4.toByte()

        fun read(input: InputStream, directory: File, prefix: String, limits: Limits = Limits(), check: () -> Unit = {}): FontArchive {
            val groups = LinkedHashMap<String, Candidate>()
            val budget = Budget(limits.maxTotalSize)
            val buffer = ByteArray(1 shl 16)
            var failed = 0
            var count = 0
            var hasFontFiles = false
            try {
                val zip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) ZipInputStream(input, StandardCharsets.ISO_8859_1) else ZipInputStream(input)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    check()
                    if (++count > limits.maxEntries) throw UnsafeArchiveException("too many entries")
                    val path = entry.name
                    if (isUnsafe(path)) throw UnsafeArchiveException("unsafe path")
                    if (entry.isDirectory || !isFontPath(path)) {
                        drain(zip, null, null, limits.maxEntrySize, budget, buffer, check)
                        continue
                    }
                    hasFontFiles = true
                    val file = File(directory, "$prefix$count")
                    val digest = MessageDigest.getInstance("SHA-256")
                    try {
                        file.outputStream().use { drain(zip, it, digest, limits.maxEntrySize, budget, buffer, check) }
                    } catch (e: FontTooLargeException) {
                        file.delete()
                        drain(zip, null, null, limits.maxEntrySize, budget, buffer, check)
                        failed++
                        continue
                    } catch (e: Throwable) {
                        file.delete()
                        throw e
                    }
                    val candidate = try {
                        val id = idOf(digest)
                        val font = FontFile.read(file)
                        if (groups.values.any { it.entry.id == id }) null else Candidate(Entry(file, id, font), rank(font))
                    } catch (e: IOException) {
                        failed++
                        null
                    }
                    if (candidate == null) {
                        file.delete()
                        continue
                    }
                    val key = familyKey(candidate.entry.font.family ?: candidate.entry.font.name ?: path.substringAfterLast('/'))
                    val best = groups[key]
                    if (best == null || candidate.rank < best.rank) {
                        best?.entry?.file?.delete()
                        groups[key] = candidate
                    } else {
                        file.delete()
                    }
                }
            } catch (e: IOException) {
                if (e is UnsafeArchiveException && hasFontFiles) {
                    for (candidate in groups.values) candidate.entry.file.delete()
                    throw e
                }
                if (hasFontFiles) failed++
            } catch (e: Throwable) {
                for (candidate in groups.values) candidate.entry.file.delete()
                throw e
            }
            return FontArchive(groups.values.map { it.entry }, failed, hasFontFiles)
        }

        fun copy(input: InputStream, output: OutputStream, maxSize: Long, check: () -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            drain(input, output, digest, maxSize, Budget(maxSize), ByteArray(1 shl 16), check)
            return idOf(digest)
        }

        private fun drain(input: InputStream, output: OutputStream?, digest: MessageDigest?, maxSize: Long, budget: Budget, buffer: ByteArray, check: () -> Unit) {
            var size = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                check()
                budget.left -= read
                if (budget.left < 0) throw UnsafeArchiveException("too large")
                size += read
                if (output == null) continue
                if (size > maxSize) throw FontTooLargeException()
                digest?.update(buffer, 0, read)
                output.write(buffer, 0, read)
            }
        }

        private fun idOf(digest: MessageDigest) = digest.digest().take(8).joinToString("") { "%02x".format(it) }

        private fun isUnsafe(path: String): Boolean {
            if (path.isEmpty() || path.startsWith('/') || path.startsWith('\\') || path.indexOf('\u0000') >= 0) return true
            if (path.length > 1 && path[1] == ':') return true
            return path.split('/', '\\').any { it == ".." }
        }

        private fun isFontPath(path: String): Boolean {
            val segments = path.split('/', '\\')
            if (segments.any { it == "__MACOSX" } || segments.last().startsWith("._")) return false
            val name = segments.last().lowercase()
            return fontExtensions.any { name.endsWith(it) }
        }

        private fun words(name: String) = name.lowercase().split(' ', '-', '_').filter { it.isNotEmpty() }

        fun familyKey(family: String): String {
            val words = words(family).toMutableList()
            while (words.size > 1 && words.last() in styleWords) {
                words.removeAt(words.lastIndex)
                if (words.size > 1 && words.last() in stylePrefixes) words.removeAt(words.lastIndex)
            }
            return words.joinToString(" ")
        }

        private fun rank(font: FontFile): Int {
            val style = words(font.style.orEmpty())
            val isUpright = style.none { it in slopeWords }
            val isRegular = style.size == 1 && style[0] in regularStyles || style.isEmpty()
            val family = font.family
            val isBase = family == null || familyKey(family) == words(family).joinToString(" ")
            return when {
                !font.isVariable && isRegular && isBase -> 0
                font.isVariable && isUpright -> 1
                !font.isVariable && isRegular -> 2
                font.isVariable -> 3
                else -> 4
            }
        }
    }
}
