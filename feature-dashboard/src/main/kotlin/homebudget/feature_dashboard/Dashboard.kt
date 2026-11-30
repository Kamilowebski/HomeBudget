package homebudget.feature_dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import java.time.YearMonth

@Composable
fun Dashboard(ledger: Ledger, t: Labels, sync: String, openTransaction: (Transaction) -> Unit, openBudget: () -> Unit, openStats: () -> Unit) {
    val month = YearMonth.now()
    val totals = Finance.monthly(ledger, month)
    val balance = Finance.totals(ledger.transactions).balance
    val categories = ledger.transactions.filter { it.kind == Kind.EXPENSE && YearMonth.from(it.day) == month }
        .groupBy { entry -> ledger.categories.find { it.id == entry.category }?.name ?: t("Bez kategorii", "Uncategorized") }
        .mapValues { (_, rows) -> Money.sum(rows.map { it.amount }) }.toList().sortedByDescending { it.second }.take(5)
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Aktualne saldo", "Current balance"), style = MaterialTheme.typography.labelLarge)
                    Text(Money.format(balance), style = MaterialTheme.typography.displaySmall)
                    Text(ledger.budget?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider()
                    Text("${t("Przychody", "Income")}  ${Money.format(totals.income)}")
                    Text("${t("Wydatki", "Expenses")}  ${Money.format(totals.expense)}")
                    val limit = ledger.budget?.limit ?: 0
                    Text("${t("Pozostały budżet", "Remaining budget")}  ${if (limit > 0) Money.format(limit - totals.expense) else "—"}")
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = openBudget) { Text(t("Zarządzaj budżetem", "Manage budget")) }
                TextButton(onClick = openStats) { Text(t("Analiza", "Insights")) }
            }
        }
        item { Text(t("Wydatki w tym miesiącu", "This month's spending"), style = MaterialTheme.typography.titleLarge) }
        if (categories.isEmpty()) item { Text(t("Brak wydatków w tym miesiącu.", "No expenses this month.")) }
        items(categories) { (label, amount) ->
            Column(Modifier.fillMaxWidth().clickable(onClick = openStats)) {
                Text("$label · ${Money.format(amount)}")
                val width = if (totals.expense > 0) amount.toBigDecimal().divide(totals.expense.toBigDecimal(), 4, java.math.RoundingMode.HALF_UP).toFloat() else 0f
                Box(Modifier.fillMaxWidth(width).height(8.dp).background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(6.dp)))
            }
        }
        item { Text(t("Ostatnie transakcje", "Recent transactions"), style = MaterialTheme.typography.titleLarge) }
        items(ledger.transactions.take(5), key = { it.id }) {
            ListItem(headlineContent = { Text(it.name) }, supportingContent = { Text(it.day.polishDate()) },
                trailingContent = { Text(Money.format(it.amount)) }, modifier = Modifier.clickable { openTransaction(it) })
        }
        item { Text(t("Nadchodzące rachunki", "Upcoming bills"), style = MaterialTheme.typography.titleLarge) }
        items(ledger.schedules.take(5), key = { it.id }) {
            ListItem(headlineContent = { Text(it.name) }, supportingContent = { Text(it.next.polishDate()) },
                trailingContent = { Text(Money.format(it.amount)) }, modifier = Modifier.clickable(onClick = openBudget))
        }
        item { Text(sync, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(60.dp)) }
    }
}
