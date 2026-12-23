package com.omgodse.notally.fragments

import android.content.Context
import com.omgodse.notally.R

class Archived : NotallyFragment() {

    override val emptyMessage = R.string.notas_empty_archive

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.archived)

    override fun getBackground() = R.drawable.archive

    override fun getObservable() = model.archivedNotes
}
