package vadiole.unicode.ui.table.selector

import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.isMark

class LeadingBlock(val id: Int, val title: String, val icons: IntArray, val label: String?) {
    companion object {
        const val RECENTS_ID = -1
        const val FAVORITES_ID = -2

        fun of(id: Int, title: String, codePoints: IntArray, labels: Map<CodePoint, String>, isShown: (Int) -> Boolean = { true }): LeadingBlock {
            val icons = IntArray(BlockList.ICON_SLOTS)
            var count = 0
            var label: String? = null
            for (codePoint in codePoints) {
                if (!isShown(codePoint)) continue
                val abbreviation = labels[CodePoint(codePoint)]
                if (abbreviation == null) {
                    icons[count++] = codePoint
                    if (count == icons.size) break
                } else if (label == null) {
                    label = abbreviation
                }
            }
            return LeadingBlock(id, title, icons.copyOf(count), label)
        }
    }
}

fun BlockList.withLeading(leading: List<LeadingBlock>): BlockList {
    if (leading.isEmpty()) return this
    val slots = BlockList.ICON_SLOTS
    val count = leading.size
    val icons = IntArray(count * slots + this.icons.size)
    val iconFlags = ByteArray(count * slots + this.iconFlags.size)
    val types = ByteArray(count + this.types.size)
    val labels = arrayOfNulls<String>(count + this.labels.size)
    for (entry in 0 until count) {
        val item = leading[entry]
        val entryIcons = item.icons
        val shown = if (entryIcons.size >= slots) slots else minOf(1, entryIcons.size)
        for (index in 0 until shown) {
            icons[entry * slots + index] = entryIcons[index]
            if (isMark(entryIcons[index])) iconFlags[entry * slots + index] = BlockList.FLAG_MARK.toByte()
        }
        types[entry] = BlockList.TYPE_SYMBOL.toByte()
        labels[entry] = item.label
    }
    this.icons.copyInto(icons, count * slots)
    this.iconFlags.copyInto(iconFlags, count * slots)
    this.types.copyInto(types, count)
    this.labels.copyInto(labels, count)
    val blocks = Array(count) { Block(leading[it].id, -1, -1, leading[it].title) } + this.blocks
    return BlockList(blocks, icons, iconFlags, types, labels)
}
