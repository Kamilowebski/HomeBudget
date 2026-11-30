package homebudget.domain

import homebudget.core.Money
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

enum class Period { DAY, WEEK, MONTH, YEAR }
data class Point(val label: String, val amount: Long, val detail: String = "", val count: Int? = null)
data class Report(
    val totals: Totals, val average: Long, val forecast: Long, val periods: List<Point>,
    val categories: List<Point>, val people: List<Point>, val shops: List<Point>,
    val largest: List<Point>, val popular: List<Point>, val prices: Map<String, List<Point>>,
    val savings: List<Point>, val recurring: List<Point>, val months: List<Point>
)

object Analytics {
    fun report(ledger: Ledger, start: LocalDate, end: LocalDate, period: Period, today: LocalDate = LocalDate.now()): Report {
        require(end >= start)
        val entries = ledger.transactions.filter { it.day in start..end }
        val expenses = entries.filter { it.kind == Kind.EXPENSE }
        val receipts = ledger.receipts.filter {
            it.id !in ledger.uncountedReceiptIds && it.day?.let { day -> day in start..end } == true
        }
        val products = receipts.flatMap { receipt -> receipt.items.map { receipt.day to it } }
            .groupBy { it.second.name.trim().lowercase(java.util.Locale.ROOT) }
        fun <T> group(rows: List<T>, label: (T) -> String, amount: (T) -> Long): List<Point> =
            rows.groupBy(label).map { (key, values) -> Point(key, Money.sum(values.map(amount)), count = values.size) }
                .sortedByDescending(Point::amount)
        fun bucket(day: LocalDate): String = when (period) {
            Period.DAY -> day.toString()
            Period.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
            Period.MONTH -> YearMonth.from(day).toString()
            Period.YEAR -> day.year.toString()
        }
        val totals = Finance.totals(entries)
        return Report(totals, totals.expense / (ChronoUnit.DAYS.between(start, end) + 1),
            Finance.forecast(Finance.monthly(ledger, YearMonth.from(today)).expense, today),
            group(expenses, { bucket(it.day) }, Transaction::amount).sortedBy(Point::label),
            group(expenses, { row -> ledger.categories.find { it.id == row.category }?.name ?: "—" }, Transaction::amount),
            group(expenses, { row -> ledger.people.find { it.id == row.person }?.name ?: "—" }, Transaction::amount),
            group(receipts, { it.store ?: "—" }, { it.total ?: 0 }),
            expenses.sortedByDescending(Transaction::amount).take(20).map { Point(it.name, it.amount, it.day.toString()) },
            products.map { (name, occurrences) -> Point(name, occurrences.size.toLong()) }.sortedByDescending(Point::amount),
            products.mapValues { (_, occurrences) -> occurrences.sortedBy { it.first }.mapNotNull { (day, item) ->
                item.unitPrice?.let { Point(day.toString(), it, item.name) }
            } },
            ledger.savings.filter { it.day in start..end }.sortedBy(Saving::day).map {
                Point(it.day.toString(), it.amount, ledger.goals.find { goal -> goal.id == it.goalId }?.name.orEmpty())
            },
            group(ledger.schedules, { it.type.name }, { it.amount / it.intervalMonths }),
            entries.groupBy { YearMonth.from(it.day).toString() }.map { (month, rows) ->
                val value = Finance.totals(rows)
                Point(month, value.balance, "${Money.format(value.income)} / ${Money.format(value.expense)}")
            }.sortedBy(Point::label))
    }
}

class Labels(val english: Boolean) {
    operator fun invoke(polish: String, english: String) = if (this.english) english else polish
}

fun LocalDate.polishDate(): String = format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu", java.util.Locale.forLanguageTag("pl-PL")))

fun suggestCategory(name: String, categories: List<Category>, memory: Map<String, String>): String? {
    val key = name.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
    val remembered = memory[key]
    if (categories.any { it.id == remembered }) return remembered
    categories.firstOrNull { it.name.length >= 3 && key.contains(it.name.lowercase(java.util.Locale.ROOT)) }?.let { return it.id }
    val types = listOf(
        listOf("żywność", "groceries") to listOf("chleb", "bułk", "mlek", "jogurt", "ser ", "masło", "jabł", "makaron", "ryż", "jaj", "kawa"),
        listOf("dom", "household") to listOf("papier toalet", "płyn do naczy", "proszek do pran", "mydło", "ścierecz"),
        listOf("zdrowie", "health") to listOf("witamina", "plastry", "syrop", "ibuprofen", "paracetamol"),
        listOf("transport", "transport") to listOf("benzyna", "olej napęd", "diesel", "bilet", "parking")
    )
    val labels = types.firstOrNull { (_, keywords) -> keywords.any(key::contains) }?.first ?: return null
    return categories.firstOrNull { it.name.lowercase(java.util.Locale.ROOT) in labels }?.id
}
