package com.omgodse.notally.recyclerview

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
}
