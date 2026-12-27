package vadiole.unicode.data.font

class FontEntry(val id: String, val name: String, val isOn: Boolean) {
    fun with(isOn: Boolean) = if (this.isOn == isOn) this else FontEntry(id, name, isOn)
}

class FontList private constructor(val isSystemOn: Boolean, val fonts: List<FontEntry>) {

    fun indexOf(id: String) = fonts.indexOfFirst { it.id == id }

    fun withSystem(isOn: Boolean, broken: Set<String> = emptySet()): FontList {
        if (isOn || fonts.any { it.isOn && it.id !in broken }) return of(isOn, fonts)
        val next = fonts.firstOrNull { it.id !in broken } ?: return this
        return of(false, fonts.map { if (it === next) it.with(isOn = true) else it })
    }

    fun with(id: String, isOn: Boolean) = of(isSystemOn, fonts.map { if (it.id == id) it.with(isOn) else it })

    fun add(entry: FontEntry) = if (indexOf(entry.id) >= 0) with(entry.id, entry.isOn) else of(isSystemOn, fonts + entry)

    fun remove(id: String) = of(isSystemOn, fonts.filter { it.id != id })

    fun insert(index: Int, entry: FontEntry) = if (indexOf(entry.id) >= 0) this else of(isSystemOn, ArrayList(fonts).apply { add(index.coerceIn(0, size), entry) })

    fun move(id: String, to: Int): FontList {
        val from = indexOf(id)
        if (from < 0 || from == to || to !in fonts.indices) return this
        return FontList(isSystemOn, ArrayList(fonts).apply { add(to, removeAt(from)) })
    }

    fun without(broken: Set<String>) = if (broken.isEmpty()) this else of(isSystemOn, fonts.map { if (it.id in broken) it.with(isOn = false) else it })

    fun encode(): String? {
        if (fonts.isEmpty()) return null
        return buildString {
            append(if (isSystemOn) '1' else '0')
            for (font in fonts) append('\n').append(font.id).append('\t').append(if (font.isOn) '1' else '0').append('\t').append(font.name)
        }
    }

    companion object {
        const val MAX_SIZE = 20
        private val idPattern = Regex("[0-9a-f]{16}")

        private fun of(isSystemOn: Boolean, fonts: List<FontEntry>) = FontList(isSystemOn || fonts.none { it.isOn }, fonts)

        fun decode(raw: String?): FontList {
            if (raw.isNullOrEmpty()) return FontList(true, emptyList())
            val lines = raw.split('\n')
            val fonts = ArrayList<FontEntry>()
            for (index in 1 until lines.size) {
                val fields = lines[index].split('\t', limit = 3)
                if (fields.size != 3 || !idPattern.matches(fields[0]) || fonts.any { it.id == fields[0] } || fonts.size == MAX_SIZE) continue
                fonts.add(FontEntry(fields[0], FontFile.cleanName(fields[2]) ?: continue, fields[1] == "1"))
            }
            return of(lines[0] != "0", fonts)
        }
    }
}
