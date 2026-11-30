package homebudget.data

import androidx.room.withTransaction
import homebudget.core.Money
import homebudget.database.*
import homebudget.domain.*
import homebudget.security.Vault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.time.LocalDate
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

fun stableId(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString()
fun productKey(value: String): String = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

class Repository(val db: BudgetDatabase, val vault: Vault, val author: String) {
    private val dao = db.records()

    fun observe(id: String): Flow<Ledger> = combine(dao.budgets(), dao.watch(id)) { budgets, records ->
        val items = records.map(Codec::decode)
        val all = budgets.map { Codec.decode(it) as Budget }
        val receipts = items.filterIsInstance<Receipt>()
        val transactions = items.filterIsInstance<Transaction>()
        val savings = items.filterIsInstance<Saving>()
        val savedByGoal = savings.groupBy(Saving::goalId).mapValues { (_, entries) -> Money.sum(entries.map(Saving::amount)) }
        val goals = items.filterIsInstance<Goal>().map { it.copy(saved = maxOf(it.saved, savedByGoal[it.id] ?: 0)) }
        val linked = transactions.filter { it.receipt != null }.groupBy { it.receipt }
        val completeReceipts = receipts.filter { receipt ->
            val entries = linked[receipt.id].orEmpty()
            val expected = Finance.allocations(receipt)
            entries.size == expected.size && entries.all { entry ->
                entry.kind == Kind.EXPENSE && entry.amount == expected[entry.category] && entry.day == receipt.day &&
                    entry.id == stableId("${receipt.id}/${entry.category.orEmpty()}")
            }
        }
        val fiscalKeys = mutableSetOf<List<Any>>()
        val counted = completeReceipts.sortedBy(Receipt::id).filter { receipt ->
            val key = receipt.fiscalKey()
            receipt.duplicateConfirmed || key == null || fiscalKeys.add(key)
        }.map(Receipt::id).toSet()
        val uncounted = receipts.map(Receipt::id).toSet() - counted
        Ledger(all, all.find { it.id == id }, items.filterIsInstance<Wallet>(), items.filterIsInstance<Category>(),
            items.filterIsInstance<Person>(), transactions.filter { it.receipt == null || it.receipt in counted }.sortedByDescending { it.day },
            items.filterIsInstance<Receipt>().sortedByDescending { it.day }, goals,
            savings, items.filterIsInstance<Schedule>().sortedBy { it.next },
            items.filterIsInstance<Correction>().associate { it.product to it.category }, uncounted)
    }.flowOn(Dispatchers.Default)

    suspend fun createBudget(name: String, shared: Boolean, id: String = newId(), labels: Labels? = null): String = db.withTransaction {
        check(dao.get(id, "budget", id) == null)
        write(id, Budget(id, name.trim(), shared))
        write(id, Wallet(newId(), labels?.invoke("Gotówka", "Cash") ?: "Gotówka", WalletType.CASH))
        if (labels != null) {
            val defaults = listOf(
                Category(newId(), labels("Żywność", "Groceries"), "🍎"),
                Category(newId(), labels("Dom", "Household"), "⌂", 0xff435f9b.toInt()),
                Category(newId(), labels("Transport", "Transport"), "↗", 0xff79559e.toInt()),
                Category(newId(), labels("Zdrowie", "Health"), "+", 0xff9b5159.toInt())
            )
            defaults.forEach { write(id, it) }
        }
        id
    }

    private suspend fun known(budget: String, type: String, id: String?) {
        if (id != null) require(dao.get(budget, type, id)?.deleted == false)
    }

    suspend fun save(budget: String, value: Any) = db.withTransaction {
        known(budget, "budget", budget)
        when (value) {
            is Budget -> {
                require(value.id == budget)
                require((Codec.decode(requireNotNull(dao.get(budget, "budget", budget))) as Budget).shared == value.shared)
            }
            is Category -> {
                var parent = value.parent
                val visited = mutableSetOf(value.id)
                while (parent != null) {
                    require(visited.add(parent))
                    val row = requireNotNull(dao.get(budget, "category", parent))
                    require(!row.deleted)
                    parent = (Codec.decode(row) as Category).parent
                }
            }
            is Transaction -> {
                require(value.receipt == null && dao.get(budget, "transaction", value.id)?.let {
                    !it.deleted && (Codec.decode(it) as Transaction).receipt == null
                } != false)
                validateTransaction(budget, value)
            }
            is Schedule -> {
                known(budget, "wallet", value.wallet)
                known(budget, "category", value.category)
            }
            is Wallet, is Person, is Goal -> Unit
            else -> error("Unsupported edit")
        }
        write(budget, value)
    }

    private suspend fun validateTransaction(budget: String, value: Transaction) {
        value.validate()
        known(budget, "wallet", value.wallet)
        known(budget, "wallet", value.destination)
        known(budget, "category", value.category)
        known(budget, "person", value.person)
    }

    private suspend fun write(budget: String, value: Any) {
        validate(value)
        val type = Codec.type(value)
        val (id, json) = Codec.encode(value)
        val bytes = when (value) {
            is Transaction -> value.attachment
            is Receipt -> value.image
            else -> null
        }
        val old = dao.get(budget, type, id)
        val blob = bytes?.let { vault.sealBlob(it, "$budget/$type/$id") } ?: old?.blob
        require(json.toString().toByteArray().size <= 192_000)
        if (blob != null) json.put("hasBlob", true)
        dao.put(Record(budget, type, id, json.toString(), nextRevision(budget), author, blob = blob, sequence = nextSequence(budget)))
    }

    private suspend fun nextRevision(budget: String): Long = Math.addExact(dao.lastRevision(budget) ?: 0, 1)
    private suspend fun nextSequence(budget: String): Long = Math.addExact(dao.lastSequence(budget) ?: 0, 1)

    private suspend fun tombstone(row: Record) {
        dao.put(row.copy(json = "{}", deleted = true, blob = null, author = author, revision = nextRevision(row.budgetId), sequence = nextSequence(row.budgetId)))
    }

    suspend fun deleteTransaction(budget: String, id: String) = db.withTransaction {
        val row = requireNotNull(dao.get(budget, "transaction", id))
        if (!row.deleted) {
            require((Codec.decode(row) as Transaction).receipt == null)
            tombstone(row)
        }
    }

    suspend fun deleteReceipt(budget: String, id: String) = db.withTransaction {
        val row = requireNotNull(dao.get(budget, "receipt", id))
        if (!row.deleted) {
            dao.active(budget, "transaction").filter { (Codec.decode(it) as Transaction).receipt == id }.forEach { tombstone(it) }
            tombstone(row)
        }
    }

    suspend fun saveReceipt(budget: String, receipt: Receipt, wallet: String, person: String?, confirmedDuplicate: Boolean) =
        db.withTransaction {
            known(budget, "budget", budget)
            require(dao.get(budget, "receipt", receipt.id) == null)
            val duplicate = dao.active(budget, "receipt").any { receipt.potentialDuplicate(Codec.decode(it) as Receipt) }
            if (duplicate && !confirmedDuplicate) throw DuplicateReceipt()
            Finance.allocations(receipt).forEach { (category, amount) ->
                val entry = Transaction(stableId("${receipt.id}/${category.orEmpty()}"), Kind.EXPENSE, amount,
                    requireNotNull(receipt.day), receipt.store ?: "Paragon", wallet, category = category, person = person, receipt = receipt.id)
                validateTransaction(budget, entry)
                write(budget, entry)
            }
            write(budget, receipt.copy(duplicateConfirmed = confirmedDuplicate))
            receipt.items.forEach { item ->
                val category = item.category ?: return@forEach
                known(budget, "category", category)
                val product = productKey(item.name)
                write(budget, Correction(stableId("$budget/$product"), product, category))
            }
        }

    suspend fun deleteSchedule(budget: String, id: String) = db.withTransaction {
        val row = requireNotNull(dao.get(budget, "schedule", id))
        if (!row.deleted) tombstone(row)
    }

    suspend fun pay(budget: String, id: String, expected: LocalDate) = db.withTransaction {
        val row = requireNotNull(dao.get(budget, "schedule", id))
        require(!row.deleted)
        val plan = Codec.decode(row) as Schedule
        require(plan.next == expected && expected <= LocalDate.now())
        val entry = Transaction(stableId("$id/$expected"), Kind.EXPENSE, plan.amount, expected, plan.name, plan.wallet, category = plan.category)
        validateTransaction(budget, entry)
        check(dao.get(budget, "transaction", entry.id) == null)
        write(budget, entry)
        write(budget, plan.advance())
    }

    suspend fun contribute(budget: String, id: String, amount: Long) = db.withTransaction {
        val row = requireNotNull(dao.get(budget, "goal", id))
        require(!row.deleted)
        require(amount in 1..Money.MAX)
        write(budget, Saving(newId(), id, LocalDate.now(), amount))
    }

    suspend fun attachment(budget: String, type: String, id: String): ByteArray? =
        dao.get(budget, type, id)?.takeUnless { it.deleted }?.blob?.let { vault.openBlob(it, "$budget/$type/$id") }

    companion object {
        const val BLOB_LIMIT = 1_500_000
        internal fun validate(value: Any) {
            val (id, _) = Codec.encode(value)
            require(UUID.fromString(id).toString() == id)
            fun name(text: String) = require(text.isNotBlank() && text.length <= 160 && text.none(Char::isISOControl))
            fun references(vararg ids: String?) = ids.filterNotNull().forEach { require(UUID.fromString(it).toString() == it) }
            when (value) {
                is Budget -> { name(value.name); require(value.limit in 0..Money.MAX) }
                is Wallet -> name(value.name)
                is Person -> name(value.name)
                is Category -> { name(value.name); require(value.icon.length in 1..12 && value.limit in 0..Money.MAX); references(value.parent) }
                is Goal -> { name(value.name); require(value.target in 1..Money.MAX && value.saved in 0..Money.MAX) }
                is Saving -> { require(value.amount in 1..Money.MAX && value.day.year in 1900..2200); references(value.goalId) }
                is Schedule -> {
                    name(value.name)
                    references(value.wallet, value.category)
                    require(value.amount in 1..Money.MAX && value.intervalMonths in 1..120 &&
                        value.anchorDay in 1..31 && value.next.year in 1900..2200)
                }
                is Transaction -> { value.validate(); name(value.name); references(value.wallet, value.destination, value.category, value.person, value.receipt); require((value.attachment?.size ?: 0) <= BLOB_LIMIT) }
                is Receipt -> {
                    require(value.day?.year in 1900..2200 && (value.total ?: 0) in 1..Money.MAX)
                    require((value.image?.size ?: 0) <= BLOB_LIMIT && value.items.size <= 250)
                    require(listOf(value.store, value.time, value.number, value.nip, value.payment).all { it == null || it.length <= 160 })
                    value.time?.let(java.time.LocalTime::parse)
                    require(value.nip?.matches(Regex("[0-9]{10}")) != false)
                    value.items.forEach {
                        name(it.name)
                        references(it.category)
                        require(it.quantity?.matches(Regex("[0-9]{1,6}([.,][0-9]{1,4})?")) != false)
                        require(listOfNotNull(it.unitPrice, it.discount, it.total).all { amount -> amount in 0..Money.MAX })
                    }
                    Finance.allocations(value)
                }
                is Correction -> { name(value.product); references(value.category) }
            }
        }
    }
}

class DuplicateReceipt : IllegalStateException()
