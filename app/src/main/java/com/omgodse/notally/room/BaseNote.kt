package com.omgodse.notally.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(indices = [Index(value = ["id", "folder", "pinned", "timestamp", "labels"])])
data class BaseNote(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val type: Type,
    val folder: Folder,
    val color: Color,
    val title: String,
    val pinned: Boolean,
    val timestamp: Long,
    val labels: List<String>,
    val body: String,
    val spans: List<SpanRepresentation>,
    val items: List<ListItem>,
    val images: List<Image>,
    val audios: List<Audio>,
    val reminder: Reminder?,
    @ColumnInfo(defaultValue = "0") val notebookId: Long = 0L,
    @ColumnInfo(defaultValue = "''") val wallpaperName: String = "",
    /** Identidad estable entre dispositivos y copias; el id local puede cambiar al restaurar. */
    @ColumnInfo(defaultValue = "''") val uuid: String = "",
    /** Última edición real del contenido; [timestamp] es la fecha de creación y no cambia. */
    @ColumnInfo(defaultValue = "0") val modifiedAt: Long = 0L
) : Item {

    /**
     * Mismo contenido visible. No tiene en cuenta fijado, color, carpeta ni fechas,
     * y tampoco el orden interno de los estilos, que no afecta a lo que se ve.
     */
    fun sameContent(other: BaseNote): Boolean =
        type == other.type && title == other.title && body == other.body &&
            items == other.items && images == other.images && audios == other.audios &&
            spans.toSet() == other.spans.toSet()

    /**
     * Lista que una versión anterior guardó como nota vacía al abrirla desde un enlace:
     * conserva sus tareas, que una nota de texto nunca tiene.
     */
    fun isHiddenList(): Boolean = type == Type.NOTE && body.isBlank() && items.any { it.body.isNotBlank() }

    /** Nada que guardar: contenido y atributos coinciden con lo almacenado. */
    fun sameAs(other: BaseNote): Boolean = sameContent(other) &&
        folder == other.folder && color == other.color && pinned == other.pinned &&
        timestamp == other.timestamp && labels == other.labels && reminder == other.reminder &&
        notebookId == other.notebookId && wallpaperName == other.wallpaperName
}
