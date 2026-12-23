package com.omgodse.notally.room.dao

import com.omgodse.notally.room.Type
import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.omgodse.notally.room.Audio
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.IdReminder
import com.omgodse.notally.room.Image
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.Reminder
import com.omgodse.notally.room.SpanRepresentation
import com.omgodse.notally.security.SecureFields

/**
 * Índice local de vínculos: evita descifrar el cuerpo y los adjuntos de
 * todas las notas para mostrar el selector o las referencias entrantes.
 */
data class NoteLinkIndexRow(
    val id: Long,
    val title: String,
    val spans: List<SpanRepresentation>
)


private val decryptExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
    Thread(task, "Notas-decrypt").apply { isDaemon = true }
}

/**
 * Descifrar todas las notas con LiveData.map ocurre en el hilo principal.
 * Aquí se hace en un hilo propio y solo se publica el resultado más reciente.
 */
private fun <T, R> LiveData<T>.mapOnIo(transform: (T) -> R): LiveData<R> {
    val result = androidx.lifecycle.MediatorLiveData<R>()
    val version = java.util.concurrent.atomic.AtomicInteger()
    result.addSource(this) { value ->
        val mine = version.incrementAndGet()
        decryptExecutor.execute {
            // Si ya llegó una lista más nueva, no gastar batería descifrando esta.
            if (mine != version.get()) return@execute
            try {
                val mapped = transform(value)
                if (mine == version.get()) result.postValue(mapped)
            } catch (error: Exception) {
                // Se conserva la última lista válida en lugar de cerrar la app.
                android.util.Log.e("NotasDecrypt", "List refresh failed: ${error.javaClass.simpleName}")
            }
        }
    }
    return result
}

fun newUuid(): String = java.util.UUID.randomUUID().toString().replace("-", "")

@Dao
abstract class BaseNoteDao {
    private fun BaseNote.sealed() = copy(
        title = SecureFields.seal(title, "title"),
        body = SecureFields.seal(body, "body"))
    private fun BaseNote.opened() = copy(
        title = SecureFields.open(title, "title"),
        body = SecureFields.open(body, "body"))
    private fun List<BaseNote>.opened() = map { it.opened() }


    @Query("SELECT id,title,spans FROM BaseNote WHERE folder = 'NOTES' ORDER BY timestamp DESC")
    abstract fun getLinkIndexStored(): List<NoteLinkIndexRow>

    fun getLinkIndex(): List<NoteLinkIndexRow> =
        getLinkIndexStored().map { it.copy(title = SecureFields.open(it.title, "title")) }

    @RawQuery
    abstract fun query(query: SupportSQLiteQuery): Int


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertStored(baseNote: BaseNote): Long
    suspend fun insert(baseNote: BaseNote): Long = insertStored(withUuid(baseNote).sealed())

    @Query("SELECT id FROM BaseNote WHERE uuid = :uuid LIMIT 1")
    abstract fun getIdByUuid(uuid: String): Long?

    @Query("SELECT uuid FROM BaseNote WHERE id = :id")
    abstract fun getUuid(id: Long): String?

    /** Una edición conserva el uuid guardado; una nota nueva recibe uno nuevo. */
    private fun withUuid(note: BaseNote): BaseNote {
        if (note.uuid.isNotBlank()) return note
        val stored = if (note.id > 0L) getUuid(note.id) else null
        return note.copy(uuid = stored?.takeIf { it.isNotBlank() } ?: newUuid())
    }

    @Insert
    abstract suspend fun insertStored(baseNotes: List<BaseNote>): List<Long>
    suspend fun insert(baseNotes: List<BaseNote>): List<Long> =
        insertStored(baseNotes.map { withUuid(it).sealed() })


    @Query(
        "INSERT INTO BaseNote (type, folder, color, title, pinned, timestamp, labels, body, spans, items, images, audios, notebookId, wallpaperName, uuid, modifiedAt)\n" +
                "SELECT type, folder, color, title, pinned, timestamp, labels, body, spans, items, images, audios, notebookId, wallpaperName, lower(hex(randomblob(16))), modifiedAt\n" +
                "FROM BaseNote WHERE id IN (:ids)"
    )
    abstract suspend fun copy(ids: LongArray)


    @Query("DELETE FROM BaseNote WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM BaseNote WHERE id IN (:ids)")
    abstract suspend fun delete(ids: LongArray)

    @Query("DELETE FROM BaseNote WHERE folder = :folder")
    abstract suspend fun deleteFrom(folder: Folder)


