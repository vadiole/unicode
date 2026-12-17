package vadiole.unicode.ui.keyboard

import vadiole.unicode.BuildConfig
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.data.config.UserConfig

internal object KeyVariants {
    var previewSize = 0
        private set

    fun load(userConfig: UserConfig) {
        if (!BuildConfig.PROTOTYPES) return
        previewSize = userConfig.prototype(Prototype.PreviewSize)
    }
}
