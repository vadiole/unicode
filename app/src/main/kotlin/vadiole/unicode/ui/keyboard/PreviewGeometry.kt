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
    const val COMPACT = 0
    const val SMALL = 1
    const val LARGE = 2

    private val specs = arrayOf(
        PreviewSpec(glyph = 26f, zoom = 1.3f, abbreviation = 13f, padding = 8f, minWidth = 40f, minHeight = 46f, maxWidth = 76f, maxHeight = 64f),
        PreviewSpec(glyph = 30f, zoom = 1.45f, abbreviation = 15f, padding = 10f, minWidth = 48f, minHeight = 54f, maxWidth = 92f, maxHeight = 80f),
        PreviewSpec(glyph = 36f, zoom = 1.6f, abbreviation = 16f, padding = 12f, minWidth = 60f, minHeight = 68f, maxWidth = 120f, maxHeight = 136f),
    )

    fun spec(option: Int): PreviewSpec = specs[option.coerceIn(specs.indices)]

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
