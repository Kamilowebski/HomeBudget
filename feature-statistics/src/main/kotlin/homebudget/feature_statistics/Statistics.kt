package homebudget.feature_statistics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import homebudget.feature_transactions.Choice
import java.time.LocalDate
import java.math.RoundingMode

@Composable
fun Statistics(ledger: Ledger, t: Labels) {
    val today = LocalDate.now()
    var from by remember { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var to by remember { mutableStateOf(today.toString()) }
    var period by remember { mutableStateOf(Period.DAY) }
    var section by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Point?>(null) }
    var product by remember { mutableStateOf<String?>(null) }
    val start = runCatching { LocalDate.parse(from) }.getOrNull()
    val end = runCatching { LocalDate.parse(to) }.getOrNull()
    val report = remember(ledger, start, end, period) {
        if (start != null && end != null && end >= start) Analytics.report(ledger, start, end, period, today) else null
    }
    val sections = listOf(t("Wydatki w czasie", "Spending over time"), t("Kategorie", "Categories"), t("Osoby", "People"), t("Sklepy", "Stores"),
        t("Największe wydatki", "Largest expenses"), t("Najczęstsze produkty", "Most purchased products"), t("Historia cen", "Price history"),
        t("Oszczędności", "Savings"), t("Rachunki i subskrypcje", "Bills and subscriptions"), t("Porównanie miesięcy", "Monthly comparison"))
    val points = report?.let {
        when (section) {
            0 -> it.periods; 1 -> it.categories; 2 -> it.people; 3 -> it.shops; 4 -> it.largest; 5 -> it.popular
            6 -> it.prices[product ?: it.prices.keys.firstOrNull()].orEmpty(); 7 -> it.savings; 8 -> it.recurring; else -> it.months
        }
    }.orEmpty()
    val max = points.maxOfOrNull { kotlin.math.abs(it.amount) }?.coerceAtLeast(1) ?: 1
    fun value(point: Point) = if (section == 5) point.amount.toString() else Money.format(point.amount)
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it.take(10) }, Modifier.weight(1f), label = { Text(t("Od", "From")) }, singleLine = true)
                OutlinedTextField(to, { to = it.take(10) }, Modifier.weight(1f), label = { Text(t("Do", "To")) }, singleLine = true)
            }
            if (report == null) Text(t("Podaj poprawny zakres RRRR-MM-DD.", "Enter a valid YYYY-MM-DD date range."), color = MaterialTheme.colorScheme.error)
            else {
                Card(
                    Modifier.fillMaxWidth().padding(top = 14.dp), shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(t("Bilans okresu", "Period balance"), style = MaterialTheme.typography.labelLarge)
                        Text(Money.format(report.totals.balance), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                        Statistic(t("Przychody", "Income"), report.totals.income)
                        Statistic(t("Wydatki", "Expenses"), report.totals.expense)
                        Statistic(t("Średnio dziennie", "Daily average"), report.average)
                        Statistic(t("Prognoza miesięczna", "Monthly projection"), report.forecast)
                    }
                }
            }
            Choice(t("Zestawienie", "Breakdown"), section, sections.indices.toList(), { sections[it] }) { section = it }
            if (section == 0) Choice(t("Okres", "Period"), period, Period.entries, {
                when (it) {
                    Period.DAY -> t("Dzień", "Day"); Period.WEEK -> t("Tydzień", "Week")
                    Period.MONTH -> t("Miesiąc", "Month"); Period.YEAR -> t("Rok", "Year")
                }
            }) { period = it }
            if (section == 6 && report != null) Choice(t("Produkt", "Product"), product ?: report.prices.keys.firstOrNull(),
                report.prices.keys.sorted(), { it ?: "—" }) { product = it }
        }
        if (section == 7) items(ledger.goals, key = { it.id }) {
            Text("${it.name} · ${Money.format(it.saved)} / ${Money.format(it.target)}")
        }
        if (report != null && points.isEmpty()) item { Text(t("Brak danych w zestawieniu.", "No data in this breakdown.")) }
        items(points) { point ->
            Surface(onClick = { selected = point }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(point.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(value(point), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    val fraction = kotlin.math.abs(point.amount).toBigDecimal().divide(max.toBigDecimal(), 5, RoundingMode.HALF_UP).toFloat()
                    var visible by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { visible = true }
                    val progress by animateFloatAsState(if (visible) fraction else 0f, tween(420), label = "report")
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp))
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
    selected?.let { point ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(point.label) },
            text = {
                val count = point.count?.let { "${t("Liczba zapisów", "Record count")} · $it" }
                Text(listOfNotNull(value(point), point.detail.takeIf(String::isNotBlank), count).joinToString("\n"))
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text(t("Zamknij", "Close")) } })
    }
}

@Composable
private fun Statistic(label: String, amount: Long) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(Money.format(amount), style = MaterialTheme.typography.labelLarge)
    }
}
