package com.omgodse.notally.backup

import com.omgodse.notally.room.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePlannerTest {
    private fun note(id: Long, uuid: String, body: String, title: String = "Compra",
                     images: List<Image> = emptyList(), time: Long = 10L) = BaseNote(
        id, Type.NOTE, Folder.NOTES, Color.DEFAULT, title, false, time, emptyList(), body,
        emptyList(), emptyList(), images, emptyList(), null, uuid = uuid)

    private fun plan(existing: List<BaseNote>, backup: List<BaseNote>, media: Boolean = true) =
        RestorePlanner.plan(existing, backup.map { it.id to it.copy(id = 0) }, "(copia)") { media }

    @Test fun missingNoteIsAdded() {
        val plan = plan(emptyList(), listOf(note(7, "a", "x")))
        assertEquals(listOf(7L), plan.toInsert.map { it.first })
        assertEquals(0, plan.conflicts)
    }

    @Test fun identicalNoteIsNotDuplicated() {
        val plan = plan(listOf(note(1, "a", "x")), listOf(note(7, "a", "x")))
        assertTrue(plan.toInsert.isEmpty())
        assertEquals(1L, plan.linkTargets[7L])
    }

    @Test fun differentVersionsAreBothKept() {
        val local = note(1, "a", "editada en el teléfono")
        val plan = plan(listOf(local), listOf(note(7, "a", "versión de la copia")))
        val added = plan.toInsert.single().second
        assertEquals("Compra (copia)", added.title)
        assertEquals("versión de la copia", added.body)
        assertNotEquals("a", added.uuid)
        assertEquals(1, plan.conflicts)
    }

    @Test fun repeatingTheSameRestoreAddsNothing() {
        val local = note(1, "a", "nueva")
        val backup = listOf(note(7, "a", "vieja"))
        val first = plan(listOf(local), backup).toInsert.single().second.copy(id = 2)
        assertTrue(plan(listOf(local, first), backup).toInsert.isEmpty())
    }

    @Test fun textOnlyBackupDoesNotCreateVersionsWithoutPhotos() {
        val local = note(1, "a", "x", images = listOf(Image("1.jpg", "image/jpeg")))
        val backup = listOf(note(7, "a", "x"))
        assertEquals(1, plan(listOf(local), backup, media = true).conflicts)
        assertEquals(0, plan(listOf(local), backup, media = false).conflicts)
    }

    @Test fun oldBackupsWithoutUuidMatchByContent() {
        val plan = plan(listOf(note(1, "a", "x")), listOf(note(7, "", "x")))
        assertTrue(plan.toInsert.isEmpty())
    }
}
