package vadiole.unicode.data.config

enum class Prototype(val key: String, val title: String, vararg val options: String) {
    KeyboardSurface("keyboardSurface", "Keyboard surface", "Tonal + edge", "Edge only", "Same as app"),
    KeyCorners("keyCorners", "Keyboard key corners", "8 dp", "6 dp", "10 dp", "14 dp"),
    KeyEdge("keyEdge", "Keyboard key edge", "Fill", "Fill + shade", "Border"),
    HeaderEdge("headerEdge", "Keyboard header edge", "Fade", "Frosted", "Clip"),
    PreviewSize("previewSize", "Key preview size", "Compact", "Small", "Before"),
}

val KEYBOARD_PROTOTYPES = listOf(
    Prototype.KeyboardSurface,
    Prototype.KeyCorners,
    Prototype.KeyEdge,
    Prototype.HeaderEdge,
    Prototype.PreviewSize,
)
