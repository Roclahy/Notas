package com.omgodse.notally.miscellaneous

import com.omgodse.notally.room.ListItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ListTotalsTest {

    private fun totals(vararg tasks: String) =
        ListTotals.of(tasks.map { ListItem(it, false) }).map { it.breakdown + it.amount }

    @Test fun multipliesBeforeAdding() =
        assertEquals(listOf("80 + 50 = 130 CUP"), totals("Huevo 20x4 CUP", "Pan 5x10 CUP"))

    @Test fun eachCurrencyHasItsOwnTotal() =
        assertEquals(listOf("10 + 25.90 = 35.90 USD", "20 CUP"), totals("Café 10 USD", "Pan 20 CUP", "Queso 25.90 USD"))

    @Test fun acceptsTheUsualWaysOfWriting() {
        assertEquals(listOf("40 CUP"), totals("Pan 4 X 10cup"))
        assertEquals(listOf("40 CUP"), totals("Pan 10 CUP x4"))
        assertEquals(listOf("20 USD"), totals("Pan 10 USD x 2 kilos"))
        assertEquals(listOf("60 USD"), totals("Pan 5 USD x3x4"))
        assertEquals(listOf("25.90 USD"), totals("Queso 25,90 usd"))
        assertEquals(listOf("1500 CUP"), totals("Arroz 1,500 CUP"))
        assertEquals(listOf("1500.50 CUP"), totals("Arroz 1.500,50 CUP"))
        assertEquals(listOf("100 CUP"), totals("Queso 0.500x200 CUP"))
        assertEquals(listOf("10 + 5 = 15 USD"), totals("Pan 10 USD y leche 5 USD"))
        assertEquals(listOf("10 USD", "20 CUP"), totals("Pan 10 USD x 20 CUP"))
    }

    @Test fun ignoresWhatIsNotMoney() =
        assertEquals(emptyList<String>(), totals("6 huevos", "2 kg de arroz", "10 sos", "2 cups", "Pan", "", "USD", "3x4"))

    @Test fun checkedTasksStillCount() =
        assertEquals("30 CUP", ListTotals.of(listOf(ListItem("a 10 CUP", true), ListItem("b 20 CUP", false))).single().amount)
}
