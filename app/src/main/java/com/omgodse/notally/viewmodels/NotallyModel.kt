package com.omgodse.notally.viewmodels

import com.omgodse.notally.room.dao.newUuid
import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.widget.Toast
import androidx.core.text.getSpans
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.omgodse.notally.AttachmentDeleteService
import com.omgodse.notally.MarkerSpan
import com.omgodse.notally.view.InlineImageRefSpan
import com.omgodse.notally.view.InlineNoteImageSpan
import android.text.style.BackgroundColorSpan
import com.omgodse.notally.Progress
import com.omgodse.notally.R
import com.omgodse.notally.ReminderReceiver
import com.omgodse.notally.image.Event
import com.omgodse.notally.image.ImageError
import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.security.SecureMedia
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.miscellaneous.applySpans
import com.omgodse.notally.preferences.BetterLiveData
import com.omgodse.notally.preferences.Preferences
import com.omgodse.notally.room.Audio
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Image
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.NotallyDatabase
import com.omgodse.notally.room.Reminder
import com.omgodse.notally.room.SpanRepresentation
import com.omgodse.notally.room.Type
import com.omgodse.notally.widget.WidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

class NotallyModel(private val app: Application) : AndroidViewModel(app) {

    private val database = NotallyDatabase.getDatabase(app)
    private val baseNoteDao = database.getBaseNoteDao()

    val textSize = Preferences.getInstance(app).textSize.value

    var isNewNote = true
    var isFirstInstance = true
    private val saveMutex = Mutex()

    var type = Type.NOTE

    var id = 0L
    /** Identidad estable: permite recuperar una nota nueva si Android cierra la app. */
    var uuid = newUuid()
    var folder = Folder.NOTES
    var notebookId = 0L
    var wallpaperName = ""
    val color = BetterLiveData(Color.DEFAULT)

    var title = String()
    val pinned = BetterLiveData(false)
    var timestamp = System.currentTimeMillis()

    val labels = BetterLiveData(ArrayList<String>())

    var body: Editable = SpannableStringBuilder()

    val items = ArrayList<ListItem>()
    val images = BetterLiveData<List<Image>>(emptyList())
    val audios = BetterLiveData<List<Audio>>(emptyList())

    val addingImages = MutableLiveData<Progress>()
    val eventBus = MutableLiveData<Event<List<ImageError>>>()

    var imageRoot = IO.getExternalImagesDirectory(app)
    var audioRoot = IO.getExternalAudioDirectory(app)

    val reminder = MutableLiveData<Reminder?>(null)
    private val manager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    val searchBus = MutableLiveData<Event<Int>>()
    val searchEnabled = BetterLiveData(false)
    var query = String()
    private var lastQuery = String()
    val marker = MarkerSpan(0) // Temporary color, NotallyActivity will assign actual color

