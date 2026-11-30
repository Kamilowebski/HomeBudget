package homebudget.feature_budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import homebudget.feature_transactions.Choice
import java.time.LocalDate
import java.time.YearMonth

private val colors = listOf(0xff4b7569.toInt(), 0xff9b5159.toInt(), 0xff435f9b.toInt(), 0xff79559e.toInt(), 0xff9b651f.toInt())

@Composable
fun BudgetScreen(ledger: Ledger, t: Labels, writable: Boolean, owner: Boolean, save: (Any) -> Unit,
    pay: (Schedule) -> Unit, contribute: (Goal, Long) -> Unit, removeSchedule: (Schedule) -> Unit) {
    var editor by remember { mutableStateOf<Any?>(null) }
    var contribution by remember { mutableStateOf<Goal?>(null) }
    var deletingSchedule by remember { mutableStateOf<Schedule?>(null) }
    var paid by remember { mutableStateOf<Schedule?>(null) }
    val budget = ledger.budget ?: return
    val month = YearMonth.now()
    val monthly = ledger.transactions.filter { YearMonth.from(it.day) == month }
    fun spent(category: Category): Long {
        val ids = mutableSetOf(category.id)
        while (ids.addAll(ledger.categories.filter { it.parent in ids }.map { it.id })) Unit
        return Money.sum(monthly.filter { it.kind == Kind.EXPENSE && it.category in ids }.map { it.amount })
    }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text(budget.name, style = MaterialTheme.typography.headlineSmall)
            Text("${t("Limit miesięczny", "Monthly limit")} · ${Money.format(budget.limit)}")
            if (owner) TextButton(onClick = { editor = budget }) { Text(t("Edytuj budżet", "Edit budget")) }
            Heading(t("Portfele", "Wallets"), writable, t) { editor = Wallet(newId(), "", WalletType.CASH) }
        }
        items(ledger.wallets, key = { it.id }) { value ->
            ListItem(headlineContent = { Text(value.name) }, trailingContent = { Text(Money.format(Finance.walletBalance(ledger.transactions, value.id))) },
                modifier = Modifier.clickable(enabled = writable) { editor = value })
        }
        item { Heading(t("Kategorie i limity", "Categories and limits"), writable, t) { editor = Category(newId(), "") } }
        items(ledger.categories, key = { it.id }) { value ->
            val parent = ledger.categories.find { it.id == value.parent }?.name
            ListItem(headlineContent = { Text(listOfNotNull(parent, value.name).joinToString(" / ")) },
                leadingContent = { Text(value.icon, color = Color(value.color)) },
                supportingContent = { Text("${Money.format(spent(value))} / ${if (value.limit > 0) Money.format(value.limit) else "—"}") },
                modifier = Modifier.clickable(enabled = writable) { editor = value })
        }
        item { Heading(t("Osoby", "People"), writable, t) { editor = Person(newId(), "") } }
        items(ledger.people, key = { it.id }) { value ->
            ListItem(headlineContent = { Text(value.name) }, modifier = Modifier.clickable(enabled = writable) { editor = value })
        }
        item {
            Heading(t("Rachunki, raty i subskrypcje", "Bills, recurring expenses and subscriptions"), writable && ledger.wallets.isNotEmpty(), t) {
                editor = Schedule(newId(), "", 0, LocalDate.now(), ScheduleType.BILL, ledger.wallets.first().id)
            }
        }
        items(ledger.schedules, key = { it.id }) { value ->
            ListItem(headlineContent = { Text(value.name) }, supportingContent = { Text("${value.next.polishDate()} · ${Money.format(value.amount)} · ${scheduleLabel(value.type, t)}") },
                trailingContent = {
                    if (writable && value.next <= LocalDate.now()) TextButton(onClick = { paid = value }) { Text(t("Zaksięguj", "Record")) }
                }, modifier = Modifier.clickable(enabled = writable) { editor = value })
        }
        item { Heading(t("Cele oszczędnościowe", "Savings goals"), writable, t) { editor = Goal(newId(), "", 0) } }
        items(ledger.goals, key = { it.id }) { value ->
            ListItem(headlineContent = { Text(value.name) }, supportingContent = { Text("${Money.format(value.saved)} / ${Money.format(value.target)}") },
                trailingContent = { if (writable) TextButton(onClick = { contribution = value }) { Text(t("Wpłata", "Contribution")) } },
                modifier = Modifier.clickable(enabled = writable) { editor = value })
        }
        item { Spacer(Modifier.height(65.dp)) }
    }
    editor?.let { value ->
        Edit(ledger, t, value, { editor = null }, remove = (value as? Schedule)?.let { schedule ->
            { editor = null; deletingSchedule = schedule }
        }) { save(it); editor = null }
    }
    deletingSchedule?.let { schedule ->
        AlertDialog(onDismissRequest = { deletingSchedule = null }, title = { Text(t("Usunąć harmonogram?", "Delete schedule?")) },
            text = { Text(schedule.name) },
            confirmButton = { Button(onClick = { removeSchedule(schedule); deletingSchedule = null }) { Text(t("Usuń", "Delete")) } },
            dismissButton = { TextButton(onClick = { deletingSchedule = null }) { Text(t("Anuluj", "Cancel")) } })
    }
    contribution?.let { goal ->
        var raw by remember { mutableStateOf("") }
        val cents = Money.parse(raw)?.takeIf { it > 0 }
        AlertDialog(onDismissRequest = { contribution = null }, title = { Text(goal.name) },
            text = { OutlinedTextField(raw, { raw = it.take(16) }, label = { Text(t("Wpłata (PLN)", "Contribution (PLN)")) }) },
            confirmButton = { Button(enabled = cents != null, onClick = { contribute(goal, requireNotNull(cents)); contribution = null }) { Text(t("Zapisz", "Save")) } },
            dismissButton = { TextButton(onClick = { contribution = null }) { Text(t("Anuluj", "Cancel")) } })
    }
    paid?.let { schedule ->
        AlertDialog(onDismissRequest = { paid = null }, title = { Text(t("Zaksięgować płatność?", "Record payment?")) },
            text = { Text("${schedule.name} · ${Money.format(schedule.amount)}") },
            confirmButton = { Button(onClick = { pay(schedule); paid = null }) { Text(t("Zaksięguj", "Record")) } },
            dismissButton = { TextButton(onClick = { paid = null }) { Text(t("Anuluj", "Cancel")) } })
    }
}

