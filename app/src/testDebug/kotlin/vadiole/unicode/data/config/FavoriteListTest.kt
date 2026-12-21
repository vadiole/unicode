package vadiole.unicode.data.config

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteListTest {

    private fun text(vararg codePoints: Int) = String(codePoints, 0, codePoints.size)

    private fun listOf(vararg codePoints: Int) = FavoriteList().apply { codePoints.forEach { add(text(it)) } }

    private fun FavoriteList.assertConsistent() {
        val singles = entries().filter { it.codePointCount(0, it.length) == 1 }.map { it.codePointAt(0) }
        assertArrayEquals(singles.toIntArray(), codePoints())
        assertArrayEquals(singles.sorted().toIntArray(), sortedCodePoints())
        for (codePoint in singles) assertTrue(contains(codePoint))
    }

    @Test
    fun roundTripsSinglesAndSequences() {
        val raw = "8212,8594,128105+8205+128187"
        val decoded = FavoriteList.decode(raw)
        assertEquals(0, decoded.dropped)
        assertEquals(listOf(text(8212), text(8594), text(128105, 8205, 128187)), decoded.list.entries())
        assertEquals(raw, decoded.list.encode())
    }

    @Test
    fun sequencesAreEntriesButNotCodePoints() {
        val list = FavoriteList.decode("8212,128105+8205+128187,8594").list
        assertEquals(3, list.size)
        assertArrayEquals(intArrayOf(8212, 8594), list.codePoints())
        assertFalse(list.contains(128105))
        assertEquals(1, list.indexOf(text(128105, 8205, 128187)))
        list.assertConsistent()
    }

    @Test
    fun emptyInputDecodesToEmptyList() {
        assertEquals(0, FavoriteList.decode(null).list.size)
        assertEquals(0, FavoriteList.decode("").dropped)
    }

    @Test
    fun corruptPartsAreSkippedAndCounted() {
        val decoded = FavoriteList.decode("8212,,abc,1114112,-5,8594,12+,+3,960")
        assertEquals(listOf(text(8212), text(8594), text(960)), decoded.list.entries())
        assertEquals(6, decoded.dropped)
        decoded.list.assertConsistent()
    }

    @Test
    fun duplicatesKeepTheFirst() {
        val decoded = FavoriteList.decode("8594,8212,8594,8212")
        assertEquals(listOf(text(8594), text(8212)), decoded.list.entries())
        assertEquals(2, decoded.dropped)
    }

    @Test
    fun decodeTruncatesToTheCap() {
        val raw = (1..FavoriteList.MAX + 5).joinToString(",") { (0x4E00 + it).toString() }
        val decoded = FavoriteList.decode(raw)
        assertEquals(FavoriteList.MAX, decoded.list.size)
        assertEquals(5, decoded.dropped)
        assertEquals(text(0x4E01), decoded.list.entries().first())
    }

    @Test
    fun addAppendsAtTheEnd() {
        val list = listOf(1, 2)
        assertEquals(2, list.add(text(3)))
        assertEquals(listOf(text(1), text(2), text(3)), list.entries())
        list.assertConsistent()
    }

    @Test
    fun addReturnsAlreadyAndFull() {
        val list = listOf(1, 2)
        assertEquals(FavoriteList.ALREADY, list.add(text(1)))
        assertEquals(FavoriteList.ALREADY, list.insert(text(2), 0))
        val full = FavoriteList.decode((1..FavoriteList.MAX).joinToString(",") { (0x4E00 + it).toString() }).list
        assertEquals(FavoriteList.FULL, full.add(text(1)))
        assertEquals(FavoriteList.FULL, full.insert(text(1), 0))
        assertEquals(FavoriteList.ALREADY, full.add(text(0x4E01)))
        assertEquals(FavoriteList.MAX, full.size)
    }

    @Test
    fun undoRestoresTheIndex() {
        val list = listOf(1, 2, 3, 4)
        assertEquals(2, list.remove(text(3)))
        list.assertConsistent()
        assertEquals(2, list.add(text(3)))
        assertEquals(listOf(text(1), text(2), text(3), text(4)), list.entries())
        list.assertConsistent()
    }

    @Test
    fun undoIsClearedByAnyOtherMutation() {
        val add = listOf(1, 2, 3).apply { remove(text(1)); add(text(9)) }
        assertEquals(3, add.add(text(1)))
        val remove = listOf(1, 2, 3).apply { remove(text(1)); remove(text(3)) }
        assertEquals(1, remove.add(text(1)))
        val insert = listOf(1, 2, 3).apply { remove(text(1)); insert(text(9), 1) }
        assertEquals(3, insert.add(text(1)))
        val move = listOf(1, 2, 3).apply { remove(text(1)); move(0, 1) }
        assertEquals(2, move.add(text(1)))
    }

    @Test
    fun undoSurvivesNoOps() {
        val list = listOf(1, 2, 3)
        list.remove(text(2))
        assertEquals(FavoriteList.ALREADY, list.add(text(1)))
        assertEquals(FavoriteList.ALREADY, list.insert(text(3), 0))
        assertFalse(list.move(1, 1))
        assertEquals(-1, list.remove(text(7)))
        assertEquals(1, list.add(text(2)))

        val full = FavoriteList.decode((1..FavoriteList.MAX).joinToString(",") { (0x4E00 + it).toString() }).list
        full.remove(text(0x4E05))
        assertEquals(FavoriteList.ALREADY, full.add(text(0x4E01)))
        assertEquals(4, full.add(text(0x4E05)))
    }

    @Test
    fun undoIndexIsClampedToTheSize() {
        val list = listOf(1, 2, 3)
        list.remove(text(3))
        assertEquals(2, list.add(text(3)))
    }

    @Test
    fun insertPutsTheEntryAtTheIndex() {
        val list = listOf(1, 2, 3)
        assertEquals(1, list.insert(text(9), 1))
        assertEquals(listOf(text(1), text(9), text(2), text(3)), list.entries())
        assertEquals(4, list.insert(text(8), 99))
        assertEquals(0, list.insert(text(7), -1))
        list.assertConsistent()
    }

    @Test
    fun moveReorders() {
        val list = listOf(1, 2, 3, 4)
        assertTrue(list.move(0, 2))
        assertEquals(listOf(text(2), text(3), text(1), text(4)), list.entries())
        assertTrue(list.move(3, 0))
        assertEquals(listOf(text(4), text(2), text(3), text(1)), list.entries())
        list.assertConsistent()
    }

    @Test
    fun moveRejectsIndicesOutOfBounds() {
        val list = listOf(1, 2)
        for ((from, to) in arrayOf(-1 to 0, 0 to 2, 2 to 0, 0 to -1)) {
            try {
                list.move(from, to)
                throw AssertionError("move($from, $to) did not throw")
            } catch (_: IndexOutOfBoundsException) {
            }
        }
        assertEquals(listOf(text(1), text(2)), list.entries())
    }

    @Test
    fun containsFollowsEveryMutation() {
        val list = FavoriteList()
        list.add(text(500))
        list.add(text(100))
        assertTrue(list.contains(500) && list.contains(100))
        list.remove(text(500))
        assertFalse(list.contains(500))
        list.insert(text(300), 0)
        assertTrue(list.contains(300))
        list.move(0, 1)
        assertTrue(list.contains(300) && list.contains(100))
        list.assertConsistent()
    }

    @Test
    fun publishedArraysNeverChange() {
        val list = listOf(3, 1, 2)
        val codePoints = list.codePoints()
        val sorted = list.sortedCodePoints()
        list.add(text(0))
        list.remove(text(1))
        list.move(0, 2)
        list.insert(text(9), 0)
        assertArrayEquals(intArrayOf(3, 1, 2), codePoints)
        assertArrayEquals(intArrayOf(1, 2, 3), sorted)
    }

    @Test
    fun removedRowsKeepTheirPlaceAfterTheRowAboveThem() {
        val shown = kotlin.collections.listOf("a", "b", "c", "d", "e")
        val entries = kotlin.collections.listOf("a", "c", "e", "f")
        assertEquals(kotlin.collections.listOf("a", "b", "c", "d", "e", "f"), FavoriteList.keepRemoved(entries, shown, setOf("b", "d")))
    }

    @Test
    fun removedRowsAtTheTopStayOnTop() {
        val shown = kotlin.collections.listOf("a", "b", "c")
        assertEquals(kotlin.collections.listOf("a", "b", "c"), FavoriteList.keepRemoved(kotlin.collections.listOf("b", "c"), shown, setOf("a")))
    }

    @Test
    fun removedRowsFollowTheirAnchorWhenItMoves() {
        val shown = kotlin.collections.listOf("a", "b", "c")
        assertEquals(kotlin.collections.listOf("c", "a", "b"), FavoriteList.keepRemoved(kotlin.collections.listOf("c", "a"), shown, setOf("b")))
    }

    @Test
    fun removedRowsSkipAnAnchorRemovedElsewhere() {
        val shown = kotlin.collections.listOf("a", "b", "c", "d")
        assertEquals(kotlin.collections.listOf("a", "c", "d"), FavoriteList.keepRemoved(kotlin.collections.listOf("a", "d"), shown, setOf("c")))
    }

    @Test
    fun aRemovedRowAddedBackElsewhereShowsOnceAsAnEntry() {
        val shown = kotlin.collections.listOf("a", "b", "c")
        val entries = kotlin.collections.listOf("b", "a", "c")
        assertEquals(entries, FavoriteList.keepRemoved(entries, shown, setOf("b")))
    }
}
