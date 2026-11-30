package homebudget.feature_transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import java.time.LocalDate

@Composable
fun <T> Choice(label: String, current: T, options: List<T>, text: (T) -> String, change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label · ${text(current)}") }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(text(option)) }, onClick = {
                expanded = false
                change(option)
            }) }
        }
    }
}

fun kindName(kind: Kind, t: Labels) = when (kind) {
    Kind.INCOME -> t("Przychód", "Income")
    Kind.EXPENSE -> t("Wydatek", "Expense")
    Kind.TRANSFER -> t("Przelew", "Transfer")
}

@Composable
fun Transactions(ledger: Ledger, t: Labels, open: (Transaction) -> Unit) {
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<Kind?>(null) }
    var category by remember { mutableStateOf<Category?>(null) }
    var person by remember { mutableStateOf<Person?>(null) }
    var wallet by remember { mutableStateOf<Wallet?>(null) }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(false) }
    val start = runCatching { LocalDate.parse(from) }.getOrNull()
    val end = runCatching { LocalDate.parse(to) }.getOrNull()
    val rows = remember(ledger, query, kind, category, person, wallet, start, end) {
        ledger.transactions.filter {
            (kind == null || it.kind == kind) && (category == null || it.category == category?.id) &&
                (person == null || it.person == person?.id) && (wallet == null || it.wallet == wallet?.id || it.destination == wallet?.id) &&
                (start == null || it.day >= start) && (end == null || it.day <= end) &&
                (it.name.contains(query, true) || it.note.contains(query, true))
        }
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(query, { query = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true,
                shape = RoundedCornerShape(20.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
                label = { Text(t("Szukaj transakcji", "Search transactions")) })
            FilterChip(selected = filters, onClick = { filters = !filters }, label = { Text(t("Filtry", "Filters")) },
                leadingIcon = { Icon(Icons.Default.Settings, null, Modifier.size(16.dp)) })
            AnimatedVisibility(visible = filters) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val all = t("Wszystkie", "All")
                    Choice(t("Typ", "Type"), kind, listOf(null) + Kind.entries, { it?.let { value -> kindName(value, t) } ?: all }) { kind = it }
                    Choice(t("Kategoria", "Category"), category, listOf(null) + ledger.categories, { it?.name ?: all }) { category = it }
                    Choice(t("Osoba", "Person"), person, listOf(null) + ledger.people, { it?.name ?: all }) { person = it }
                    Choice(t("Portfel", "Wallet"), wallet, listOf(null) + ledger.wallets, { it?.name ?: all }) { wallet = it }
                    OutlinedTextField(from, { from = it.take(10) }, label = { Text(t("Od (RRRR-MM-DD)", "From (YYYY-MM-DD)")) }, isError = from.isNotEmpty() && start == null)
                    OutlinedTextField(to, { to = it.take(10) }, label = { Text(t("Do (RRRR-MM-DD)", "To (YYYY-MM-DD)")) }, isError = to.isNotEmpty() && end == null)
                }
            }
        }
        if (rows.isEmpty()) item {
            LedgerCard(Icons.Default.List, t("Brak pasujących transakcji", "No matching transactions"))
        }
        items(rows, key = { it.id }) { entry ->
            val icon = when (entry.kind) {
                Kind.INCOME -> Icons.Default.KeyboardArrowDown
                Kind.EXPENSE -> Icons.Default.KeyboardArrowUp
                Kind.TRANSFER -> Icons.Default.Refresh
            }
            LedgerCard(icon, entry.name, "${entry.day.polishDate()} · ${kindName(entry.kind, t)}",
                Money.format(if (entry.kind == Kind.EXPENSE) -entry.amount else entry.amount)) { open(entry) }
        }
        item { Spacer(Modifier.height(76.dp)) }
    }
}

@Composable
fun LedgerCard(icon: ImageVector, title: String, subtitle: String? = null, amount: String? = null, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(20.dp)
    val palette = MaterialTheme.colorScheme
    if (onClick == null) Surface(color = palette.surfaceContainerLow, shape = shape) {
        LedgerCardContent(icon, title, subtitle, amount)
    } else Surface(onClick = onClick, color = palette.surfaceContainerLow, shape = shape) {
        LedgerCardContent(icon, title, subtitle, amount)
    }
}

