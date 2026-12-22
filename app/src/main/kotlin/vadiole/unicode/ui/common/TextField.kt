package vadiole.unicode.ui.common

import android.content.Context
import android.view.ContextMenu
import android.widget.EditText

open class TextField(context: Context) : EditText(context) {
    override fun onCreateContextMenu(menu: ContextMenu) {
        try {
            super.onCreateContextMenu(menu)
        } catch (e: RuntimeException) {
            // Honor Pad 9 API 34 theme resolves action mode icons to a pointer-icon: https://play.google.com/console/developers/4763171503902347202/app/4974791172247945696/vitals/crashes/5faded67c504eae0f9a9f71e8f64ccac/details
            menu.clear()
        }
    }
}
