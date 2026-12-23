package com.omgodse.notally.recyclerview.viewholder

import com.omgodse.notally.view.Springs
import android.text.SpannableStringBuilder
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.R
import com.omgodse.notally.databinding.RecyclerNoteRowBinding
import com.omgodse.notally.miscellaneous.NoteDates
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.miscellaneous.SmartNoteColor
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.goldInk
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.mutedInk
import com.omgodse.notally.miscellaneous.pressable
import com.omgodse.notally.miscellaneous.surface
import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.recyclerview.SecureImages
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Type
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.view.Glyphs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat

/** Nota como fila de la lista agrupada: título, una línea de contenido y sus datos. */
class NoteRowVH(
    val binding: RecyclerNoteRowBinding,
    private val dateFormat: String,
    textSize: String,
    maxTitle: Int,
    private val shortFormat: DateFormat,
    private val folderNames: Map<Long, String>,
    listener: ItemListener
) : RecyclerView.ViewHolder(binding.root) {

    private val context = binding.root.context
    private var locked = false
    private var smartColorJob: Job? = null
    private var primary = context.ink
    private var secondary = context.mutedInk

    init {
        binding.Title.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getDisplayTitleSize(textSize))
        binding.Preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getDisplayBodySize(textSize))
        binding.Title.maxLines = maxTitle
        binding.Content.setOnClickListener { listener.onClick(adapterPosition) }
        binding.Content.setOnLongClickListener {
            // La selección múltiple podría exportar una nota protegida sin PIN.
            if (locked) listener.onClick(adapterPosition) else listener.onLongClick(adapterPosition)
            true
        }
    }

    val isLocked get() = locked

    /** Nota que muestra la fila ahora mismo; cambia al reciclarse. */
    var noteId = 0L
        private set

    fun setEdges(first: Boolean, last: Boolean) = binding.root.setEdges(first, last)

    fun updateCheck(checked: Boolean) {
        binding.Check.isVisible = checked
        binding.Content.isSelected = checked
        binding.Content.foreground = context.pressable()
        if (checked) binding.Content.stateDescriptionCompat(context.getString(R.string.notas_selected))
        else binding.Content.stateDescriptionCompat(null)
    }

    fun bind(note: BaseNote, mediaRoot: File?, checked: Boolean) {
        smartColorJob?.cancel()
        noteId = note.id
        Springs.stop(binding.Content)
        binding.Content.translationX = 0f
        binding.PinAction.isInvisible = true
        binding.DeleteAction.isInvisible = true
        binding.PinIcon.setImageResource(if (note.pinned) R.drawable.unpin else R.drawable.solar_pin_bold)
        locked = PinSecurity.noteLocked(context, note.id)
        updateCheck(checked)
        applyColors(if (locked) Color.DEFAULT else note.color)
        render(note)

        val image = note.images.firstOrNull()?.name?.takeIf { !locked && mediaRoot != null }
        binding.Thumbnail.isVisible = image != null
        if (image == null) SecureImages.clear(binding.Thumbnail)
        else {
            SecureImages.load(binding.Thumbnail, File(mediaRoot, image)) { binding.Thumbnail.isVisible = false }
            if (note.color == Color.INTELLIGENT) smartColorJob = CoroutineScope(Dispatchers.Main).launch {
                val app = context.applicationContext as android.app.Application
                val sampled = SmartNoteColor.dominant(app, mediaRoot, image) ?: return@launch
                val rgb = SmartNoteColor.actualColor(sampled)
                paint(rgb, SmartNoteColor.textColor(rgb))
                render(note)
            }
        }
    }

    /** Si el formato de una nota falla, la fila sigue siendo segura y utilizable. */
    fun bindUnreadable(note: BaseNote) {
        smartColorJob?.cancel()
        noteId = note.id
        Springs.stop(binding.Content)
        binding.Content.translationX = 0f
        locked = PinSecurity.noteLocked(context, note.id)
        applyColors(Color.DEFAULT)
        binding.Title.text = if (locked) context.getString(R.string.locked_note)
            else note.title.ifBlank { context.getString(R.string.untitled_note_link) }
        binding.Preview.isVisible = false
        binding.Meta.isVisible = false
        binding.Thumbnail.isVisible = false
        SecureImages.clear(binding.Thumbnail)
    }

    private fun render(note: BaseNote) {
        val accent = if (primary == context.ink) context.goldInk else primary
        val title = SpannableStringBuilder()
        if (note.pinned) Glyphs.append(title, context, R.drawable.solar_pin_bold, accent, dp(14), dp(5))
        if (locked) Glyphs.append(title, context, R.drawable.notas_lock, accent, dp(15), dp(5))
        val lines = if (note.type == Type.NOTE) note.body.lineSequence()
            .map { it.replace("\uFFFC", "").trim() }.filter { it.isNotEmpty() }.take(2).toList() else emptyList()
        // Sin título, la primera línea del texto hace de título.
        val fallback = note.title.isBlank() && !locked
        title.append(when {
            note.title.isNotBlank() -> note.title
            locked -> context.getString(R.string.locked_note)
            note.type == Type.LIST -> context.getString(R.string.task_list)
            else -> lines.firstOrNull() ?: context.getString(R.string.empty_note)
        })
        binding.Title.text = title

        val pending = note.items.filter { !it.checked && it.body.isNotBlank() }
        binding.Preview.isVisible = !locked
        binding.Preview.text = when {
            locked -> null
            note.type == Type.LIST -> when {
                pending.isNotEmpty() -> pending.joinToString(", ") { it.body }
                note.items.isEmpty() -> context.getString(R.string.empty_list)
                else -> context.getString(R.string.notas_all_done)
            }
            else -> lines.getOrNull(if (fallback) 1 else 0) ?: context.getString(R.string.notas_no_text)
        }
        renderMeta(note)
    }

    private fun renderMeta(note: BaseNote) {
        val meta = SpannableStringBuilder()
        fun part(icon: Int, value: String?) {
            if (value.isNullOrBlank()) return
            if (meta.isNotEmpty()) meta.append("  ·  ")
            if (icon != 0) Glyphs.append(meta, context, icon, secondary, dp(13), dp(4))
            meta.append(value)
        }
        // Una nota bloqueada no revela su fecha, carpeta ni etiquetas.
        if (!locked) {
            part(0, NoteDates.short(context, note.timestamp, dateFormat))
            part(R.drawable.notas_nav_folder, folderNames[note.notebookId])
            part(R.drawable.reminder, note.reminder?.let { shortFormat.format(it.timestamp) })
            part(R.drawable.label, note.labels.joinToString(", "))
        }
        binding.Meta.text = meta
        binding.Meta.isVisible = meta.isNotEmpty()
    }

    private fun applyColors(color: Color) {
        if (color == Color.DEFAULT || color == Color.INTELLIGENT) paint(context.surface, null)
        else paint(Operations.extractColor(color, context), context.ink)
    }

    private fun paint(background: Int, text: Int?) {
        primary = text ?: context.ink
        secondary = if (text == null) context.mutedInk else ColorUtils.setAlphaComponent(text, 205)
        binding.Content.setBackgroundColor(background)
        binding.Title.setTextColor(primary)
        binding.Preview.setTextColor(secondary)
        binding.Meta.setTextColor(secondary)
    }

    private fun dp(value: Int) = context.dp(value)
}

private fun android.view.View.stateDescriptionCompat(value: CharSequence?) =
    androidx.core.view.ViewCompat.setStateDescription(this, value)
