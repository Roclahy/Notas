package com.omgodse.notally.fragments

import android.content.Context
import com.omgodse.notally.R

class Notes : NotallyFragment() {
    override val swipeActions = true

    /** El nombre de la carpeta abierta, o el de la app cuando se ven todas. */
    override fun screenTitle(context: Context): CharSequence =
        model.selectedNotebookName ?: context.getString(R.string.internal_app_name)

    fun onFolderRenamed() = updateHeader()

    override fun getObservable() = model.baseNotes

    override fun getBackground() = R.drawable.home
}