@Composable
private fun Heading(title: String, writable: Boolean, t: Labels, add: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (writable) TextButton(onClick = add) { Text(t("Dodaj", "Add")) }
    }
}

private fun scheduleLabel(type: ScheduleType, t: Labels) = when (type) {
    ScheduleType.BILL -> t("Rachunek", "Bill")
    ScheduleType.RECURRING -> t("Cykliczny", "Recurring")
    ScheduleType.SUBSCRIPTION -> t("Subskrypcja", "Subscription")
}

@Composable
private fun Edit(ledger: Ledger, t: Labels, value: Any, close: () -> Unit, remove: (() -> Unit)?, save: (Any) -> Unit) {
    var name by remember { mutableStateOf(when (value) {
        is Budget -> value.name; is Wallet -> value.name; is Category -> value.name; is Person -> value.name
        is Schedule -> value.name; is Goal -> value.name; else -> ""
    }) }
    val initialAmount = when (value) { is Budget -> value.limit; is Category -> value.limit; is Schedule -> value.amount; is Goal -> value.target; else -> 0 }
    var amount by remember { mutableStateOf(Money.edit(initialAmount)) }
    var walletType by remember { mutableStateOf((value as? Wallet)?.type ?: WalletType.CASH) }
    var icon by remember { mutableStateOf((value as? Category)?.icon ?: "•") }
    var color by remember { mutableIntStateOf((value as? Category)?.color ?: colors.first()) }
    var category by remember { mutableStateOf((value as? Category)?.parent ?: (value as? Schedule)?.category) }
    var date by remember { mutableStateOf(((value as? Schedule)?.next ?: LocalDate.now()).toString()) }
    var wallet by remember { mutableStateOf((value as? Schedule)?.wallet) }
    var type by remember { mutableStateOf((value as? Schedule)?.type ?: ScheduleType.BILL) }
    var interval by remember { mutableStateOf(((value as? Schedule)?.intervalMonths ?: 1).toString()) }
    val cents = Money.parse(amount)
    val day = runCatching { LocalDate.parse(date) }.getOrNull()
    val months = interval.toIntOrNull()?.takeIf { it in 1..120 }
    AlertDialog(onDismissRequest = close, title = { Text(t("Dane budżetu", "Budget details")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(160) }, label = { Text(t("Nazwa", "Name")) }, singleLine = true)
                if (value !is Wallet && value !is Person) OutlinedTextField(amount, { amount = it.take(16) },
                    label = { Text(if (value is Budget || value is Category) t("Limit (0 = bez limitu)", "Limit (0 = unlimited)") else t("Kwota (PLN)", "Amount (PLN)")) })
                if (value is Wallet) Choice(t("Rodzaj", "Type"), walletType, WalletType.entries, {
                    when (it) { WalletType.CASH -> t("Gotówka", "Cash"); WalletType.BANK -> t("Konto", "Bank account"); WalletType.SAVINGS -> t("Oszczędności", "Savings") }
                }) { walletType = it }
                if (value is Category) {
                    OutlinedTextField(icon, { icon = it.take(12) }, label = { Text(t("Ikona", "Icon")) })
                    val names = listOf(t("Zielony", "Green"), t("Czerwony", "Red"), t("Niebieski", "Blue"), t("Fioletowy", "Purple"), t("Pomarańczowy", "Orange"))
                    Choice(t("Kolor", "Color"), color, colors, { names.getOrElse(colors.indexOf(it)) { "—" } }) { color = it }
                }
                if (value is Category || value is Schedule) Choice(
                    if (value is Category) t("Kategoria nadrzędna", "Parent category") else t("Kategoria", "Category"),
                    category, listOf(null) + ledger.categories.filter { it.id != (value as? Category)?.id }.map { it.id },
                    { id -> ledger.categories.find { it.id == id }?.name ?: "—" }) { category = it }
                if (value is Schedule) {
                    Choice(t("Rodzaj", "Type"), type, ScheduleType.entries, { scheduleLabel(it, t) }) { type = it }
                    Choice(t("Portfel", "Wallet"), wallet, ledger.wallets.map { it.id }, { id -> ledger.wallets.find { it.id == id }?.name ?: "—" }) { wallet = it }
                    OutlinedTextField(date, { date = it.take(10) }, label = { Text(t("Termin (RRRR-MM-DD)", "Due date (YYYY-MM-DD)")) })
                    OutlinedTextField(interval, { interval = it.take(3) }, label = { Text(t("Co ile miesięcy", "Repeat every N months")) })
                    if (remove != null && ledger.schedules.any { it.id == value.id }) TextButton(onClick = remove) { Text(t("Usuń harmonogram", "Delete schedule")) }
                }
            }
        },
        confirmButton = {
            val candidate = when (value) {
                is Budget -> cents?.let { value.copy(name = name.trim(), limit = it) }
                is Wallet -> value.copy(name = name.trim(), type = walletType)
                is Person -> value.copy(name = name.trim())
                is Category -> cents?.takeIf { icon.isNotBlank() }?.let { value.copy(name = name.trim(), icon = icon, color = color, parent = category, limit = it) }
                is Goal -> cents?.takeIf { it > 0 }?.let { value.copy(name = name.trim(), target = it) }
                is Schedule -> if ((cents ?: 0) > 0 && wallet != null && day != null && months != null)
                    value.copy(name = name.trim(), amount = requireNotNull(cents), next = day, type = type, wallet = requireNotNull(wallet),
                        category = category, intervalMonths = months, anchorDay = if (day == value.next) value.anchorDay else day.dayOfMonth) else null
                else -> null
            }
            Button(enabled = candidate != null && name.isNotBlank(), onClick = { save(requireNotNull(candidate)) }) { Text(t("Zapisz", "Save")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(t("Anuluj", "Cancel")) } })
}
