package com.omgodse.notally.activities

import android.view.inputmethod.InputMethodManager
import com.omgodse.notally.miscellaneous.setOnNextAction
import com.omgodse.notally.recyclerview.ListItemListener
import com.omgodse.notally.recyclerview.adapter.MakeListAdapter
import com.omgodse.notally.recyclerview.viewholder.MakeListVH
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.Type

class MakeList : NotallyActivity(Type.LIST) {

    private lateinit var adapter: MakeListAdapter

    override fun configureUI() {
        binding.EnterTitle.setOnNextAction {
            moveToNext(-1)
        }

        if (model.isNewNote) {
            if (model.items.isEmpty()) {
                addListItem()
            }
        }
    }


    override fun setupListeners() {
        super.setupListeners()
        binding.AddItem.setOnClickListener {
            addListItem()
        }
    }

    override fun setStateFromModel() {
        super.setStateFromModel()
        val elevation = resources.displayMetrics.density * 2

        adapter = MakeListAdapter(model.textSize, elevation, model.items, object : ListItemListener {

            override fun delete(position: Int) {
                // `position` es el índice real de la tarea en la lista guardada.
                model.items.removeAt(position)
                adapter.regroup()
                markNoteEdited()
            }

            override fun moveToNext(position: Int) {
                this@MakeList.moveToNext(position)
            }

            override fun textChanged(position: Int, text: String) {
                model.items[position].body = text
                markNoteEdited()
            }

            override fun checkedChanged(position: Int, checked: Boolean) {
                model.items[position].checked = checked
                markNoteEdited()
            }
        })

        binding.RecyclerView.adapter = adapter
    }


    private fun addListItem() {
        val index = model.items.size
        val listItem = ListItem(String(), false)
        model.items.add(listItem)
        markNoteEdited()
        adapter.regroup()
        val position = adapter.positionOf(index)
        val inputManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        binding.RecyclerView.post {
            val viewHolder = binding.RecyclerView.findViewHolderForAdapterPosition(position) as MakeListVH?
            if (viewHolder != null) {
                viewHolder.binding.EditText.requestFocus()
                inputManager.showSoftInput(viewHolder.binding.EditText, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    /** [currentIndex] es el índice real de la tarea; -1 es el título. */
    private fun moveToNext(currentIndex: Int) {
        val current = if (currentIndex < 0) -1 else adapter.positionOf(currentIndex)
        val nextIndex = adapter.modelIndex(current + 1)
        // Tras las pendientes viene el encabezado «Completadas»: ahí se crea una tarea nueva.
        val viewHolder = if (nextIndex >= 0 && !model.items[nextIndex].checked)
            binding.RecyclerView.findViewHolderForAdapterPosition(current + 1) as? MakeListVH else null
        if (viewHolder != null) viewHolder.binding.EditText.requestFocus() else addListItem()
    }
}