package com.omgodse.notally.recyclerview

import org.junit.Assert.assertEquals
import com.omgodse.notally.room.ListItem
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ChecklistLayoutTest {
    private val items = listOf(
        ListItem("a", false), ListItem("b", true), ListItem("c", false), ListItem("d", true))

    @Test fun pendingFirstThenHeaderThenDone() =
        assertArrayEquals(intArrayOf(0, 2, ChecklistLayout.HEADER, 1, 3), ChecklistLayout.build(items, true))

    @Test fun collapsedHidesDoneButKeepsHeader() =
        assertArrayEquals(intArrayOf(0, 2, ChecklistLayout.HEADER), ChecklistLayout.build(items, false))

    @Test fun noDoneItemsMeansNoHeader() =
        assertArrayEquals(intArrayOf(0, 1), ChecklistLayout.build(listOf(ListItem("x", false), ListItem("y", false)), true))

    @Test fun previewShowsPendingFirstAndCountsTheRest() {
        val items = (1..12).map { ListItem("t$it", it <= 3) }
        val (shown, hidden) = ChecklistLayout.preview(items, 4)
        assertEquals(listOf("t4", "t5", "t6", "t7"), shown.map { it.body })
        assertEquals(8, hidden)
        assertEquals(0, ChecklistLayout.preview(items.take(2), 4).second)
    }
}
