package vadiole.unicode.data.font

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class Table(val tag: String, val data: ByteArray)

    private class Segment(val first: Int, val last: Int, val glyphs: IntArray? = null)

    private fun font(vararg tables: Table, numTables: Int = tables.size): ByteArray {
        val header = 12 + 16 * tables.size
        val out = ByteBuffer.allocate(header + tables.sumOf { (it.data.size + 3) / 4 * 4 })
        out.putInt(0x00010000).putShort(numTables.toShort()).putShort(0).putShort(0).putShort(0)
        var offset = header
        for (table in tables) {
            out.put(table.tag.toByteArray(Charsets.US_ASCII)).putInt(0).putInt(offset).putInt(table.data.size)
            offset += (table.data.size + 3) / 4 * 4
        }
        for (table in tables) out.put(table.data).position((out.position() + 3) / 4 * 4)
        return out.array()
    }

    private fun cmap(vararg subtables: Pair<Int, ByteArray>): Table {
        val header = 4 + 8 * subtables.size
        val out = ByteBuffer.allocate(header + subtables.sumOf { it.second.size })
        out.putShort(0).putShort(subtables.size.toShort())
        var offset = header
        for ((encoding, data) in subtables) {
            out.putShort(3).putShort(encoding.toShort()).putInt(offset)
            offset += data.size
        }
        for ((_, data) in subtables) out.put(data)
        return Table("cmap", out.array())
    }

    private fun format12(vararg groups: IntArray, count: Int = groups.size): Pair<Int, ByteArray> {
        val out = ByteBuffer.allocate(16 + 12 * groups.size)
        out.putShort(12).putShort(0).putInt(16 + 12 * groups.size).putInt(0).putInt(count)
        for (group in groups) out.putInt(group[0]).putInt(group[1]).putInt(group.getOrElse(2) { 1 })
        return 10 to out.array()
    }

    private fun format4(vararg segments: Segment): Pair<Int, ByteArray> {
        val all = segments.toList() + Segment(0xFFFF, 0xFFFF)
        val size = all.size * 2
        val glyphs = all.flatMap { it.glyphs?.toList() ?: emptyList() }
        val out = ByteBuffer.allocate(16 + size * 4 + glyphs.size * 2)
        out.putShort(4).putShort(out.capacity().toShort()).putShort(0).putShort(size.toShort()).putShort(0).putShort(0).putShort(0)
        for (segment in all) out.putShort(segment.last.toShort())
        out.putShort(0)
        for (segment in all) out.putShort(segment.first.toShort())
        for (segment in all) out.putShort(if (segment.glyphs == null) 1 else 0)
        var glyphIndex = 0
        for ((index, segment) in all.withIndex()) {
            if (segment.glyphs == null) {
                out.putShort(0)
            } else {
                out.putShort((size - index * 2 + glyphIndex * 2).toShort())
                glyphIndex += segment.glyphs.size
            }
        }
        for (glyph in glyphs) out.putShort(glyph.toShort())
        return 1 to out.array()
    }

    private fun write(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    private fun read(bytes: ByteArray) = FontFile.read(write(bytes))

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            assertTrue("expected ${T::class.simpleName}, got $e", e is T)
            return
        }
        throw AssertionError("expected ${T::class.simpleName}")
    }

    private val keycapBases = intArrayOf('#'.code, '*'.code) + IntArray(10) { '0'.code + it }

    private fun keycapFont(vararg extra: Table) = font(
        cmap(format12(intArrayOf(0x23, 0x23), intArrayOf(0x2A, 0x2A), intArrayOf(0x30, 0x39), intArrayOf(0x41, 0x5A), intArrayOf(0x20E3, 0x20E3), intArrayOf(0x1F600, 0x1F64F))),
        *extra,
    )

    @Test
    fun readsGroupsOfFormat12() {
        val coverage = read(font(cmap(format12(intArrayOf(0x41, 0x5A), intArrayOf(0x100, 0x105, 0), intArrayOf(0x1F600, 0x1F64F))))).coverage
        assertTrue(coverage.contains(0x41))
        assertTrue(coverage.contains(0x5A))
        assertFalse(coverage.contains(0x5B))
        assertFalse(coverage.contains(0x100))
        assertTrue(coverage.contains(0x101))
        assertTrue(coverage.contains(0x1F600))
        assertTrue(coverage.contains(0x1F64F))
        assertFalse(coverage.contains(0x1F650))
    }

    @Test
    fun readsSegmentsOfFormat4() {
        val coverage = read(font(cmap(format4(Segment(0x20, 0x7E), Segment(0x400, 0x402, intArrayOf(5, 0, 7)))))).coverage
        assertTrue(coverage.contains(0x20))
        assertTrue(coverage.contains(0x7E))
        assertFalse(coverage.contains(0x7F))
        assertTrue(coverage.contains(0x400))
        assertFalse(coverage.contains(0x401))
        assertTrue(coverage.contains(0x402))
        assertFalse(coverage.contains(0xFFFF))
    }

    @Test
    fun prefersFormat12OverFormat4() {
        val coverage = read(font(cmap(format4(Segment(0x41, 0x5A)), format12(intArrayOf(0x41, 0x5A), intArrayOf(0x1F600, 0x1F600))))).coverage
        assertTrue(coverage.contains(0x1F600))
    }

    @Test
    fun readsTheName() {
        val name = "Test Sans".toByteArray(Charsets.UTF_16BE)
        val names = ByteBuffer.allocate(6 + 12 + name.size).apply {
            putShort(0).putShort(1).putShort(18)
            putShort(3).putShort(1).putShort(0x409).putShort(4).putShort(name.size.toShort()).putShort(0)
            put(name)
        }.array()
        assertEquals("Test Sans", read(font(cmap(format12(intArrayOf(0x41, 0x5A))), Table("name", names))).name)
    }

    @Test
    fun rejectsFilesThatAreNotFonts() {
        assertThrows<UnreadableFontException> { read(ByteArray(64) { it.toByte() }) }
        assertThrows<UnreadableFontException> { read(ByteArray(4)) }
        assertThrows<UnreadableFontException> { read(ByteArray(0)) }
    }

    @Test
    fun rejectsCutOffFiles() {
        val whole = font(cmap(format12(intArrayOf(0x41, 0x5A), intArrayOf(0x1F600, 0x1F64F))))
        for (size in intArrayOf(8, 20, 30, whole.size - 4)) {
            assertThrows<UnreadableFontException> { read(whole.copyOf(size)) }
        }
    }

    @Test
    fun rejectsBrokenTables() {
        assertThrows<UnreadableFontException> { read(font(cmap(format12(intArrayOf(0x41, 0x5A))), numTables = 40)) }
        assertThrows<UnreadableFontException> { read(font(cmap(format12(intArrayOf(0x41, 0x5A), count = 1000)))) }
        assertThrows<UnreadableFontException> { read(font(cmap(format12(intArrayOf(0x5A, 0x41))))) }
        assertThrows<UnreadableFontException> { read(font(cmap(format12(intArrayOf(0x50, 0x5A), intArrayOf(0x41, 0x45))))) }
    }

    @Test
    fun rejectsFontsWithoutCharacters() {
        assertThrows<NoCharactersException> { read(font(Table("head", ByteArray(54)))) }
        assertThrows<NoCharactersException> { read(font(cmap())) }
        assertThrows<NoCharactersException> { read(font(cmap(format12()))) }
    }

    @Test
    fun rejectsACharacterMapOverTheSizeBound() {
        val limit = 8 shl 20
        val file = folder.newFile()
        RandomAccessFile(file, "rw").use {
            it.write(font(Table("cmap", ByteArray(4))))
            it.seek(12 + 12)
            it.writeInt(limit + 1)
            it.setLength(28L + limit + 1)
        }
        assertThrows<UnreadableFontException> { FontFile.read(file) }
    }

    @Test
    fun colorEmojiFontsLeaveOutKeycapBases() {
        for (tag in listOf("CBDT", "COLR", "sbix", "SVG ")) {
            val coverage = read(keycapFont(Table(tag, ByteArray(8)))).coverage
            for (codePoint in keycapBases) assertFalse("$tag ${codePoint.toChar()}", coverage.contains(codePoint))
            assertTrue(tag, coverage.contains(0x41))
            assertTrue(tag, coverage.contains(0x20E3))
            assertTrue(tag, coverage.contains(0x1F600))
        }
    }

    @Test
    fun otherFontsKeepKeycapBases() {
        val plain = read(keycapFont()).coverage
        val colorText = read(font(cmap(format12(intArrayOf(0x23, 0x23), intArrayOf(0x30, 0x39), intArrayOf(0x41, 0x5A))), Table("COLR", ByteArray(8)))).coverage
        for (codePoint in keycapBases) assertTrue(plain.contains(codePoint))
        for (codePoint in intArrayOf(0x23, 0x30, 0x39)) assertTrue(colorText.contains(codePoint))
    }

    private fun names(vararg records: Pair<Int, String>): Table {
        val strings = records.map { it.second.toByteArray(Charsets.UTF_16BE) }
        val header = 6 + 12 * records.size
        val out = ByteBuffer.allocate(header + strings.sumOf { it.size })
        out.putShort(0).putShort(records.size.toShort()).putShort(header.toShort())
        var offset = 0
        for ((index, record) in records.withIndex()) {
            out.putShort(3).putShort(1).putShort(0x409).putShort(record.first.toShort()).putShort(strings[index].size.toShort()).putShort(offset.toShort())
            offset += strings[index].size
        }
        for (string in strings) out.put(string)
        return Table("name", out.array())
    }

    private fun face(family: String, style: String, marker: Int, isVariable: Boolean = false, typographic: Pair<String, String>? = null): ByteArray {
        val records = mutableListOf(1 to family, 2 to style, 4 to "$family $style")
        if (typographic != null) records += listOf(16 to typographic.first, 17 to typographic.second)
        val tables = mutableListOf(cmap(format12(intArrayOf(0x41, 0x5A), intArrayOf(marker, marker))), names(*records.toTypedArray()))
        if (isVariable) tables += Table("fvar", ByteArray(16))
        return font(*tables.toTypedArray())
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun archive(bytes: ByteArray, limits: FontArchive.Limits = FontArchive.Limits()): FontArchive =
        FontArchive.read(ByteArrayInputStream(bytes), folder.root, "test-", limits)

    private fun FontArchive.markers() = fonts.map { entry -> (0xE000..0xE0FF).first { entry.font.coverage.contains(it) } }

    @Test
    fun readsFamilyStyleAndVariation() {
        val font = read(face("Test Sans", "Bold", 0xE000, isVariable = true, typographic = "Test" to "Sans Bold"))
        assertEquals("Test", font.family)
        assertEquals("Sans Bold", font.style)
        assertEquals("Test Sans Bold", font.name)
        assertTrue(font.isVariable)
        assertFalse(read(face("Test Sans", "Bold", 0xE000)).isVariable)
    }

    @Test
    fun recognizesArchives() {
        val bytes = zip("a.txt" to ByteArray(1))
        assertTrue(FontArchive.isArchive(bytes, 4))
        assertFalse(FontArchive.isArchive(face("Test", "Regular", 0xE000), 4))
        assertFalse(FontArchive.isArchive(bytes, 3))
    }

    @Test
    fun archiveGivesTheRegularOfEachFamily() {
        val result = archive(zip(
            "OFL.txt" to ByteArray(100),
            "TestSans-VariableFont_wght.ttf" to face("Test Sans", "Regular", 0xE001, isVariable = true),
            "TestSans-Italic-VariableFont_wght.ttf" to face("Test Sans", "Italic", 0xE002, isVariable = true),
            "static/TestSans-Bold.ttf" to face("Test Sans", "Bold", 0xE003),
            "static/TestSans-Thin.ttf" to face("Test Sans Thin", "Regular", 0xE004, typographic = "Test Sans" to "Thin"),
            "static/TestSans_Condensed-Regular.ttf" to face("Test Sans Condensed", "Regular", 0xE005),
            "static/TestSans-Regular.ttf" to face("Test Sans", "Regular", 0xE006),
            "static/TestSans-ExtraBold.ttf" to face("Test Sans ExtraBold", "Regular", 0xE007),
            "TestSansRunic-Bold.ttf" to face("Test Sans Runic", "Bold", 0xE008),
            "TestSansRunic-Regular.otf" to face("Test Sans Runic", "Regular", 0xE009),
        ))
        assertEquals(listOf(0xE006, 0xE009), result.markers())
        assertEquals(0, result.failed)
        assertEquals(listOf("test-7", "test-10"), result.fonts.map { it.file.name })
        assertEquals(setOf("test-7", "test-10"), folder.root.list()!!.filter { it.startsWith("test-") }.toSet())
    }

    @Test
    fun archiveFallsBackToTheVariableFontThenTheFirstFace() {
        val variable = archive(zip(
            "static/TestSans-Bold.ttf" to face("Test Sans", "Bold", 0xE001),
            "TestSans-Italic-VariableFont_wght.ttf" to face("Test Sans", "Italic", 0xE002, isVariable = true),
            "TestSans-VariableFont_wght.ttf" to face("Test Sans", "Regular", 0xE003, isVariable = true),
            "static/TestSans_Condensed-Regular.ttf" to face("Test Sans Condensed", "Regular", 0xE004),
        ))
        assertEquals(listOf(0xE003), variable.markers())
        val first = archive(zip(
            "TestSans-Black.ttf" to face("Test Sans", "Black", 0xE001),
            "TestSans-Bold.ttf" to face("Test Sans", "Bold", 0xE002),
        ))
        assertEquals(listOf(0xE001), first.markers())
    }

    @Test
    fun archiveSkipsDuplicatesAndFilesThatAreNotFonts() {
        val same = face("Test Sans", "Regular", 0xE001)
        val result = archive(zip(
            "fonts/" to ByteArray(0),
            "README.md" to ByteArray(10),
            "nested.zip" to zip("Inner-Regular.ttf" to face("Inner", "Regular", 0xE002)),
            "__MACOSX/._TestSans-Regular.ttf" to ByteArray(20),
            "._Other-Regular.ttf" to ByteArray(20),
            "TestSans-Regular.ttf" to same,
            "copy/TestSans-Regular.ttf" to same,
            "Broken-Regular.ttf" to ByteArray(30) { 1 },
        ))
        assertEquals(listOf(0xE001), result.markers())
        assertEquals(1, result.failed)
        assertTrue(result.hasFontFiles)
    }

    @Test
    fun archiveWithoutFonts() {
        val result = archive(zip("README.md" to ByteArray(10), "inner.zip" to zip("A-Regular.ttf" to face("A", "Regular", 0xE001))))
        assertTrue(result.fonts.isEmpty())
        assertFalse(result.hasFontFiles)
        assertEquals(0, result.failed)
    }

    @Test
    fun archiveRejectsPathTraversal() {
        for (name in listOf("../Evil-Regular.ttf", "fonts/../../Evil-Regular.ttf", "/Evil-Regular.ttf", "C:\\Evil-Regular.ttf", "a\\..\\Evil.txt")) {
            assertThrows<UnsafeArchiveException> { archive(zip("TestSans-Regular.ttf" to face("Test Sans", "Regular", 0xE001), name to face("Evil", "Regular", 0xE002))) }
        }
        assertTrue(folder.root.list()!!.none { it.startsWith("test-") })
    }

    @Test
    fun archiveCutOffKeepsTheFontsBeforeIt() {
        val bytes = zip(
            "TestSans-Regular.ttf" to face("Test Sans", "Regular", 0xE001),
            "Other-Regular.ttf" to face("Other", "Regular", 0xE002),
        )
        var second = 4
        while (!FontArchive.isArchive(bytes.copyOfRange(second, second + 4), 4)) second++
        val result = archive(bytes.copyOf(second + 30 + "Other-Regular.ttf".length + 10))
        assertEquals(listOf(0xE001), result.markers())
        assertEquals(1, result.failed)
        assertTrue(result.hasFontFiles)
        assertEquals(listOf("test-1"), folder.root.list()!!.filter { it.startsWith("test-") })
    }

    @Test
    fun archiveBrokenBeforeAnyFontHasNoFonts() {
        val result = archive(zip("../README.md" to ByteArray(10), "TestSans-Regular.ttf" to face("Test Sans", "Regular", 0xE001)))
        assertTrue(result.fonts.isEmpty())
        assertFalse(result.hasFontFiles)
        assertTrue(folder.root.list()!!.none { it.startsWith("test-") })
    }

    @Test
    fun archiveBoundsEntriesAndSizes() {
        val font = face("Test Sans", "Regular", 0xE001)
        val many = zip(*Array(11) { "file$it.txt" to ByteArray(1) })
        assertFalse(archive(many, FontArchive.Limits(maxEntries = 10)).hasFontFiles)
        assertEquals(0, archive(many, FontArchive.Limits(maxEntries = 11)).failed)
        val large = archive(zip("Big-Regular.ttf" to font + ByteArray(1000), "Small-Regular.ttf" to face("Small", "Regular", 0xE002)), FontArchive.Limits(maxEntrySize = font.size + 999L))
        assertEquals(listOf(0xE002), large.markers())
        assertEquals(1, large.failed)
        for (entry in large.fonts) entry.file.delete()
        val bomb = zip("padding.txt" to ByteArray(4000), "TestSans-Regular.ttf" to font)
        assertFalse(archive(bomb, FontArchive.Limits(maxTotalSize = 3999)).hasFontFiles)
        assertThrows<UnsafeArchiveException> { archive(zip("TestSans-Regular.ttf" to font, "padding.txt" to ByteArray(4000)), FontArchive.Limits(maxTotalSize = 3999)) }
        assertTrue(folder.root.list()!!.none { it.startsWith("test-") })
        assertEquals(listOf(0xE001), archive(bomb, FontArchive.Limits(maxTotalSize = 4000L + font.size)).markers())
    }
}
