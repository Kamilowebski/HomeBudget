package homebudget.feature_receipts

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import homebudget.feature_transactions.LedgerCard
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import homebudget.feature_transactions.Choice
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Archive(ledger: Ledger, t: Labels, writable: Boolean, camera: () -> Unit, gallery: () -> Unit, manual: () -> Unit, open: (Receipt) -> Unit) {
    var query by remember { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (writable) {
                    Button(onClick = camera, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Default.Star, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("Skanuj aparatem", "Scan with camera"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(onClick = gallery, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.AccountBox, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Galeria", "Gallery"))
                        }
                        FilledTonalButton(onClick = manual, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Edit, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Ręcznie", "Manual"))
                        }
                    }
                }
                OutlinedTextField(query, { query = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true,
                    shape = RoundedCornerShape(20.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
                    label = { Text(t("Szukaj w archiwum", "Search archive")) })
            }
        }
        val rows = ledger.receipts.filter { listOf(it.store, it.nip, it.number).any { text -> text.orEmpty().contains(query, true) } }
        if (rows.isEmpty()) item { LedgerCard(Icons.Default.List, t("Brak paragonów", "No receipts")) }
        items(rows, key = { it.id }) { receipt ->
            val status = if (receipt.id in ledger.uncountedReceiptIds) t("Poza bilansem", "Excluded from balance") else null
            val subtitle = listOfNotNull(receipt.day?.polishDate(), status).joinToString(" · ")
            LedgerCard(Icons.Default.List, receipt.store ?: t("Paragon", "Receipt"), subtitle,
                receipt.total?.let(Money::format)) { open(receipt) }
        }
        item { Spacer(Modifier.height(70.dp)) }
    }
}

@Composable
fun PrepareImage(initial: Bitmap, t: Labels, close: () -> Unit, ready: (Receipt) -> Unit) {
    var bitmap by remember { mutableStateOf(initial) }
    val margins = remember { mutableStateListOf(0f, 0f, 0f, 0f) }
    var crop by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun edit(transform: (Bitmap) -> Bitmap) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { transform(bitmap) } }
            result.onSuccess { bitmap = it }.onFailure { error = true }
            busy = false
        }
    }
    fun finish(ocr: Boolean) {
        busy = true
        error = false
        scope.launch {
            try {
                val receipt = if (ocr) Images.recognize(bitmap) else Receipt()
                val bytes = withContext(Dispatchers.Default) { Images.compress(bitmap) }
                ready(receipt.copy(image = bytes))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Image(bitmap.asImageBitmap(), t("Zdjęcie paragonu", "Receipt photo"), Modifier.fillMaxWidth().height(300.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                TextButton(enabled = !busy, onClick = { edit { Images.rotate(it) } }) { Text(t("Obróć", "Rotate")) }
                TextButton(enabled = !busy, onClick = { edit(Images::contrast) }) { Text(t("Kontrast", "Contrast")) }
                TextButton(enabled = !busy, onClick = { crop = !crop }) { Text(t("Kadruj", "Crop")) }
            }
            if (crop) {
                listOf(t("Lewa", "Left"), t("Góra", "Top"), t("Prawa", "Right"), t("Dół", "Bottom")).forEachIndexed { index, label ->
                    Text(label)
                    Slider(margins[index], { margins[index] = it }, valueRange = 0f..0.4f, enabled = !busy)
                }
                Button(enabled = !busy, onClick = {
                    val (left, top, right, bottom) = margins
                    edit { source ->
                        val x = (source.width * left).toInt()
                        val y = (source.height * top).toInt()
                        Bitmap.createBitmap(source, x, y, source.width - x - (source.width * right).toInt(),
                            source.height - y - (source.height * bottom).toInt())
                    }
                    crop = false
                    margins.indices.forEach { margins[it] = 0f }
                }) { Text(t("Zastosuj kadr", "Apply crop")) }
            }
            if (error) Text(t("Nie udało się przetworzyć zdjęcia.", "Could not process the photo."), color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !busy, onClick = { finish(true) }) { Text(t("Rozpoznaj tekst offline", "Recognize text offline")) }
            TextButton(enabled = !busy, onClick = { finish(false) }) { Text(t("Wprowadź dane ręcznie", "Enter data manually")) }
            TextButton(onClick = close) { Text(t("Anuluj", "Cancel")) }
        }
    }
}

private data class ItemForm(val name: String = "", val quantity: String = "", val unit: String = "", val discount: String = "",
    val total: String = "", val category: String? = null) {
    fun parse(): ReceiptItem? {
        if (name.isBlank() || (quantity.isNotBlank() && !quantity.matches(Regex("[0-9]{1,6}([.,][0-9]{1,4})?")))) return null
        if (listOf(unit, discount, total).any { it.isNotBlank() && Money.parse(it) == null }) return null
        return ReceiptItem(name.trim(), quantity.takeIf(String::isNotBlank), Money.parse(unit), Money.parse(discount), Money.parse(total), category)
    }
}

@Composable
fun ReceiptEditor(initial: Receipt, ledger: Ledger, t: Labels, close: () -> Unit, save: (Receipt, String, String?, Boolean) -> Unit) {
    var store by remember { mutableStateOf(initial.store.orEmpty()) }
    var day by remember { mutableStateOf(initial.day?.toString().orEmpty()) }
    var time by remember { mutableStateOf(initial.time.orEmpty()) }
    var number by remember { mutableStateOf(initial.number.orEmpty()) }
    var nip by remember { mutableStateOf(initial.nip.orEmpty()) }
    var payment by remember { mutableStateOf(initial.payment.orEmpty()) }
    var total by remember { mutableStateOf(initial.total?.let(Money::edit).orEmpty()) }
    var wallet by remember { mutableStateOf(ledger.wallets.firstOrNull()?.id) }
    var person by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    var editedItem by remember { mutableStateOf<Int?>(null) }
    val rows = remember {
        initial.items.map { item ->
            val suggested = suggestCategory(item.name, ledger.categories, ledger.remembered)
            ItemForm(item.name, item.quantity.orEmpty(), item.unitPrice?.let(Money::edit).orEmpty(), item.discount?.let(Money::edit).orEmpty(),
                item.total?.let(Money::edit).orEmpty(), item.category ?: suggested)
        }.toMutableStateList()
    }
    val parsed = rows.mapNotNull(ItemForm::parse)
    val date = runCatching { LocalDate.parse(day) }.getOrNull()
    val dateValid = date?.year in 1900..2200
    val timeValid = time.isBlank() || runCatching { LocalTime.parse(time) }.isSuccess
    val nipValid = nip.isBlank() || nip.matches(Regex("[0-9]{10}"))
    val cents = Money.parse(total)?.takeIf { it > 0 }
    fun optional(value: String) = value.trim().takeIf { it.isNotEmpty() }
    val receipt = initial.copy(store = optional(store), day = date, time = optional(time), number = optional(number), nip = optional(nip),
        payment = optional(payment), total = cents, items = parsed)
    val allocationValid = cents != null && runCatching { Finance.allocations(receipt) }.isSuccess
    val enabled = wallet != null && dateValid && timeValid && nipValid && allocationValid && rows.size == parsed.size
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(t("Sprawdź paragon", "Review receipt"), style = MaterialTheme.typography.headlineSmall)
            Field(store, { store = it.take(160) }, t("Sklep", "Store"))
            Field(day, { day = it.take(10) }, t("Data (RRRR-MM-DD)", "Date (YYYY-MM-DD)"), day.isNotBlank() && !dateValid)
            Field(time, { time = it.take(8) }, t("Godzina (GG:MM)", "Time (HH:MM)"), !timeValid)
            Field(number, { number = it.take(160) }, t("Numer paragonu", "Receipt number"))
            Field(nip, { nip = it.take(10) }, t("NIP sprzedawcy", "Seller tax ID"), !nipValid)
            Field(payment, { payment = it.take(160) }, t("Metoda płatności", "Payment method"))
            Field(total, { total = it.take(16) }, t("Suma (PLN)", "Total (PLN)"), total.isNotBlank() && !allocationValid)
            if (cents != null && !allocationValid) Text(t("Suma pozycji przekracza kwotę paragonu.", "Line totals exceed the receipt total."), color = MaterialTheme.colorScheme.error)
            Choice(t("Portfel", "Wallet"), wallet, ledger.wallets.map { it.id }, { id -> ledger.wallets.find { it.id == id }?.name ?: "—" }) { wallet = it }
            Choice(t("Osoba", "Person"), person, listOf(null) + ledger.people.map { it.id }, { id -> ledger.people.find { it.id == id }?.name ?: "—" }) { person = it }
            Text(t("Pozycje", "Items"), style = MaterialTheme.typography.titleLarge)
        }
        items(rows.size) { index ->
            val item = rows[index]
            ListItem(headlineContent = { Text(item.name) }, supportingContent = {
                Text(ledger.categories.find { it.id == item.category }?.name.orEmpty())
            }, trailingContent = { Text(item.total.ifBlank { "—" }) }, modifier = Modifier.clickable { editedItem = index })
        }
        item {
            TextButton(enabled = rows.size < 250, onClick = { editedItem = rows.size }) { Text(t("Dodaj pozycję", "Add item")) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = enabled, onClick = {
                    if (ledger.receipts.any(receipt::potentialDuplicate)) duplicate = true
                    else save(receipt, requireNotNull(wallet), person, false)
                }) { Text(t("Zapisz", "Save")) }
                TextButton(onClick = close) { Text(t("Anuluj", "Cancel")) }
            }
        }
    }
    if (duplicate) AlertDialog(onDismissRequest = { duplicate = false }, title = { Text(t("Możliwy duplikat", "Possible duplicate")) },
        text = { Text(t("Podobny paragon jest już w archiwum.", "A similar receipt is already archived.")) },
        confirmButton = { Button(onClick = { duplicate = false; save(receipt, requireNotNull(wallet), person, true) }) { Text(t("Zapisz mimo to", "Save anyway")) } },
        dismissButton = { TextButton(onClick = { duplicate = false }) { Text(t("Anuluj", "Cancel")) } })
    editedItem?.let { index ->
        var item by remember { mutableStateOf(rows.getOrNull(index) ?: ItemForm()) }
        AlertDialog(onDismissRequest = { editedItem = null }, title = { Text(t("Pozycja paragonu", "Receipt item")) }, text = {
            Column(Modifier.heightIn(max = 450.dp).verticalScroll(rememberScrollState())) {
                Field(item.name, { item = item.copy(name = it.take(160)) }, t("Produkt", "Product"))
                Field(item.quantity, { item = item.copy(quantity = it.take(12)) }, t("Ilość", "Quantity"))
                Field(item.unit, { item = item.copy(unit = it.take(16)) }, t("Cena jednostkowa", "Unit price"))
                Field(item.discount, { item = item.copy(discount = it.take(16)) }, t("Rabat", "Discount"))
                Field(item.total, { item = item.copy(total = it.take(16)) }, t("Wartość po rabacie", "Net line total"))
                Choice(t("Kategoria", "Category"), item.category, listOf(null) + ledger.categories.map { it.id }, { id ->
                    ledger.categories.find { it.id == id }?.name ?: "—"
                }) { item = item.copy(category = it) }
            }
        }, confirmButton = { Button(enabled = item.parse() != null, onClick = {
            if (index == rows.size) rows.add(item) else rows[index] = item
            editedItem = null
        }) { Text(t("Zatwierdź", "Apply")) } }, dismissButton = {
            if (index < rows.size) TextButton(onClick = { rows.removeAt(index); editedItem = null }) { Text(t("Usuń", "Remove")) }
        })
    }
}

@Composable
private fun Field(value: String, change: (String) -> Unit, name: String, error: Boolean = false) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(name) }, singleLine = true, isError = error)
}
