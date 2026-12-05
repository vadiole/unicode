package vadiole.unicode.ui.settings

enum class SetupState {
    Off,
    On,
    Ready;

    companion object {
        fun of(enabled: Boolean, selected: Boolean, used: Boolean): SetupState = when {
            !enabled -> Off
            selected || used -> Ready
            else -> On
        }
    }
}
