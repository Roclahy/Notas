package com.omgodse.notally.activities

import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.miscellaneous.regularFont
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.ListTotals
import androidx.core.view.isVisible
import androidx.core.text.buildSpannedString
import androidx.core.text.bold
import android.widget.TextView
import android.widget.LinearLayout
import android.util.TypedValue
import com.omgodse.notally.recyclerview.SpringItemAnimator
import com.omgodse.notally.R
import android.view.inputmethod.InputMethodManager
import com.omgodse.notally.miscellaneous.setOnNextAction
import com.omgodse.notally.recyclerview.ListItemListener
import com.omgodse.notally.recyclerview.adapter.MakeListAdapter
import com.omgodse.notally.recyclerview.viewholder.MakeListVH
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.Type

class MakeList : NotallyActivity(Type.LIST) {

    private lateinit var adapter: MakeListAdapter
    private lateinit var total: TextView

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

    override fun setupFormatBar() {
        addFormatButton(R.drawable.add, R.string.add_item) { addListItem() }
        super.setupFormatBar()
    }

    /** «Total: 80 + 50 = 130 CUP», una línea por moneda; sin importes no ocupa sitio. */
    private fun updateTotal() {
        val totals = ListTotals.of(model.items)
        total.isVisible = totals.isNotEmpty()
        total.text = buildSpannedString {
            totals.forEachIndexed { index, item ->
                if (index > 0) append('\n')
                append(getString(R.string.notas_list_total)).append(' ').append(item.breakdown)
                bold { append(item.amount) }
            }
        }
    }

    override fun onForegroundChanged(color: Int) {
        if (::total.isInitialized) total.setTextColor(color)
        if (::adapter.isInitialized) adapter.foreground = color
        binding.AddItem.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(color, 180))
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(binding.AddItem,
            android.content.res.ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(color, 180)))
    }

    override fun setStateFromModel() {
        val elevation = resources.displayMetrics.density * 2

        total = TextView(this).apply {
            typeface = regularFont
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getEditBodySize(model.textSize))
            setLineSpacing(0f, 1.25f)
            setPaddingRelative(dp(21), dp(14), dp(20), dp(14))
        }
        checklistBottom.addView(total, 0, LinearLayout.LayoutParams(-1, -2))
        updateTotal()

        adapter = MakeListAdapter(model.textSize, elevation, model.items,
            checklistTop, binding.AddItem, checklistBottom, object : ListItemListener {

            override fun delete(position: Int) {
                // `position` es el índice real de la tarea en la lista guardada.
                model.items.removeAt(position)
                adapter.regroup()
                updateTotal()
                markNoteEdited()
            }

            override fun moveToNext(position: Int) {
                this@MakeList.moveToNext(position)
            }

            override fun textChanged(position: Int, text: String) {
                model.items[position].body = text
                updateTotal()
                markNoteEdited()
            }

            override fun checkedChanged(position: Int, checked: Boolean) {
                model.items[position].checked = checked
                markNoteEdited()
            }

            override fun moved() = markNoteEdited()
        })

        binding.RecyclerView.adapter = adapter
        binding.RecyclerView.itemAnimator = SpringItemAnimator()
        // El color del texto se decide al aplicar el fondo, y necesita el adaptador.
        super.setStateFromModel()
    }


    private fun addListItem() {
        val index = model.items.size
        val listItem = ListItem(String(), false)
        model.items.add(listItem)
        markNoteEdited()
        adapter.regroup()
        val position = adapter.positionOf(index)
        val inputManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        binding.RecyclerView.scrollToPosition(position)
        binding.RecyclerView.post {
            val viewHolder = binding.RecyclerView.findViewHolderForAdapterPosition(position) as? MakeListVH
            if (viewHolder != null) {
                viewHolder.binding.EditText.requestFocus()
                inputManager.showSoftInput(viewHolder.binding.EditText, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    /** [currentIndex] es el índice real de la tarea; -1 es el título. */
    private fun moveToNext(currentIndex: Int) {
        val current = if (currentIndex < 0) 0 else adapter.positionOf(currentIndex)
        val nextIndex = adapter.modelIndex(current + 1)
        // Tras la última pendiente viene «Añadir tarea»: ahí se crea una nueva.
        val viewHolder = if (nextIndex >= 0 && !model.items[nextIndex].checked)
            binding.RecyclerView.findViewHolderForAdapterPosition(current + 1) as? MakeListVH else null
        if (viewHolder != null) viewHolder.binding.EditText.requestFocus() else addListItem()
    }
}