    fun addAudio() {
        viewModelScope.launch {
            val audio = withContext(Dispatchers.IO) {
                /*
                Regenerate because the directory may have been deleted between the time of activity creation
                and audio recording
                */
                audioRoot = IO.getExternalAudioDirectory(app)
                requireNotNull(audioRoot) { "audioRoot is null" }

                /*
                If we have reached this point, an SD card (emulated or real) exists and audioRoot
                is not null. audioRoot.exists() can be false if the folder `Audio` has been deleted after
                the previous line, but audioRoot itself can't be null
                */
                val original = IO.getTempAudioFile(app)
                val name = "${UUID.randomUUID()}.m4a"
                val final = File(audioRoot, name)
                val input = FileInputStream(original)
                IO.copyStreamToFile(input, final)

                original.delete()

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(final.path)
                    val duration = requireNotNull(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))
                    SecureMedia.encryptInPlace(app, final)
                    Audio(name, duration.toLong(), System.currentTimeMillis())
                } finally { retriever.release() }
            }
            val copy = ArrayList(audios.value)
            copy.add(audio)
            audios.value = copy
            updateAudios()
        }
    }

    fun deleteAudio(audio: Audio) {
        viewModelScope.launch {
            val copy = ArrayList(audios.value)
            copy.remove(audio)
            audios.value = copy
            updateAudios()
            AttachmentDeleteService.start(app, arrayListOf(audio))
        }
    }


    fun addImages(uris: Array<Uri>) {
        val unknownName = app.getString(R.string.unknown_name)
        val unknownError = app.getString(R.string.unknown_error)
        val invalidImage = app.getString(R.string.invalid_image)
        val formatNotSupported = app.getString(R.string.image_format_not_supported)
        val errorWhileRenaming = app.getString(R.string.error_while_renaming_image)

        viewModelScope.launch {
            addingImages.value = Progress(true, 0, uris.size, false)

            val successes = ArrayList<Image>()
            val errors = ArrayList<ImageError>()

            uris.forEachIndexed { index, uri ->
                withContext(Dispatchers.IO) {
                    val document = requireNotNull(DocumentFile.fromSingleUri(app, uri))
                    val displayName = document.name ?: unknownName
                    try {
                        /*
                        Regenerate because the directory may have been deleted between the time of activity creation
                        and image addition
                         */
                        imageRoot = IO.getExternalImagesDirectory(app)
                        requireNotNull(imageRoot) { "externalRoot is null" }

                        /*
                        If we have reached this point, an SD card (emulated or real) exists and externalRoot
                        is not null. externalRoot.exists() can be false if the folder `Images` has been deleted after
                        the previous line, but externalRoot itself can't be null
                        */
                        val temp = File(imageRoot, "Temp")

                        val inputStream = requireNotNull(app.contentResolver.openInputStream(uri))
                        IO.copyStreamToFile(inputStream, temp)

                        val options = BitmapFactory.Options()
                        options.inJustDecodeBounds = true
                        BitmapFactory.decodeFile(temp.path, options)
                        val mimeType = options.outMimeType

                        if (mimeType != null) {
                            val extension = getExtensionForMimeType(mimeType)
                            if (extension != null) {
                                val name = "${UUID.randomUUID()}.$extension"
                                if (IO.renameFile(temp, name)) {
                                    SecureMedia.encryptInPlace(app, File(imageRoot, name))
                                    successes.add(Image(name, mimeType))
                                } else {
                                    // I don't expect this error to ever happen but just in case
                                    errors.add(ImageError(displayName, errorWhileRenaming))
                                }
                            } else errors.add(ImageError(displayName, formatNotSupported))
                        } else errors.add(ImageError(displayName, invalidImage))
                    } catch (exception: Exception) {
                        errors.add(ImageError(displayName, unknownError))
                        Operations.log(app, exception)
                    }
                }

                addingImages.value = Progress(true, index + 1, uris.size, false)
            }

            addingImages.value = Progress(false, 0, 0, false)

            if (successes.isNotEmpty()) {
                val copy = ArrayList(images.value)
                copy.addAll(successes)
                images.value = copy
                updateImages()
            }

            if (errors.isNotEmpty()) {
                eventBus.value = Event(errors)
            }
        }
    }

    fun deleteImages(list: ArrayList<Image>) {
        viewModelScope.launch {
            val copy = ArrayList(images.value)
            copy.removeAll(list)
            images.value = copy
            updateImages()
            AttachmentDeleteService.start(app, list)
        }
    }

    private fun getExtensionForMimeType(type: String): String? {
        return when (type) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            else -> null
        }
    }


    fun closeSearch() {
        searchEnabled.value = false
        lastQuery = String()
        body.removeSpan(marker)
    }

    fun findNext() {
        if (query.isNotEmpty()) {
            if (query != lastQuery) {
                body.removeSpan(marker)
            }
            val lastIndex = body.getSpanEnd(marker)
            var index = body.indexOf(query, lastIndex + 1, ignoreCase = true)
            if (index == -1) {
                index = body.indexOf(query, ignoreCase = true)
            }
            if (index != -1) {
                val start = index
                val end = index + query.length
                body.setSpan(marker, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                searchBus.value = Event(end)
            } else {
                Toast.makeText(app, R.string.notas_find_no_results, Toast.LENGTH_SHORT).show()
            }
            lastQuery = query
        }
    }

    fun findPrevious() {
        if (query.isNotEmpty()) {
            if (query != lastQuery) {
                body.removeSpan(marker)
            }
            val startIndex = body.getSpanStart(marker)
            var index = body.lastIndexOf(query, startIndex - 1, ignoreCase = true)
            if (index == -1) {
                index = body.lastIndexOf(query, ignoreCase = true)
            }
            if (index != -1) {
                val start = index
                val end = index + query.length
                body.setSpan(marker, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                searchBus.value = Event(end)
            } else {
                Toast.makeText(app, R.string.notas_find_no_results, Toast.LENGTH_SHORT).show()
            }
            lastQuery = query
        }
    }


    fun togglePin() {
        pinned.value = !pinned.value
    }

    fun deleteReminder() {
        viewModelScope.launch {
            if (reminder.value != null) {
                if (id > 0L) ReminderReceiver.deleteReminders(app, manager, listOf(id))
                reminder.value = null
                updateReminder()
            }
        }
    }

    fun setReminder(reminder: Reminder) {
        viewModelScope.launch {
            val alreadyPersisted = id > 0L
            this@NotallyModel.reminder.value = reminder
            val savedId = saveNote()
            // saveNote schedules the reminder on the initial insert.
            // Never schedule an orphan reminder against id 0.
            if (alreadyPersisted && savedId > 0L) {
                ReminderReceiver.setReminder(app, manager, savedId, reminder.timestamp)
            }
        }
    }


    suspend fun setState(id: Long) {
        if (id != 0L) {
            isNewNote = false

            // Cache.list is only a navigation snapshot. Reusing it here can
            // silently discard the latest saved URL spans when reopening a note.
            val baseNote = withContext(Dispatchers.IO) { baseNoteDao.get(id) }

            if (baseNote != null) {
                this.id = id
                // Manda el tipo guardado: ningún editor debe convertir una lista en nota.
                type = baseNote.type
                folder = baseNote.folder
                notebookId = baseNote.notebookId
                wallpaperName = baseNote.wallpaperName
                color.value = baseNote.color

                title = baseNote.title
                pinned.value = baseNote.pinned
                timestamp = baseNote.timestamp
                if (baseNote.uuid.isNotBlank()) uuid = baseNote.uuid

                labels.value = ArrayList(baseNote.labels)

                body = baseNote.body.applySpans(baseNote.spans)

                items.clear()
                items.addAll(baseNote.items)

                images.value = baseNote.images
                audios.value = baseNote.audios
                reminder.value = baseNote.reminder
            } else {
                createBaseNote()
                Toast.makeText(app, R.string.cant_find_note, Toast.LENGTH_LONG).show()
            }
        } else createBaseNote()
    }

    private fun createBaseNote() {
        // New notes and tasks start in memory; there is no empty Room row.
        id = 0L
        isNewNote = true
    }


    suspend fun deleteBaseNote() {
        // Un guardado en curso no debe volver a crear la nota recién borrada.
        saveMutex.withLock { withContext(Dispatchers.IO) { baseNoteDao.delete(id) } }
        if (PinSecurity.noteLocked(app, id)) PinSecurity.removeNotePin(app, id)
        WidgetProvider.sendBroadcast(app, id)
        val attachments = ArrayList(images.value + audios.value)
        if (attachments.isNotEmpty()) {
            AttachmentDeleteService.start(app, attachments)
        }
        val copy = reminder.value
        if (copy != null) {
            ReminderReceiver.deleteReminders(app, manager, listOf(id))
        }
    }

    /** A title, visible body text, a written checklist item or an attached
     * photo, drawing or audio is content. An untouched empty checklist row,
     * whitespace, colors, tags and reminders alone do not create a note. */
    fun hasMeaningfulContent(): Boolean =
        title.isNotBlank() ||
            (type == Type.NOTE && body.toString().replace("\uFFFC", "").isNotBlank()) ||
            (type == Type.LIST && items.any { it.body.isNotBlank() }) ||
            images.value.isNotEmpty() ||
            audios.value.isNotEmpty()

    suspend fun saveNote(): Long = saveMutex.withLock {
        if (!hasMeaningfulContent() && isNewNote) {
            // Only discard a newly-created draft from this editor session.
            // Previously existing notes are never deleted automatically.
            if (id > 0L) {
                val oldId = id
                withContext(Dispatchers.IO) { baseNoteDao.delete(oldId) }
                id = 0L
                if (reminder.value != null) {
                    ReminderReceiver.deleteReminders(app, manager, listOf(oldId))
                }
                WidgetProvider.sendBroadcast(app, oldId)
            }
            return@withLock 0L
        }

        val firstSave = id == 0L
        // Capture the actual Editable and its link spans before DB insertion.
        val snapshot = try {
            withContext(Dispatchers.Main.immediate) { getBaseNote() }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            throw error
        }
        val savedId = withContext(Dispatchers.IO) {
            val stored = if (id > 0L) baseNoteDao.get(id) else null
            when {
                // Abrir y cerrar una nota no escribe nada ni despierta la copia de Drive.
                stored != null && snapshot.sameAs(stored) -> stored.id
                else -> {
                    // Fijar, colorear o mover no cuenta como editar el contenido.
                    val edited = stored == null || !snapshot.sameContent(stored)
                    val savedAt = if (edited) System.currentTimeMillis() else stored!!.modifiedAt
                    baseNoteDao.insert(snapshot.copy(modifiedAt = savedAt)).also { newId ->
                        // Al pasar por la papelera se silencia o se recupera el aviso.
                        if (stored != null && stored.folder != snapshot.folder)
                            ReminderReceiver.sync(app, longArrayOf(newId))
                    }
                }
            }
        }
        if (firstSave) {
            id = savedId
            reminder.value?.let {
                ReminderReceiver.setReminder(app, manager, savedId, it.timestamp)
            }
        }
        savedId
    }

    private suspend fun updateImages() {
        // The first successful image import is meaningful content.
        saveNote()
    }

    private suspend fun updateAudios() {
        saveNote()
    }

    private suspend fun updateReminder() {
        if (id > 0L) {
            withContext(Dispatchers.IO) { baseNoteDao.updateReminder(id, reminder.value) }
        }
    }

    private fun getBaseNote(): BaseNote {
        val body = this.body.trimEnd().toString()
        val spans = clampSpans(getFilteredSpans(this.body), body.length)
        val items = this.items.filter { item -> item.body.isNotBlank() }
        return BaseNote(id, type, folder, color.value, title, pinned.value, timestamp, labels.value, body, spans, items, images.value, audios.value, reminder.value, notebookId, wallpaperName, uuid)
    }

    /** El texto se recorta al guardar: ningún estilo puede quedar fuera de rango. */
    private fun clampSpans(spans: ArrayList<SpanRepresentation>, length: Int): ArrayList<SpanRepresentation> {
        val result = ArrayList<SpanRepresentation>(spans.size)
        for (span in spans) {
            if (span.start >= length) continue
            result.add(if (span.end > length) span.copy(end = length) else span)
        }
        return result
    }

    private fun getFilteredSpans(spanned: Spanned): ArrayList<SpanRepresentation> {
        val representations = LinkedHashSet<SpanRepresentation>()
        spanned.getSpans<CharacterStyle>().forEach { span ->
            if (span !is MarkerSpan) {
                val end = spanned.getSpanEnd(span)
                val start = spanned.getSpanStart(span)
                val representation = SpanRepresentation(false, false, false, false, false, start, end)

                when (span) {
                    is StyleSpan -> {
                        representation.bold = span.style == Typeface.BOLD
                        representation.italic = span.style == Typeface.ITALIC
                    }

                    is URLSpan -> {
                        representation.link = true
                        representation.url = span.url
                    }
                    is TypefaceSpan -> representation.monospace = span.family == "monospace"
                    is StrikethroughSpan -> representation.strikethrough = true
                    is BackgroundColorSpan -> representation.highlighted = true
                    is InlineNoteImageSpan -> representation.imageName = span.imageName
                    is InlineImageRefSpan -> representation.imageName = span.imageName
                }

                if (representation.isNotUseless()) {
                    representations.add(representation)
                }
            }
        }
        return getFilteredRepresentations(ArrayList(representations))
    }

    private fun getFilteredRepresentations(representations: ArrayList<SpanRepresentation>): ArrayList<SpanRepresentation> {
        // Sin recursión, sin mutar claves de hash y sin perder el destino URL.
        val merged = LinkedHashMap<Pair<Int, Int>, SpanRepresentation>()
        for (rep in representations) {
            val key = rep.start to rep.end
            val current = merged[key]
            if (current == null) {
                merged[key] = rep.copy()
            } else {
                current.bold = current.bold || rep.bold
                current.italic = current.italic || rep.italic
                current.monospace = current.monospace || rep.monospace
                current.strikethrough = current.strikethrough || rep.strikethrough
                current.highlighted = current.highlighted || rep.highlighted
                current.link = current.link || rep.link
                if (!rep.url.isNullOrBlank()) current.url = rep.url
                if (rep.imageName != null) current.imageName = rep.imageName
            }
        }
        return ArrayList(merged.values)
    }

}