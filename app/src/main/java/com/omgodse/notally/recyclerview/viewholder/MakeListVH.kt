package com.omgodse.notally.recyclerview.viewholder

import android.graphics.Paint
import android.util.TypedValue
import android.view.MotionEvent
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.databinding.RecyclerListItemBinding
import com.omgodse.notally.miscellaneous.setOnNextAction
import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.recyclerview.ListItemListener
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.view.Springs

class MakeListVH(
    val binding: RecyclerListItemBinding,
    listener: ListItemListener,
    touchHelper: ItemTouchHelper,
    textSize: String
) : RecyclerView.ViewHolder(binding.root) {

    /** Al pintar la fila se escribe en sus campos: eso no es una edición de la persona. */
    private var painting = false

    init {
        binding.EditText.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getEditBodySize(textSize))

        binding.EditText.setOnNextAction {
            listener.moveToNext(adapterPosition)
        }

        binding.EditText.doAfterTextChanged { text ->
            if (!painting) listener.textChanged(adapterPosition, requireNotNull(text).trim().toString())
        }

        binding.Delete.setOnClickListener {
            listener.delete(adapterPosition)
        }

        binding.CheckBox.setOnCheckedChangeListener { box, isChecked ->
            if (painting) return@setOnCheckedChangeListener
            showDone(isChecked)
            Springs.pop(box)
            if (isChecked) Springs.confirm(box) else Springs.tick(box)
            listener.checkedChanged(adapterPosition, isChecked)
        }

        binding.DragHandle.setOnTouchListener { handle, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                Springs.tick(handle)
                touchHelper.startDrag(this)
            }
            false
        }
    }

    private var foreground = 0

    fun bind(item: ListItem, foreground: Int) {
        painting = true
        binding.root.reset()
        binding.EditText.setText(item.body)
        binding.CheckBox.isChecked = item.checked
        // Al reciclar no debe verse la animación de la casilla de otra tarea.
        binding.CheckBox.jumpDrawablesToCurrentState()
        this.foreground = foreground
        showDone(item.checked)
        painting = false
    }

    fun paint(foreground: Int) {
        this.foreground = foreground
        showDone(binding.CheckBox.isChecked)
    }

    /** Tachada pero legible: el texto baja de intensidad sin quedar por debajo del contraste mínimo. */
    private fun showDone(done: Boolean) {
        val field = binding.EditText
        field.isEnabled = !done
        field.paintFlags = if (done) field.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            else field.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        if (foreground != 0) {
            field.setTextColor(if (done) ColorUtils.setAlphaComponent(foreground, 165) else foreground)
            field.setHintTextColor(ColorUtils.setAlphaComponent(foreground, 165))
        }
    }
}
