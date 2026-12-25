package local.oss.chronicle.views

import android.content.Context
import android.content.ContextWrapper
import android.view.View

/**
 * The bottom sheets which are open, so that the back button can close them.
 *
 * Sheets don't register their own back callbacks, because an activity's callbacks move ahead of
 * those whenever it is restarted, and back would then leave the screen instead of closing the sheet.
 */
class OpenSheets {
    /** The sheets with the way to close them, most recently opened last */
    private val sheets = LinkedHashMap<View, () -> Unit>()

    fun add(
        sheet: View,
        close: () -> Unit,
    ) {
        sheets.remove(sheet)
        sheets[sheet] = close
    }

    fun remove(sheet: View) {
        sheets.remove(sheet)
    }

    /** Closes the sheet which was opened last inside of [container]. Returns false if there is none */
    fun closeTopmost(container: View): Boolean {
        val (sheet, close) = sheets.entries.lastOrNull { it.key.isInside(container) } ?: return false
        sheets.remove(sheet)
        close()
        return true
    }

    private fun View.isInside(container: View) = generateSequence(parent) { it.parent }.any { it === container }
}

/** An activity whose back button closes [openSheets] */
interface OpenSheetsOwner {
    val openSheets: OpenSheets
}

tailrec fun Context.findOpenSheets(): OpenSheets? =
    when (this) {
        is OpenSheetsOwner -> openSheets
        is ContextWrapper -> baseContext?.findOpenSheets()
        else -> null
    }
