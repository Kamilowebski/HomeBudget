package homebudget.domain

import homebudget.core.Money
import java.time.LocalDate
import java.time.LocalTime

object ReceiptParser {
    private const val AMOUNT = "[0-9]{1,8}[,.][0-9]{2}"
    private val date = Regex("\\b(20[0-9]{2})[-./]([0-9]{2})[-./]([0-9]{2})\\b")
    private val reverseDate = Regex("\\b([0-9]{2})[-./]([0-9]{2})[-./](20[0-9]{2})\\b")
    private val time = Regex("\\b([0-2][0-9]:[0-5][0-9](?::[0-5][0-9])?)\\b")
    private val nip = Regex("(?i)\\bNIP[: ]*([0-9][0-9 -]{8,18}[0-9])")
    private val number = Regex("(?i)\\b(?:NR\\.? +PARAGONU|PARAGON +NR\\.?)[ :#]*([A-Z0-9/-]+)")
    private val headline = Regex("(?i)^(?:SUMA(?: +PLN| +BRUTTO)?|DO +ZAPŁATY|RAZEM(?: +PLN)?)\\s*[:=]?\\s*(?:PLN\\s*)?($AMOUNT)\\b")
    private val onlyHeadline = Regex("(?i)^(?:SUMA(?: +PLN| +BRUTTO)?|DO +ZAPŁATY|RAZEM(?: +PLN)?)[:= ]*$")
    private val product = Regex("^(.+?)\\s+([0-9]{1,6}(?:[,.][0-9]{1,4})?)\\s*[xX×*]\\s*($AMOUNT)\\s*(?:[A-G]\\s*)?[=:]?\\s*($AMOUNT)\\s*[A-G]?$")
    private val simple = Regex("^(.+?\\p{L}.*?)\\s+($AMOUNT)\\s*([A-G])?$", RegexOption.IGNORE_CASE)
    private val discount = Regex("(?i)^(?:RABAT|OPUST|UPUST)\\b.*?-?($AMOUNT)\\s*[A-G]?$")
    private val fiscal = Regex("(?i)PARAGON\\s+FISKALNY")
    private val markers = Regex("(?i)^(?:PTU|SPRZEDAŻ|SUMA|RAZEM|DO ZAPŁATY|NIP|RESZTA|PŁATNOŚĆ|GOTÓWKA|KARTA|BLIK)\\b")
    private val address = Regex("(?i)^(?:UL\\.|AL\\.|PL\\.|NIP|TEL\\.?|[0-9]{2}-[0-9]{3})")

    fun parse(text: String): Receipt {
        val lines = text.lineSequence().take(1000).map { it.trim().replace(Regex("[ \\t]+"), " ") }.filter { it.isNotEmpty() }.toList()
        val title = lines.indexOfFirst { fiscal.containsMatchIn(it) }
        val totalIndex = lines.indexOfFirst { headline.containsMatchIn(it) || onlyHeadline.matches(it) }
        val total = if (totalIndex < 0) null else {
            val line = lines[totalIndex]
            val raw = headline.find(line)?.groupValues?.get(1) ?:
                lines.getOrNull(totalIndex + 1)?.takeIf { it.matches(Regex("$AMOUNT(?: PLN)?")) }?.substringBefore(' ')
            raw?.let(Money::parse)
        }
        val items = mutableListOf<ReceiptItem>()
        lines.drop(if (title < 0) 0 else title + 1).take(if (totalIndex < 0) lines.size else (totalIndex - title - 1).coerceAtLeast(0))
            .forEach { line ->
                val reduction = discount.matchEntire(line)?.groupValues?.get(1)?.let(Money::parse)
                if (reduction != null && items.isNotEmpty()) {
                    val last = items.last()
                    val amount = last.total
                    if (amount != null && reduction <= amount) {
                        items[items.lastIndex] = last.copy(discount = (last.discount ?: 0) + reduction, total = amount - reduction)
                    }
                } else if (!markers.containsMatchIn(line) && !address.containsMatchIn(line) && !discount.matches(line)) {
                    val detailed = product.matchEntire(line)
                    val single = if (detailed == null) simple.matchEntire(line) else null
                    if (detailed != null) {
                        val (_, name, quantity, unit, amount) = detailed.groupValues
                        items += ReceiptItem(name.take(160), quantity, Money.parse(unit), total = Money.parse(amount))
                    } else if (single != null && (title >= 0 || single.groupValues[3].isNotEmpty())) {
                        items += ReceiptItem(single.groupValues[1].take(160), total = Money.parse(single.groupValues[2]))
                    }
                }
            }
        val iso = date.find(text)
        val european = reverseDate.find(text)
        val purchaseDate = runCatching {
            if (iso != null) LocalDate.of(iso.groupValues[1].toInt(), iso.groupValues[2].toInt(), iso.groupValues[3].toInt())
            else european?.let { LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        }.getOrNull()
        val purchaseTime = time.findAll(text).mapNotNull { runCatching { LocalTime.parse(it.value) }.getOrNull() }.firstOrNull()
        val seller = nip.find(text)?.groupValues?.get(1)?.filter(Char::isDigit)?.takeIf { it.length == 10 }
        val payment = lines.drop((totalIndex + 1).coerceAtLeast(0)).firstNotNullOfOrNull {
            Regex("(?i)^(?:PŁATNOŚĆ[ :]+)?(GOTÓWKA|KARTA(?: PŁATNICZA)?|BLIK)\\b").find(it)?.groupValues?.get(1)
        }
        return Receipt(
            store = lines.take(if (title >= 0) title else 1).firstOrNull {
                it.count(Char::isLetter) >= 3 && !address.containsMatchIn(it) && !markers.containsMatchIn(it)
            }?.take(160),
            day = purchaseDate, time = purchaseTime?.toString(), number = number.find(text)?.groupValues?.get(1)?.take(160),
            nip = seller, payment = payment, total = total, items = items.take(250)
        )
    }
}