    // La vista general no muestra el contenido de carpetas protegidas.
    @Query("""SELECT * FROM BaseNote
        WHERE folder = :folder AND (
            (:notebookId = -1 AND (notebookId = 0 OR notebookId NOT IN
                (SELECT id FROM NotebookFolder WHERE passwordHash != '')))
            OR (notebookId = :notebookId AND :notebookId != -1)
        ) ORDER BY pinned DESC, timestamp DESC""")
    abstract fun getFromNotebookStored(folder: Folder, notebookId: Long): LiveData<List<BaseNote>>

    fun getFromNotebook(folder: Folder, notebookId: Long): LiveData<List<BaseNote>> =
        getFromNotebookStored(folder, notebookId).mapOnIo { it.opened() }

    @Query("UPDATE BaseNote SET notebookId = :notebookId WHERE id = :id")
    abstract suspend fun moveToNotebook(id: Long, notebookId: Long)

    /** Conserva contenido, adjuntos y estados; no mueve elementos de la papelera. */
    @Query("UPDATE BaseNote SET notebookId = :notebookId WHERE id IN (:ids) AND folder = 'NOTES'")
    abstract suspend fun moveToNotebook(ids: LongArray, notebookId: Long): Int

    @Query("""SELECT * FROM BaseNote WHERE folder = :folder AND
        (notebookId = 0 OR notebookId NOT IN
            (SELECT id FROM NotebookFolder WHERE passwordHash != ''))
        ORDER BY pinned DESC, timestamp DESC""")
    abstract fun getFromStored(folder: Folder): LiveData<List<BaseNote>>

    fun getFrom(folder: Folder): LiveData<List<BaseNote>> =
        getFromStored(folder).mapOnIo { it.opened() }

    @Query("""SELECT * FROM BaseNote WHERE folder = 'NOTES'
        AND (notebookId = 0 OR notebookId NOT IN
             (SELECT id FROM NotebookFolder WHERE passwordHash != ''))
        ORDER BY pinned DESC, timestamp DESC""")
    abstract suspend fun getAllNotesStored(): List<BaseNote>

    suspend fun getAllNotes(): List<BaseNote> = getAllNotesStored().opened()

    @Query("SELECT * FROM BaseNote")
    abstract fun getAllStored(): LiveData<List<BaseNote>>

    fun getAll(): LiveData<List<BaseNote>> =
        getAllStored().mapOnIo { it.opened() }

    @Query("SELECT * FROM BaseNote")
    abstract fun getAllForSyncStored(): List<BaseNote>

    fun getAllForSync(): List<BaseNote> = getAllForSyncStored().opened()

    @Query("SELECT * FROM BaseNote WHERE id = :id")
    abstract fun getStored(id: Long): BaseNote?

    fun get(id: Long): BaseNote? = getStored(id)?.opened()

    @Query("SELECT images FROM BaseNote WHERE id = :id")
    abstract fun getImages(id: Long): String


    @Query("SELECT images FROM BaseNote")
    abstract fun getAllImages(): List<String>

    @Query("SELECT wallpaperName FROM BaseNote WHERE wallpaperName != ''")
    abstract fun getAllWallpapers(): List<String>

    @Query("SELECT audios FROM BaseNote")
    abstract fun getAllAudios(): List<String>


    /** Las notas de la papelera no avisan. */
    @Query("SELECT id, reminder FROM BaseNote WHERE reminder IS NOT NULL AND folder != 'DELETED'")
    abstract fun getAllReminders(): List<IdReminder>


    @Query("SELECT id FROM BaseNote WHERE folder = 'DELETED'")
    abstract suspend fun getDeletedNoteIds(): LongArray

    @Query("SELECT id FROM BaseNote WHERE folder = 'DELETED' AND reminder IS NOT NULL")
    abstract suspend fun getDeletedNoteReminderIds(): List<Long>

    @Query("SELECT images FROM BaseNote WHERE folder = 'DELETED'")
    abstract suspend fun getDeletedNoteImages(): List<String>

    @Query("SELECT audios FROM BaseNote WHERE folder = 'DELETED'")
    abstract suspend fun getDeletedNoteAudios(): List<String>


    @Query("UPDATE BaseNote SET folder = :folder WHERE id IN (:ids)")
    abstract suspend fun move(ids: LongArray, folder: Folder)


    @Query("UPDATE BaseNote SET type = :type WHERE id IN (:ids)")
    abstract suspend fun updateType(ids: LongArray, type: Type)

    /** Cierto si había listas guardadas como nota vacía y se han recuperado. */
    suspend fun recoverHiddenLists(notes: List<BaseNote>): Boolean {
        val hidden = notes.filter { it.isHiddenList() }.map { it.id }
        if (hidden.isNotEmpty()) updateType(hidden.toLongArray(), Type.LIST)
        return hidden.isNotEmpty()
    }

    @Query("UPDATE BaseNote SET color = :color WHERE id IN (:ids)")
    abstract suspend fun updateColor(ids: LongArray, color: Color)

