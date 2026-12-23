package com.omgodse.notally.backup

import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.dao.newUuid

/**
 * Decide qué hacer con cada nota de una copia al restaurarla sobre notas existentes.
 *
 * - No está en el teléfono: se añade.
 * - Está con el mismo contenido: no se duplica.
 * - Está pero es distinta: se conservan ambas; la de la copia se añade con un sufijo.
 *
 * Repetir la misma restauración no crea duplicados.
 */
object RestorePlanner {

    class Plan(
        val toInsert: List<Pair<Long, BaseNote>>,
        /** Id en la copia -> id local que ya representa esa nota (para enlaces internos). */
        val linkTargets: Map<Long, Long>,
        val unchanged: Int,
        val conflicts: Int
    )

    /** Contenido comparable entre dispositivos: los adjuntos cambian de nombre al restaurar. */
    private fun content(note: BaseNote, title: String = note.title) = listOf(
        note.type, title, note.body,
        note.items.map { it.body to it.checked },
        note.spans.filter { it.imageName == null }.map {
            listOf(it.start, it.end, it.bold, it.italic, it.monospace, it.strikethrough,
                it.highlighted, it.link)
        }.toSet())

    fun plan(
        existing: List<BaseNote>,
        backup: List<Pair<Long, BaseNote>>,
        conflictSuffix: String,
        hasMedia: (BaseNote) -> Boolean
    ): Plan {
        val byUuid = existing.filter { it.uuid.isNotBlank() }.associateBy { it.uuid }
        val byContent = existing.associateBy { content(it) to it.timestamp }
        val toInsert = ArrayList<Pair<Long, BaseNote>>()
        val links = HashMap<Long, Long>()
        var unchanged = 0
        var conflicts = 0

        for ((backupId, note) in backup) {
            val same = note.uuid.takeIf { it.isNotBlank() }?.let(byUuid::get)
            val twin = byContent[content(note) to note.timestamp]
            if (same == null) {
                if (twin != null) {
                    links[backupId] = twin.id
                    unchanged++
                } else toInsert.add(backupId to note)
                continue
            }
            links[backupId] = same.id
            // Solo cuentan los adjuntos si la copia los trae: una copia de solo texto
            // no debe crear versiones con fotos o audios vacíos.
            val mediaDiffers = hasMedia(note) &&
                (note.images.size != same.images.size || note.audios.size != same.audios.size)
            val title = (note.title + " " + conflictSuffix).trim()
            val alreadyRestored = byContent[content(note, title) to note.timestamp] != null
            if ((content(note) == content(same) && !mediaDiffers) || alreadyRestored) {
                unchanged++
            } else {
                conflicts++
                toInsert.add(backupId to note.copy(title = title, uuid = newUuid()))
            }
        }
        return Plan(toInsert, links, unchanged, conflicts)
    }
}
