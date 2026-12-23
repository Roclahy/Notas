package com.omgodse.notally.fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.fragment.app.activityViewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omgodse.notally.R
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.databinding.DialogInputBinding
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.room.Label
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.view.Sheet
import com.omgodse.notally.viewmodels.BaseNoteModel

class Labels : RowsScreen() {

    private val model: BaseNoteModel by activityViewModels()

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.labels)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        start()
        model.labels.observe(viewLifecycleOwner, ::render)
    }

    private fun render(labels: List<String>) {
        while (column.childCount > 1) column.removeViewAt(1)
        val group = column.section()
        labels.forEach { label ->
            group.row(label, R.drawable.label) {
                (activity as? MainActivity)?.go(R.id.DisplayLabel, bundleOf(Constants.SelectedLabel to label))
            }.apply {
                action(R.drawable.notas_more, getString(R.string.edit_label) + ": " + label) { showOptions(label) }
                setOnLongClickListener { showOptions(label); true }
            }
        }
        group.row(R.string.add_label, R.drawable.add) { displayAddLabelDialog() }
    }

    private fun showOptions(label: String) {
        val sheet = Sheet(requireContext(), label)
        sheet.content.section().row(R.string.edit, R.drawable.edit,
            onClick = sheet.closing { displayEditLabelDialog(label) })
        sheet.content.section().row(R.string.delete, R.drawable.delete, danger = true,
            onClick = sheet.closing { confirmDeletion(label) })
        sheet.show()
    }

    fun displayAddLabelDialog() {
        val inflater = LayoutInflater.from(requireContext())
        val dialogBinding = DialogInputBinding.inflate(inflater)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.add_label)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { dialog, _ ->
                val value = dialogBinding.EditText.text.toString().trim()
                if (value.isNotEmpty()) {
                    val label = Label(value)
                    model.insertLabel(label) { success: Boolean ->
                        if (success) {
                            dialog.dismiss()
                        } else Toast.makeText(context, R.string.label_exists, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .show()

        dialogBinding.EditText.requestFocus()
    }

    private fun confirmDeletion(value: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_label)
            .setMessage(R.string.your_notes_associated)
            .setPositiveButton(R.string.delete) { _, _ -> model.deleteLabel(value) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun displayEditLabelDialog(oldValue: String) {
        val dialogBinding = DialogInputBinding.inflate(layoutInflater)

        dialogBinding.EditText.setText(oldValue)

        MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .setTitle(R.string.edit_label)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { dialog, _ ->
                val value = dialogBinding.EditText.text.toString().trim()
                if (value.isNotEmpty()) {
                    model.updateLabel(oldValue, value) { success ->
                        if (success) {
                            dialog.dismiss()
                        } else Toast.makeText(requireContext(), R.string.label_exists, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .show()

        dialogBinding.EditText.requestFocus()
    }
}