package homebudget.core

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

object Money {
    const val MAX = 100_000_000_000L

    fun parse(input: String): Long? {
        val text = input.trim().replace(" ", "").replace("\u00a0", "").replace(',', '.')
        if (!text.matches(Regex("[0-9]{1,10}(\\.[0-9]{1,2})?"))) return null
        return BigDecimal(text).movePointRight(2).longValueExact().takeIf { it in 0..MAX }
    }

    fun edit(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString().replace('.', ',')

    fun format(cents: Long): String =
        NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pl-PL")).format(BigDecimal.valueOf(cents, 2))

    fun sum(values: Iterable<Long>): Long = values.fold(0L, Math::addExact)
}
