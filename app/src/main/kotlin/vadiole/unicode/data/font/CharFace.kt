package vadiole.unicode.data.font

import android.graphics.Paint
import android.graphics.Typeface
import android.util.SparseBooleanArray
import vadiole.unicode.data.CodePoint

class CharFace(val id: String, val typeface: Typeface?, val coverage: Coverage?) {
    val ink = arrayOfNulls<FloatArray>((Character.MAX_CODE_POINT shr INK_PAGE_BITS) + 1)
    val colored by lazy(LazyThreadSafetyMode.NONE) { SparseBooleanArray() }

    fun covers(codePoint: Int): Boolean = when {
        coverage != null -> coverage.contains(codePoint)
        this === System -> systemPaint.hasGlyph(CodePoint(codePoint).char)
        else -> false
    }

    fun covers(text: String): Boolean {
        if (this === System) return systemPaint.hasGlyph(text)
        var hasVisible = false
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            if (isJoiner(codePoint)) continue
            if (!covers(codePoint)) return false
            hasVisible = true
        }
        return hasVisible
    }

    fun coversAny(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            if (!isJoiner(codePoint) && covers(codePoint)) return true
        }
        return false
    }

    fun textOf(text: String) = if (this === Missing) MISSING_TEXT else text

    companion object {
        const val INK_PAGE_BITS = 8
        const val MISSING_CODE_POINT = 0x1FFFE
        val MISSING_TEXT = CodePoint(MISSING_CODE_POINT).char
        val System = CharFace("system", null, null)
        val Missing = CharFace("missing", null, null)
        private val systemPaint = Paint()

        private fun isJoiner(codePoint: Int) = codePoint in 0xFE00..0xFE0F || codePoint in 0xE0100..0xE01EF ||
            codePoint == 0x200D || codePoint == 0x200C || codePoint in 0xE0020..0xE007F
    }
}

class CharFaces(val isSystemOn: Boolean, val imported: List<CharFace>) {
    private val order: Array<CharFace> = (imported.asReversed() + if (isSystemOn) listOf(CharFace.System) else emptyList()).toTypedArray()
    val charsKey = "$isSystemOn;" + imported.map { it.id }.sorted().joinToString(",")

    fun faceFor(codePoint: Int): CharFace {
        for (index in order.indices) if (isRest(index) || order[index].covers(codePoint)) return order[index]
        return if (isSystemOn) CharFace.System else CharFace.Missing
    }

    fun faceFor(text: String): CharFace {
        for (index in order.indices) if (isRest(index) || order[index].covers(text)) return order[index]
        if (isSystemOn) return CharFace.System
        for (face in order) if (face.coversAny(text)) return face
        return CharFace.Missing
    }

    fun isSame(other: CharFaces) = isSystemOn == other.isSystemOn && imported == other.imported

    private fun isRest(index: Int) = index == order.lastIndex && order[index] === CharFace.System
}
