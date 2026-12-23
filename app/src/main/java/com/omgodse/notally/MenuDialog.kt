package com.omgodse.notally

import android.content.Context
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.view.Sheet

/** Hoja con una lista corta de acciones. */
class MenuDialog(context: Context) {

    private val sheet = Sheet(context)
    private val group = sheet.content.section()

    fun add(title: Int, onClick: () -> Unit): MenuDialog {
        group.row(title, onClick = sheet.closing(onClick))
        return this
    }

    fun show() = sheet.show()
}
