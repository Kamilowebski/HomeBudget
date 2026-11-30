package homebudget.domain

import homebudget.core.Money
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth

data class Totals(val income: Long, val expense: Long) {
    val balance: Long get() = Math.subtractExact(income, expense)
}

object Finance {
    fun totals(transactions: List<Transaction>): Totals = Totals(
        Money.sum(transactions.filter { it.kind == Kind.INCOME }.map { it.amount }),
        Money.sum(transactions.filter { it.kind == Kind.EXPENSE }.map { it.amount })
    )

    fun walletBalance(transactions: List<Transaction>, wallet: String): Long =
        Money.sum(transactions.map {
            when {
                it.destination == wallet -> it.amount
                it.wallet != wallet -> 0L
                it.kind == Kind.INCOME -> it.amount
                else -> -it.amount
            }
        })

    fun monthly(ledger: Ledger, month: YearMonth): Totals =
        totals(ledger.transactions.filter { YearMonth.from(it.day) == month })

    fun forecast(expense: Long, day: LocalDate): Long =
        BigInteger.valueOf(expense).multiply(BigInteger.valueOf(day.lengthOfMonth().toLong()))
            .divide(BigInteger.valueOf(day.dayOfMonth.toLong())).longValueExact()

    fun allocations(receipt: Receipt): Map<String?, Long> {
        val total = requireNotNull(receipt.total)
        require(total in 1..Money.MAX)
        val result = linkedMapOf<String?, Long>()
        receipt.items.forEach { item ->
            val amount = item.total ?: return@forEach
            require(amount in 0..Money.MAX)
            result[item.category] = Math.addExact(result[item.category] ?: 0, amount)
        }
        val remainder = total - Money.sum(result.values)
        require(remainder >= 0)
        if (remainder > 0) result[null] = (result[null] ?: 0) + remainder
        return result.filterValues { it > 0 }
    }
}