@Composable
private fun LedgerCardContent(icon: ImageVector, title: String, subtitle: String?, amount: String?) {
    val palette = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(palette.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = palette.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
        }
        if (amount != null) Text(amount, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TransactionEditor(ledger: Ledger, t: Labels, initial: Transaction?, initialKind: Kind, close: () -> Unit,
    save: (Transaction) -> Unit, remove: (String) -> Unit, openReceipt: (String) -> Unit,
    chooseAttachment: () -> Unit, attachment: ByteArray?, viewAttachment: (() -> Unit)?
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var amount by remember { mutableStateOf(initial?.amount?.let(Money::edit).orEmpty()) }
    var day by remember { mutableStateOf((initial?.day ?: LocalDate.now()).toString()) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var kind by remember { mutableStateOf(initial?.kind ?: initialKind) }
    var wallet by remember { mutableStateOf(initial?.wallet ?: ledger.wallets.firstOrNull()?.id) }
    var to by remember { mutableStateOf(initial?.destination) }
    var category by remember { mutableStateOf(initial?.category) }
    var person by remember { mutableStateOf(initial?.person) }
    var confirm by remember { mutableStateOf(false) }
    val cents = Money.parse(amount)?.takeIf { it > 0 }
    val date = runCatching { LocalDate.parse(day) }.getOrNull()
    val receipt = initial?.receipt
    AlertDialog(onDismissRequest = close, title = { Text(t("Transakcja", "Transaction")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (receipt != null) {
                    Text(initial.name)
                    Text(Money.format(initial.amount))
                    TextButton(onClick = { openReceipt(receipt) }) { Text(t("Pokaż paragon", "View receipt")) }
                } else {
                    Choice(t("Typ", "Type"), kind, Kind.entries, { kindName(it, t) }) { kind = it }
                    OutlinedTextField(name, { name = it.take(160) }, label = { Text(t("Nazwa", "Name")) }, singleLine = true)
                    OutlinedTextField(amount, { amount = it.take(16) }, label = { Text(t("Kwota (PLN)", "Amount (PLN)")) }, singleLine = true, isError = amount.isNotEmpty() && cents == null)
                    OutlinedTextField(day, { day = it.take(10) }, label = { Text(t("Data (RRRR-MM-DD)", "Date (YYYY-MM-DD)")) }, singleLine = true, isError = date == null)
                    Choice(t("Portfel", "Wallet"), wallet, ledger.wallets.map { it.id }, { id -> ledger.wallets.find { it.id == id }?.name ?: "—" }) { wallet = it }
                    if (kind == Kind.TRANSFER) {
                        Choice(t("Do portfela", "Destination"), to, ledger.wallets.filter { it.id != wallet }.map { it.id }, { id -> ledger.wallets.find { it.id == id }?.name ?: "—" }) { to = it }
                    } else {
                        Choice(t("Kategoria", "Category"), category, listOf(null) + ledger.categories.map { it.id }, { id ->
                            ledger.categories.find { it.id == id }?.let { item ->
                                val parent = ledger.categories.find { it.id == item.parent }?.name
                                listOfNotNull(parent, item.name).joinToString(" / ")
                            } ?: "—"
                        }) { category = it }
                    }
                    Choice(t("Osoba", "Person"), person, listOf(null) + ledger.people.map { it.id }, { id -> ledger.people.find { it.id == id }?.name ?: "—" }) { person = it }
                    OutlinedTextField(note, { note = it.take(4000) }, label = { Text(t("Notatka", "Note")) })
                    TextButton(onClick = chooseAttachment) {
                        Text(if (attachment == null) t("Wybierz zdjęcie", "Choose photo") else t("Zmień wybrane zdjęcie", "Replace selected photo"))
                    }
                    if (viewAttachment != null) TextButton(onClick = viewAttachment) { Text(t("Otwórz załącznik", "Open attachment")) }
                    if (initial != null) TextButton(onClick = { confirm = true }) { Text(t("Usuń", "Delete")) }
                }
            }
        },
        confirmButton = {
            if (receipt == null) Button(enabled = name.isNotBlank() && cents != null && date != null && wallet != null &&
                (kind != Kind.TRANSFER || to != null && to != wallet), onClick = {
                save(Transaction(initial?.id ?: newId(), kind, requireNotNull(cents), requireNotNull(date), name.trim(), requireNotNull(wallet),
                    if (kind == Kind.TRANSFER) to else null, if (kind == Kind.TRANSFER) null else category, person, note, attachment = attachment))
            }) { Text(t("Zapisz", "Save")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(t("Zamknij", "Close")) } }
    )
    if (confirm && initial != null) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(t("Usunąć transakcję?", "Delete transaction?")) },
        confirmButton = { TextButton(onClick = { confirm = false; remove(initial.id) }) { Text(t("Usuń", "Delete")) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("Anuluj", "Cancel")) } })
}