    @Query("UPDATE BaseNote SET pinned = :pinned WHERE id IN (:ids)")
    abstract suspend fun updatePinned(ids: LongArray, pinned: Boolean)

    @Query("UPDATE BaseNote SET labels = :labels WHERE id = :id")
    abstract suspend fun updateLabels(id: Long, labels: List<String>)

    @Query("UPDATE BaseNote SET items = :items WHERE id = :id")
    abstract suspend fun updateItems(id: Long, items: List<ListItem>)

    @Query("UPDATE BaseNote SET images = :images WHERE id = :id")
    abstract suspend fun updateImages(id: Long, images: List<Image>)

    @Query("UPDATE BaseNote SET audios = :audios WHERE id = :id")
    abstract suspend fun updateAudios(id: Long, audios: List<Audio>)

    @Query("UPDATE BaseNote SET reminder = :reminder WHERE id = :id")
    abstract suspend fun updateReminder(id: Long, reminder: Reminder?)


    /**
     * Both id and position can be invalid.
     *
     * Example of id being invalid - User adds a widget,
     * then goes to Settings and clears app data. Now the
     * widget refers to a list which doesn't exist.
     *
     * Example of position being invalid - User adds a widget,
     * goes to Settings, clears app data and then imports a backup.
     * Even if the backup contains the same list and it is inserted
     * with the same id, it may not be of the safe size.
     *
     * In this case, an exception will be thrown. It is the caller's
     * responsibility to handle it.
     */
    suspend fun updateChecked(id: Long, position: Int, checked: Boolean) {
        val items = requireNotNull(get(id)).items
        items[position].checked = checked
        updateItems(id, items)
    }


    /**
     * Since we store the labels as a JSON Array, it is not possible
     * to perform operations on it. Thus, we use the 'Like' query
     * which can return false positives sometimes.
     *
     * Take for example, a request for all base notes having the label
     * 'Important' The base notes which instead have the label 'Unimportant'
     * will also be returned. To prevent this, we use [map] and
     * filter the result accordingly.
     */
    fun getBaseNotesByLabel(label: String): LiveData<List<BaseNote>> {
        val result = getBaseNotesByLabel(label, Folder.NOTES)
        return result.map { list -> list.filter { baseNote -> baseNote.labels.contains(label) } }
    }

    @Query("""SELECT * FROM BaseNote WHERE folder = :folder
        AND (notebookId = 0 OR notebookId NOT IN
            (SELECT id FROM NotebookFolder WHERE passwordHash != ''))
        ORDER BY pinned DESC, timestamp DESC""")
    abstract fun getBaseNotesByLabelStored(folder: Folder): LiveData<List<BaseNote>>

    fun getBaseNotesByLabel(label: String, folder: Folder): LiveData<List<BaseNote>> =
        getBaseNotesByLabelStored(folder).mapOnIo { it.opened() }


    suspend fun getListOfBaseNotesByLabel(label: String): List<BaseNote> {
        val result = getListOfBaseNotesByLabelImpl(label)
        return result.filter { baseNote -> baseNote.labels.contains(label) }
    }

    @Query("SELECT * FROM BaseNote")
    abstract suspend fun getListOfBaseNotesByLabelStored(): List<BaseNote>

    suspend fun getListOfBaseNotesByLabelImpl(label: String): List<BaseNote> = getListOfBaseNotesByLabelStored().opened()


    /** [titleOnly] decide qué notas (las que tienen PIN) se buscan solo por su título. */
    fun getBaseNotesByKeyword(
        keyword: String, folder: Folder, titleOnly: (BaseNote) -> Boolean = { false }
    ): LiveData<List<BaseNote>> = getBaseNotesByKeywordStored(folder).mapOnIo { stored ->
        stored.opened().filter { note ->
            if (titleOnly(note)) note.title.contains(keyword, true) else matchesKeyword(note, keyword)
        }
    }

    @Query("""SELECT * FROM BaseNote WHERE folder = :folder
        AND (notebookId = 0 OR notebookId NOT IN
            (SELECT id FROM NotebookFolder WHERE passwordHash != ''))
        ORDER BY pinned DESC, timestamp DESC""")
    abstract fun getBaseNotesByKeywordStored(folder: Folder): LiveData<List<BaseNote>>


    private fun matchesKeyword(baseNote: BaseNote, keyword: String): Boolean {
        if (baseNote.title.contains(keyword, true)) {
            return true
        }
        if (baseNote.body.contains(keyword, true)) {
            return true
        }
        for (label in baseNote.labels) {
            if (label.contains(keyword, true)) {
                return true
            }
        }
        for (item in baseNote.items) {
            if (item.body.contains(keyword, true)) {
                return true
            }
        }
        return false
    }
}