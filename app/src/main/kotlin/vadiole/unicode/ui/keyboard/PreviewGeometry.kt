package vadiole.unicode.ui.keyboard

internal class PreviewSpec(
    val glyph: Float,
    val zoom: Float,
    val abbreviation: Float,
    val padding: Float,
    val minWidth: Float,
    val minHeight: Float,
    val maxWidth: Float,
    val maxHeight: Float,
)

internal object PreviewGeometry {
    val SPEC = PreviewSpec(glyph = 30f, zoom = 1.45f, abbreviation = 15f, padding = 10f, minWidth = 48f, minHeight = 54f, maxWidth = 92f, maxHeight = 80f)

    fun ceiling(top: Int, reach: Int, reserve: Int, free: Int): Int = if (reserve == 0) top - reach else top - minOf(reach + reserve, free)

    fun growth(spec: PreviewSpec, sourceGlyph: Float): Float = maxOf(1f, sourceGlyph * spec.zoom / spec.glyph)

    fun side(ink: Float, padding: Float, min: Float, max: Float): Float = (ink + padding * 2f).coerceIn(min, maxOf(min, max))

    fun fit(ink: Float, padding: Float, max: Float): Float {
        val room = max - padding * 2f
        return if (ink <= 0f || ink <= room) 1f else maxOf(0f, room / ink)
    }

    fun baseline(top: Float, bottom: Float, height: Float, padding: Float, metricsBaseline: Float): Float {
        val inkTop = metricsBaseline + top
        val inkBottom = metricsBaseline + bottom
        return when {
            bottom - top > height - padding * 2f -> (height - top - bottom) / 2f
            inkTop < padding -> metricsBaseline + padding - inkTop
            inkBottom > height - padding -> metricsBaseline - (inkBottom - height + padding)
            else -> metricsBaseline
        }
    }
}
