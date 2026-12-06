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
    @ColumnInfo(defaultValue = "''") val uuid: String = ""
) : Item