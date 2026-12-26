package vadiole.unicode.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockSearchTest {
    private val blocks = File("src/main/kotlin/vadiole/generator/input/block.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .mapIndexed { index, line ->
            val (range, name) = line.split("; ")
            val (start, end) = range.split("..")
            Block(index, start.toInt(16), end.toInt(16), name)
        }
        .toTypedArray()
    private val search = BlockSearch(arrayOf(Block(-2, -1, -1, "Favorites")) + blocks)

    private fun names(query: String) = search.search(query)!!.positions.map { if (it == 0) "Favorites" else blocks[it - 1].name }

    @Test
    fun blankQueryHasNoResult() {
        assertNull(search.search(""))
        assertNull(search.search("  "))
    }

    @Test
    fun nameStartComesBeforeWordStart() {
        val arrows = names("arrow")
        assertEquals("Arrows", arrows[0])
        assertTrue("Supplemental Arrows-A" in arrows)
        assertEquals(listOf("Latin Extended-A", "Latin Extended Additional"), names("latin ext a"))
    }

    @Test
    fun wordsMatchInOrderAndIgnoreCaseAndAccents() {
        assertEquals(listOf("Latin Extended-A", "Arabic Extended-A", "Latin Extended Additional"), names("Éxtended A").take(3))
        assertTrue("Arabic Extended-B" !in names("extended a"))
        assertEquals(listOf("Favorites"), names("fav"))
    }

    @Test
    fun insideWordNeedsThreeLetters() {
        assertTrue("Hiragana" in names("gana"))
        assertTrue("Hiragana" !in names("ga"))
        assertEquals(emptyList<String>(), names("qqq"))
    }

    @Test
    fun aliasesFindScriptsAndSymbols() {
        assertEquals("CJK Unified Ideographs", names("chinese")[0])
        assertTrue("CJK Unified Ideographs Extension A" in names("chinese"))
        assertEquals("Hangul Syllables", names("korean")[0])
        assertEquals(listOf("Hiragana", "Katakana", "CJK Unified Ideographs"), names("japanese").take(3))
        assertEquals("Cyrillic", names("russian")[0])
        assertEquals("Emoticons", names("emoji smil")[0])
        assertEquals("Mathematical Operators", names("math")[0])
        assertEquals(listOf("CJK Unified Ideographs Extension A"), names("chinese extension a"))
        assertEquals("Currency Symbols", names("money")[0])
        assertEquals("Miscellaneous Symbols and Pictographs", names("nature")[0])
        assertTrue("Mathematical Alphanumeric Symbols" in names("nickname"))
        assertTrue("Dingbats" in names("decorative"))
    }

    @Test
    fun codePointAndCharacterFindTheirBlock() {
        assertEquals(listOf("Arrows"), names("2190"))
        assertEquals(listOf("Emoticons"), names("U+1F600"))
        assertEquals(listOf("Basic Latin"), names("0x41"))
        assertEquals(listOf("Arrows"), names("→"))
        assertEquals("Dingbats", names("❤️")[0])
        assertEquals("Cyrillic", names("я")[0])
        assertEquals(listOf("Enclosed Alphanumeric Supplement"), names("\uD83C\uDDFA\uD83C\uDDE6"))
        assertEquals(listOf("Miscellaneous Symbols and Pictographs"), names("\uD83D\uDC4D\uD83C\uDFFD"))
        assertEquals(emptyList<String>(), names("ffffff"))
    }

    @Test
    fun hexWordKeepsNameMatchesFirst() {
        val results = names("beef")
        assertEquals(listOf("Hangul Syllables"), results)
        val faces = names("face")
        assertEquals("Emoticons", faces.first())
        assertEquals("CJK Compatibility Ideographs", faces.last())
    }

    @Test
    fun everyAliasBelongsToABlock() {
        for ((key, _) in BlockAliases.entries) {
            val family = key.endsWith('*')
            assertTrue(key, blocks.any { if (family) it.name.startsWith(key.dropLast(1)) else it.name == key })
        }
    }
}
