package vadiole.unicode.ui.table.selector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CodePoint

class LeadingBlockTest {

    private val labels = mapOf(CodePoint(0xA0) to "NBSP", CodePoint(0x200D) to "ZWJ")

    private fun favorites(vararg codePoints: Int, isShown: (Int) -> Boolean = { true }) =
        LeadingBlock.of(LeadingBlock.FAVORITES_ID, "Favorites", codePoints, labels, isShown)

    private val list = BlockList(
        blocks = arrayOf(Block(0, 0, 0x7F, "Basic Latin"), Block(1, 0x300, 0x36F, "Combining Diacritical Marks")),
        icons = intArrayOf('A'.code, 'B'.code, 'C'.code, 'D'.code, 0x301, 0, 0, 0),
        iconFlags = byteArrayOf(0, 0, 0, 0, BlockList.FLAG_MARK.toByte(), 0, 0, 0),
        types = byteArrayOf(BlockList.TYPE_SCRIPT.toByte(), BlockList.TYPE_MARKS.toByte()),
        labels = arrayOf(null, "MARK"),
    )

    private fun BlockList.iconsOf(position: Int) =
        icons.copyOfRange(position * BlockList.ICON_SLOTS, (position + 1) * BlockList.ICON_SLOTS)

    @Test
    fun noFavoritesHaveNoIcons() {
        val block = favorites()
        assertEquals(0, block.icons.size)
        assertNull(block.label)
        assertArrayEquals(intArrayOf(0, 0, 0, 0), list.withLeading(listOf(block)).iconsOf(0))
    }

    @Test
    fun oneToThreeFavoritesShowTheFirst() {
        for (count in 1..3) {
            val block = favorites(*IntArray(count) { 0x2190 + it })
            assertArrayEquals(intArrayOf(0x2190, 0, 0, 0), list.withLeading(listOf(block)).iconsOf(0))
        }
    }

    @Test
    fun fourOrMoreFavoritesShowTheFirstFourInOrder() {
        val block = favorites(0x2603, 0x2014, 0x1F600, 0x2192, 0x41)
        assertArrayEquals(intArrayOf(0x2603, 0x2014, 0x1F600, 0x2192), list.withLeading(listOf(block)).iconsOf(0))
    }

    @Test
    fun abbreviationsAreTheLabelNotIcons() {
        val mixed = favorites(0xA0, 0x2014, 0x200D)
        assertArrayEquals(intArrayOf(0x2014), mixed.icons)
        val invisible = favorites(0x200D, 0xA0)
        assertEquals(0, invisible.icons.size)
        assertEquals("ZWJ", invisible.label)
    }

    @Test
    fun charactersThePhoneCannotDrawAreLeftOut() {
        val block = favorites(0x2014, 0xA0, 0x2192) { it == 0x2192 }
        assertArrayEquals(intArrayOf(0x2192), block.icons)
        assertNull(block.label)
    }

    @Test
    fun nothingLeadingKeepsTheList() {
        assertSame(list, list.withLeading(emptyList()))
    }

    @Test
    fun blocksMoveDownWithTheirIcons() {
        val result = list.withLeading(listOf(favorites(0x301)))
        assertEquals(3, result.blocks.size)
        assertEquals(LeadingBlock.FAVORITES_ID, result.blocks[0].id)
        assertEquals("Favorites", result.blocks[0].name)
        assertEquals(BlockList.FLAG_MARK.toByte(), result.iconFlags[0])
        for (index in list.blocks.indices) {
            assertSame(list.blocks[index], result.blocks[index + 1])
            assertArrayEquals(list.iconsOf(index), result.iconsOf(index + 1))
            assertEquals(list.types[index], result.types[index + 1])
            assertEquals(list.labels[index], result.labels[index + 1])
        }
        assertEquals(BlockList.FLAG_MARK.toByte(), result.iconFlags[2 * BlockList.ICON_SLOTS])
    }
}
