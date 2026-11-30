package homebudget.domain

import homebudget.core.Money
import java.time.LocalDate
import java.util.UUID

enum class Kind { INCOME, EXPENSE, TRANSFER }
enum class Role { OWNER, MEMBER, VIEWER }
enum class WalletType { CASH, BANK, SAVINGS }
enum class ScheduleType { RECURRING, BILL, SUBSCRIPTION }

fun newId(): String = UUID.randomUUID().toString()

data class Budget(val id: String, val name: String, val shared: Boolean = false, val limit: Long = 0)
data class Wallet(val id: String, val name: String, val type: WalletType)
data class Category(val id: String, val name: String, val icon: String = "•", val color: Int = 0xff4b7569.toInt(), val parent: String? = null, val limit: Long = 0)
data class Person(val id: String, val name: String)
data class Goal(val id: String, val name: String, val target: Long, val saved: Long = 0)
data class Saving(val id: String, val goalId: String, val day: LocalDate, val amount: Long)
data class Schedule(
    val id: String, val name: String, val amount: Long, val next: LocalDate, val type: ScheduleType,
    val wallet: String, val category: String? = null, val intervalMonths: Int = 1, val anchorDay: Int = next.dayOfMonth
) {
    fun advance(): Schedule {
        val month = java.time.YearMonth.from(next).plusMonths(intervalMonths.toLong())
        return copy(next = month.atDay(anchorDay.coerceAtMost(month.lengthOfMonth())))
    }
}
data class Transaction(
    val id: String, val kind: Kind, val amount: Long, val day: LocalDate,
    val name: String, val wallet: String, val destination: String? = null,
    val category: String? = null, val person: String? = null, val note: String = "",
    val receipt: String? = null, val attachment: ByteArray? = null
) {
    fun validate() {
        require(amount in 1..Money.MAX && name.isNotBlank() && name.length <= 160 && note.length <= 4000)
        require(wallet.isNotBlank() && day.year in 1900..2200)
        require(if (kind == Kind.TRANSFER) destination != null && destination != wallet else destination == null)
    }
}

data class ReceiptItem(
    val name: String, val quantity: String? = null, val unitPrice: Long? = null,
    val discount: Long? = null, val total: Long? = null, val category: String? = null
)
data class Receipt(
    val id: String = newId(), val store: String? = null, val day: LocalDate? = null,
    val time: String? = null, val number: String? = null, val nip: String? = null,
    val payment: String? = null, val total: Long? = null, val items: List<ReceiptItem> = emptyList(),
    val image: ByteArray? = null, val duplicateConfirmed: Boolean = false
) {
    fun fiscalKey(): List<Any>? {
        val parts = listOf(nip, day, time, number, total)
        return if (parts.all { it != null && it.toString().isNotBlank() }) parts.filterNotNull() else null
    }

    fun potentialDuplicate(other: Receipt): Boolean {
        val sameStore = if (nip != null && other.nip != null) nip == other.nip
        else !store.isNullOrBlank() && store.trim().equals(other.store?.trim(), ignoreCase = true)
        return sameStore && day != null && day == other.day &&
            if (!number.isNullOrBlank() && !other.number.isNullOrBlank()) number == other.number
            else total != null && total == other.total
    }
}
data class Ledger(
    val budgets: List<Budget> = emptyList(), val budget: Budget? = null,
    val wallets: List<Wallet> = emptyList(), val categories: List<Category> = emptyList(),
    val people: List<Person> = emptyList(), val transactions: List<Transaction> = emptyList(),
    val receipts: List<Receipt> = emptyList(), val goals: List<Goal> = emptyList(),
    val savings: List<Saving> = emptyList(), val schedules: List<Schedule> = emptyList(),
    val remembered: Map<String, String> = emptyMap(),
    val uncountedReceiptIds: Set<String> = emptySet()
)
