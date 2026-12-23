package com.omgodse.notally.fragments

import android.content.Context
import androidx.lifecycle.LiveData
import com.omgodse.notally.R
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.room.Item

class DisplayLabel : NotallyFragment() {

    private val label get() = requireNotNull(requireArguments().getString(Constants.SelectedLabel))

    override fun screenTitle(context: Context): CharSequence = label

    override fun getBackground() = R.drawable.label

    override fun getObservable(): LiveData<List<Item>> = model.getNotesByLabel(label)
}
