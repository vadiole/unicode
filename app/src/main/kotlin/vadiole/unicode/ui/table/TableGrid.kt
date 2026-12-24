package vadiole.unicode.ui.table

import vadiole.unicode.data.Block
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.binarySearch
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.ui.keyboard.SequenceCells
import vadiole.unicode.ui.table.selector.LeadingBlock

interface BlockEdgeSource {
    fun findBlockEdges(row: Int, columns: Int, out: BlockEdges)
}

class TableGrid(private val controller: TableController, favoritesTitle: String) : CharLabels, BlockEdgeSource {
    val favoritesBlock = Block(LeadingBlock.FAVORITES_ID, -1, -1, favoritesTitle)
    var section = FavoritesSection.EMPTY
    private val sectionTitles = BlockTitles.localized(favoritesTitle)
    private val sequences = SequenceCells()
    private val chars: IntArray
        get() = controller.tableChars.storage
    override val widestAbbreviationEm: Float
        get() = controller.widestAbbreviationEm
    override val faces: CharFaces?
        get() = controller.faces

    fun composeSection(favorites: List<String>, showUnsupported: Boolean): FavoritesSection {
        val chars = chars
        if (chars.isEmpty() || favorites.isEmpty()) return FavoritesSection.EMPTY
        return FavoritesSection.of(sequences.cells(favorites)) { cell ->
            if (SequenceCells.isSequence(cell)) {
                showUnsupported || controller.faceFor(sequences.textOf(cell)!!) !== CharFace.Missing
            } else {
                chars.binarySearch(cell) >= 0 || cell > chars.last() && controller.isInTable(CodePoint(cell))
            }
        }
    }

    fun lead(columns: Int) = section.lead(columns)

    fun rowCount(columns: Int) = section.rowCount(columns, chars.size)

    fun rowOf(anchor: Int, columns: Int) = section.rowOf(anchor, columns)

    fun position(anchor: Int, columns: Int) = section.position(anchor, columns)

    fun anchorAt(row: Int, column: Int, columns: Int) = section.anchorAt(row, column, columns, chars.size)

    fun textOf(cell: Int): String? = sequences.textOf(cell)

    fun fillChars(row: Int, columns: Int, out: IntArray): Int {
        val lead = lead(columns)
        if (row >= lead) return controller.fillChars(row - lead, columns, out)
        val from = row * columns
        val size = minOf(columns, section.cells.size - from)
        System.arraycopy(section.cells, from, out, 0, size)
        return size
    }

    fun blockAt(row: Int, columns: Int): Block? {
        if (row < 0) return null
        val lead = lead(columns)
        if (row < lead) return favoritesBlock
        val first = (row - lead) * columns
        return controller.getBlock(minOf(first + columns, chars.size) - 1) ?: controller.getBlock(first)
    }

    override fun findBlockEdges(row: Int, columns: Int, out: BlockEdges) {
        val lead = lead(columns)
        if (row < lead) out.updateSection(sectionTitles, row, lead) else controller.findBlockEdges(row - lead, columns, out, namesFirst = lead > 0)
    }

    override fun label(codePoint: Int): String = sequences.textOf(codePoint) ?: controller.label(codePoint)

    override fun isAbbreviation(codePoint: Int) = controller.isAbbreviation(codePoint)
}
