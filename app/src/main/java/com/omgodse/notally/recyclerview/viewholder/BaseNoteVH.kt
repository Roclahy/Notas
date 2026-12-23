package com.omgodse.notally.recyclerview.viewholder

import com.omgodse.notally.view.Glyphs
import com.omgodse.notally.recyclerview.SecureImages
import com.omgodse.notally.miscellaneous.surface
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.NoteDates
import android.graphics.drawable.Drawable
import android.app.Application
import android.view.ViewGroup
import com.omgodse.notally.preferences.Preferences
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.security.SecureMedia
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.omgodse.notally.R
import com.omgodse.notally.databinding.RecyclerBaseNoteBinding
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.miscellaneous.SmartNoteColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.omgodse.notally.miscellaneous.applySpans
import com.omgodse.notally.preferences.DateFormat
import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Frequency
import com.omgodse.notally.room.Image
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.Reminder
import com.omgodse.notally.room.SpanRepresentation
import com.omgodse.notally.room.Type
import org.ocpsoft.prettytime.PrettyTime
import java.io.File
import java.util.Date

class BaseNoteVH(
    private val binding: RecyclerBaseNoteBinding,
    private val dateFormat: String,
    private val textSize: String,
    private val maxItems: Int,
    maxLines: Int,
    maxTitle: Int,
    listener: ItemListener,
    private val shortFormat: java.text.DateFormat,
    private val folderNames: Map<Long, String>
) : RecyclerView.ViewHolder(binding.root) {

    val bodySize = TextSize.getDisplayBodySize(textSize)
    private var showingLockedNote = false
    private var activeSmartImage: String? = null
    private var smartColorJob: Job? = null
    // Capturados ANTES del primer bind para restaurarlos al reciclar tarjetas.
    private val normalTitleColor = binding.Title.currentTextColor
    private val normalNoteColor = binding.Note.currentTextColor
    private val normalReminderColor = binding.Reminder.currentTextColor
    private val normalItemColor = (binding.LinearLayout.getChildAt(0) as TextView).currentTextColor

    init {
        binding.Title.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getDisplayTitleSize(textSize))
        binding.Note.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySize)
        binding.Reminder.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySize)

        binding.LinearLayout.children.forEach { view ->
            view as TextView
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySize)
        }

        binding.Title.maxLines = maxTitle
        binding.Note.maxLines = maxLines

        binding.root.setOnClickListener {
            listener.onClick(adapterPosition)
        }

        binding.root.setOnLongClickListener {
            // La selección múltiple podría exportar una nota protegida sin PIN.
            if (showingLockedNote) listener.onClick(adapterPosition)
            else listener.onLongClick(adapterPosition)
            return@setOnLongClickListener true
        }
    }

    /** Vista segura cuando falla el formato; no mostrar notas protegidas. */
    fun bindUnreadable(baseNote: BaseNote) {
        smartColorJob?.cancel()
        activeSmartImage = null
        val locked = PinSecurity.noteLocked(binding.root.context, baseNote.id)
        showingLockedNote = locked
        binding.PreviewContent.isVisible = !locked
        binding.LockedPreview.isVisible = locked
        binding.LockedTitle.text = if (locked) binding.root.context.getString(R.string.locked_note) else ""
        binding.ImageView.visibility = View.GONE
        binding.Message.visibility = View.GONE
        SecureImages.clear(binding.ImageView)
        binding.LabelGroup.removeAllViews()
        binding.Title.text = if (locked) binding.root.context.getString(R.string.locked_note)
            else baseNote.title.ifBlank { binding.root.context.getString(R.string.untitled_note_link) }
        binding.Note.text = ""
        binding.Note.visibility = View.GONE
        setColor(Color.DEFAULT)
    }

    fun applyFullSpan(alone: Boolean) {
        val params = binding.root.layoutParams as?
            androidx.recyclerview.widget.StaggeredGridLayoutManager.LayoutParams ?: return
        if (params.isFullSpan != alone) {
            params.isFullSpan = alone
            binding.root.layoutParams = params
        }
    }

    fun updateCheck(checked: Boolean) {
        binding.root.isChecked = checked
    }

    fun bind(baseNote: BaseNote, mediaRoot: File?, checked: Boolean) {
        smartColorJob?.cancel()
        activeSmartImage = null
        updateCheck(checked)
        val locked = PinSecurity.noteLocked(binding.root.context, baseNote.id)
        showingLockedNote = locked
        binding.PreviewContent.isVisible = !locked
        binding.LockedPreview.isVisible = locked
        if (locked) {
            // Título separado abajo, candado centrado en la tarjeta.
            // No se muestra ninguna parte del contenido ni los adjuntos.
            binding.LockedTitle.text = baseNote.title.ifBlank {
                binding.root.context.getString(R.string.locked_note)
            }
            binding.Title.text = ""
            binding.Note.text = ""
            SecureImages.clear(binding.ImageView)
            binding.LabelGroup.removeAllViews()
            setColor(Color.DEFAULT)
            return
        }
        binding.LockedTitle.text = ""
        binding.Space.isVisible = true
        binding.LabelGroup.isVisible = true

        when (baseNote.type) {
            Type.NOTE -> bindNote(baseNote.body, baseNote.spans)
            Type.LIST -> bindList(baseNote.items)
        }

        setColor(baseNote.color)
        setMeta(baseNote)
        if (baseNote.color == Color.INTELLIGENT &&
            baseNote.images.isNotEmpty() && mediaRoot != null) {
            val first = baseNote.images[0].name
            val expected = "${baseNote.id}/$first"
            activeSmartImage = expected
            val app = binding.root.context.applicationContext as Application
            smartColorJob = CoroutineScope(Dispatchers.Main).launch {
                val sampled = SmartNoteColor.dominant(app, mediaRoot, first)
                if (sampled != null && activeSmartImage == expected && !showingLockedNote) {
                    val rgb = SmartNoteColor.actualColor(sampled)
                    binding.root.strokeWidth = 0
                    binding.root.setCardBackgroundColor(rgb)
                    applySmartTextContrast(rgb)
                }
            }
        }
        setImages(baseNote.images, mediaRoot)
        setReminder(baseNote.reminder)

        // Si no hay título, usa la primera línea del texto como título visual.
        val firstLine = if (baseNote.type == Type.NOTE) baseNote.body.lineSequence().firstOrNull().orEmpty() else ""
        val displayTitle = baseNote.title.ifBlank { if (baseNote.type == Type.LIST) binding.root.context.getString(R.string.task_list) else firstLine }
        binding.Title.text = displayTitle
        binding.Title.isVisible = displayTitle.isNotEmpty()
        if (baseNote.type == Type.NOTE && baseNote.title.isBlank() && firstLine.isNotBlank()) {
            val remainder = baseNote.body.removePrefix(firstLine).trimStart('\n')
            binding.Note.text = remainder
            binding.Note.isVisible = remainder.isNotEmpty()
        }

        Operations.bindLabels(binding.LabelGroup, baseNote.labels, bodySize)

        if (isEmpty(baseNote)) {
            binding.Title.setText(getEmptyMessage(baseNote))
            binding.Title.visibility = View.VISIBLE
        }
    }

    private fun bindNote(body: String, spans: List<SpanRepresentation>) {
        binding.LinearLayout.visibility = View.GONE

        binding.Note.text = body.applySpans(spans)
        binding.Note.isVisible = body.isNotEmpty()
    }

    private fun bindList(items: List<ListItem>) {
        val remaining = items.count { !it.checked }
        binding.Note.text = binding.root.context.resources.getQuantityString(R.plurals.task_items_summary, remaining, remaining)
        // Las tareas ya se ven debajo; el recuento solo hace falta si están todas hechas.
        binding.Note.visibility = if (items.isNotEmpty() && remaining == 0) View.VISIBLE else View.GONE
        if (remaining == 0) binding.Note.setText(R.string.notas_all_done)

        if (items.isEmpty()) {
            binding.LinearLayout.visibility = View.GONE
        } else {
            binding.LinearLayout.visibility = View.VISIBLE

            val (filteredList, hidden) = com.omgodse.notally.recyclerview.ChecklistLayout
                .preview(items, minOf(maxItems, binding.LinearLayout.childCount - 1))
            binding.LinearLayout.children.forEachIndexed { index, view ->
                if (view.id != R.id.ItemsRemaining) {
                    if (index < filteredList.size) {
                        val item = filteredList[index]
                        view as TextView
                        view.text = item.body
                        handleChecked(view, item.checked)
                        view.visibility = View.VISIBLE
                    } else view.visibility = View.GONE
                }
            }

            if (hidden > 0) {
                binding.ItemsRemaining.visibility = View.VISIBLE
                binding.ItemsRemaining.text = binding.root.context.getString(R.string.notas_more_items, hidden)
            } else binding.ItemsRemaining.visibility = View.GONE
        }
    }


    private fun setMeta(note: BaseNote) {
        val context = binding.root.context
        val meta = android.text.SpannableStringBuilder()
        NoteDates.short(context, note.timestamp, dateFormat)?.let(meta::append)
        val folder = folderNames[note.notebookId]
        if (!folder.isNullOrBlank()) {
            if (meta.isNotEmpty()) meta.append("  ·  ")
            Glyphs.append(meta, context, R.drawable.notas_nav_folder,
                binding.Date.currentTextColor, context.dp(13), context.dp(4))
            meta.append(folder)
        }
        binding.Date.text = meta
        binding.Date.isVisible = meta.isNotEmpty()
    }

    /** El texto vuelve a sus colores normales cuando RecyclerView recicla la tarjeta. */
    private fun applySmartTextContrast(rgb: Int?) {
        val foreground = if (rgb == null) normalTitleColor else SmartNoteColor.textColor(rgb)
        val secondary = if (rgb == null) normalNoteColor
            else androidx.core.graphics.ColorUtils.setAlphaComponent(foreground, 229)
        val metadata = if (rgb == null)
            ContextCompat.getColor(binding.root.context, R.color.NotasMuted)
        else androidx.core.graphics.ColorUtils.setAlphaComponent(foreground, 211)
        binding.Title.setTextColor(foreground)
        binding.Note.setTextColor(secondary)
        binding.Date.setTextColor(metadata)
        binding.Reminder.setTextColor(if (rgb == null) normalReminderColor else secondary)
        binding.LinearLayout.children.forEach { view ->
            if (view is TextView) {
                view.setTextColor(if (rgb == null) normalItemColor else secondary)
            }
        }
    }

    private fun setColor(color: Color) {
        val context = binding.root.context
        applySmartTextContrast(null)

        val effectiveColor = if (color == Color.INTELLIGENT) Color.DEFAULT else color
        binding.root.strokeWidth = 0
        binding.root.cardElevation = 0f
        binding.root.setCardBackgroundColor(
            if (effectiveColor == Color.DEFAULT) context.surface
            else Operations.extractColor(effectiveColor, context))
    }

    private fun setImages(images: List<Image>, mediaRoot: File?) {
        if (images.isNotEmpty()) {
            binding.ImageView.visibility = View.VISIBLE
            binding.Message.visibility = View.GONE

            SecureImages.load(binding.ImageView, mediaRoot?.let { File(it, images[0].name) }) {
                binding.Message.visibility = View.VISIBLE
            }
        } else {
            binding.ImageView.visibility = View.GONE
            binding.Message.visibility = View.GONE
            SecureImages.clear(binding.ImageView)
        }
    }

    private fun setReminder(reminder: Reminder?) {
        if (reminder != null) {
            val date = shortFormat.format(reminder.timestamp)
            val context = binding.root.context
            binding.Reminder.text = when (reminder.frequency) {
                Frequency.ONCE -> date
                Frequency.DAILY -> context.getString(R.string.repeats_daily, date)
                Frequency.MONTHLY -> context.getString(R.string.repeats_monthly, date)
            }
            binding.Reminder.visibility = View.VISIBLE
        } else binding.Reminder.visibility = View.GONE
    }


    private fun isEmpty(baseNote: BaseNote): Boolean {
        return when (baseNote.type) {
            Type.NOTE -> baseNote.title.isBlank() && baseNote.body.isBlank() && baseNote.images.isEmpty()
            Type.LIST -> baseNote.title.isBlank() && baseNote.items.isEmpty() && baseNote.images.isEmpty()
        }
    }

    private fun getEmptyMessage(baseNote: BaseNote): Int {
        return when (baseNote.type) {
            Type.NOTE -> R.string.empty_note
            Type.LIST -> R.string.empty_list
        }
    }

    private fun handleChecked(textView: TextView, checked: Boolean) {
        if (checked) {
            textView.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.notas_task_checkmark_circle02_small, 0, 0, 0)
        } else textView.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.checkbox_outline_16, 0, 0, 0)
    }
}