package com.omgodse.notally.fragments

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.RoundedCornerTreatment
import com.google.android.material.shape.ShapeAppearanceModel
import com.omgodse.notally.R
import com.omgodse.notally.room.Folder

class Search : NotallyFragment() {

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.search)

    override fun showCount(count: Int) {
        super.showCount(count)
        // Sin texto que buscar no hay resultados que contar.
        val searching = model.searchQuery.value.first.isNotEmpty()
        binding?.EmptyText?.setText(if (searching) R.string.notas_empty_search else R.string.notas_search_hint)
        if (!searching) binding?.Subtitle?.text = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding?.Notes?.background = getRippleDrawable(requireContext())
        binding?.Deleted?.background = getRippleDrawable(requireContext())
        binding?.Archived?.background = getRippleDrawable(requireContext())

        val checked = when (model.searchQuery.value.second) {
            Folder.NOTES -> R.id.Notes
            Folder.DELETED -> R.id.Deleted
            Folder.ARCHIVED -> R.id.Archived
        }
        binding?.RadioGroup?.check(checked)

        binding?.RadioGroup?.visibility = View.VISIBLE

        binding?.RadioGroup?.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.Notes -> model.updateSearchFolder(Folder.NOTES)
                R.id.Deleted -> model.updateSearchFolder(Folder.DELETED)
                R.id.Archived -> model.updateSearchFolder(Folder.ARCHIVED)
            }
        }
    }

    private fun getRippleDrawable(context: Context): Drawable {
        val model = ShapeAppearanceModel.builder()
            .setAllCorners(RoundedCornerTreatment())
            .setAllCornerSizes(RelativeCornerSize(0.5f))
            .build()

        val base = MaterialShapeDrawable(model)
        base.strokeWidth = context.resources.displayMetrics.density
        base.strokeColor = ContextCompat.getColorStateList(context, R.color.chip_stroke)
        base.fillColor = ContextCompat.getColorStateList(context, R.color.chip_background)

        val ripple = requireNotNull(ContextCompat.getColorStateList(context, R.color.chip_ripple))
        return RippleDrawable(ripple, base, null)
    }


    override fun getBackground() = R.drawable.search

    override fun getObservable() = model.searchResults
}