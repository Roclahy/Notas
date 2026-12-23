package com.omgodse.notally.miscellaneous

import com.omgodse.notally.room.ListItem
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/**
 * Suma los importes escritos en las tareas: «Pan 10 USD», «Huevo 20x4 CUP», «Café 25,90 usd».
 * Cada moneda se suma por separado: no hay conversión, porque no hay una tasa que aplicar.
 */
object ListTotals {

    class Total(val currency: String, val terms: List<BigDecimal>) {
        val sum: BigDecimal = terms.fold(BigDecimal.ZERO) { sum, term -> sum.add(term) }

        /** «130 CUP». */
        val amount get() = "${format(sum)} $currency"

        /** «80 + 50 = », o vacío si solo hay un importe. */
        val breakdown get() = if (terms.size < 2) "" else terms.joinToString(" + ", postfix = " = ") { format(it) }
    }

    /** Se reconocen también en minúsculas; las demás, solo en mayúsculas («10 sos» no es dinero). */
    private val common = setOf("USD", "CUP", "MLC", "EUR")
    private val known by lazy { common + Currency.getAvailableCurrencies().map { it.currencyCode } }

    private const val NUMBER = """\d++(?:[.,]\d++)*+"""
    private const val TIMES = """\s*[xX×*]\s*"""
    private val amount = Regex(
        """(?<!\d)(?<!\d[.,])($NUMBER(?:$TIMES$NUMBER)*+)\s*(\p{L}{3})(?![\p{L}\d])""" +
            // También «20 CUP x4», salvo que ese número sea ya otro importe.
            """((?:$TIMES$NUMBER(?!\s*(?i:USD|CUP|MLC|EUR)(?![\p{L}\d])))*+)"""
    )
    private val times = Regex(TIMES)

    fun of(items: List<ListItem>): List<Total> {
        val terms = LinkedHashMap<String, ArrayList<BigDecimal>>()
        for (item in items) {
            for (match in amount.findAll(item.body)) {
                val currency = currency(match.groupValues[2]) ?: continue
                val factors = (match.groupValues[1] + match.groupValues[3]).split(times)
                val value = factors.filter(String::isNotEmpty).map(::number).reduce { a, b -> a.multiply(b) }
                terms.getOrPut(currency) { ArrayList() }.add(value)
            }
        }
        return terms.map { (currency, values) -> Total(currency, values) }
    }

    private fun currency(text: String): String? {
        val code = text.uppercase(java.util.Locale.ROOT)
        return code.takeIf { it in common || (it == text && it in known) }
    }

    /** El punto y la coma valen como decimal o como millar: 25.90, 25,90, 1,500 y 1.500,50. */
    private fun number(text: String): BigDecimal {
        val last = text.indexOfLast { it == '.' || it == ',' }
        if (last < 0) return BigDecimal(text)
        val whole = text.substring(0, last).filter(Char::isDigit)
        val fraction = text.substring(last + 1)
        val separators = text.filterNot(Char::isDigit)
        val mixed = separators.toSet().size > 1
        // Tres cifras tras el único tipo de separador son millares, menos en 0.500.
        val thousands = !mixed && fraction.length == 3 && whole.trimStart('0').isNotEmpty()
        return BigDecimal(if (thousands) whole + fraction else "$whole.$fraction")
    }

    private fun format(value: BigDecimal): String {
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        return if (rounded.remainder(BigDecimal.ONE).signum() == 0) rounded.setScale(0).toPlainString()
            else rounded.toPlainString()
    }
}
