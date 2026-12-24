package vadiole.unicode.ui.table

import vadiole.unicode.data.lowerBound

class FavoritesSection private constructor(val cells: IntArray) {
    val isEmpty: Boolean
        get() = cells.isEmpty()

    fun lead(columns: Int): Int = rows(cells.size, columns)

    fun rowCount(columns: Int, chars: Int): Int = lead(columns) + rows(chars, columns)

    fun rowOf(anchor: Int, columns: Int): Int = if (anchor >= 0) lead(columns) + anchor / columns else favoriteIndex(anchor) / columns

    fun position(anchor: Int, columns: Int): Int = if (anchor >= 0) lead(columns) * columns + anchor else favoriteIndex(anchor)

    fun anchorAt(row: Int, column: Int, columns: Int, chars: Int): Int {
        val lead = lead(columns)
        return if (row < lead) -1 - minOf(row * columns + column, cells.size - 1) else minOf((row - lead) * columns + column, chars - 1)
    }

    fun savedPlace(row: Int, columns: Int, chars: IntArray): Int {
        if (row <= 0) return TOP
        val lead = lead(columns)
        if (row < lead) return -1 - row * columns
        val index = (row - lead) * columns
        return if (index < chars.size) chars[index] else TOP
    }

    fun rowOfSavedPlace(place: Int, columns: Int, chars: IntArray): Int = when {
        place < 0 -> if (isEmpty) 0 else rowOf(place, columns)
        chars.isEmpty() -> 0
        else -> rowOf(minOf(chars.lowerBound(place), chars.size - 1), columns)
    }

    fun hasSameRow(other: FavoritesSection, row: Int, columns: Int): Boolean {
        for (index in row * columns until (row + 1) * columns) {
            if (index >= cells.size || index >= other.cells.size) return cells.size == other.cells.size
            if (cells[index] != other.cells[index]) return false
        }
        return true
    }

    private fun favoriteIndex(anchor: Int) = (-1 - anchor).coerceIn(0, maxOf(0, cells.size - 1))

    private fun rows(count: Int, columns: Int) = (count + columns - 1) / columns

    companion object {
        const val TOP = -1
        val EMPTY = FavoritesSection(IntArray(0))

        fun of(cells: IntArray, isShown: (Int) -> Boolean): FavoritesSection {
            val shown = IntArray(cells.size)
            var size = 0
            for (cell in cells) if (isShown(cell)) shown[size++] = cell
            return if (size == 0) EMPTY else FavoritesSection(shown.copyOf(size))
        }

        fun keepPlace(place: TablePlace, oldLead: Int, newLead: Int, rowHeight: Int, visibleHeight: Int, staysAtTop: Boolean): TablePlace {
            if (staysAtTop && place.row <= 0 && place.offset >= 0) return TablePlace(0, 0)
            if (place.row >= oldLead) return TablePlace(place.row - oldLead + newLead, place.offset)
            val tableTop = (oldLead - place.row) * rowHeight + place.offset
            return when {
                rowHeight > 0 && tableTop < visibleHeight -> TablePlace(newLead, tableTop)
                newLead == 0 -> TablePlace(0, 0)
                else -> TablePlace(minOf(place.row, newLead - 1), place.offset)
            }
        }
    }
}

data class TablePlace(val row: Int, val offset: Int)
