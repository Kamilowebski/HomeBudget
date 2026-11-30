package homebudget.feature_dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import homebudget.core.Money
import homebudget.domain.*
import java.math.RoundingMode
import java.time.YearMonth

@Composable
fun Dashboard(ledger: Ledger, t: Labels, sync: String, openTransaction: (Transaction) -> Unit, openBudget: () -> Unit, openStats: () -> Unit) {
    val month = YearMonth.now()
    val totals = remember(ledger, month) { Finance.monthly(ledger, month) }
    val balance = remember(ledger) { Finance.totals(ledger.transactions).balance }
    val categories = remember(ledger, month) {
        ledger.transactions.filter { it.kind == Kind.EXPENSE && YearMonth.from(it.day) == month }
            .groupBy { it.category }
            .map { (id, rows) -> ledger.categories.find { it.id == id } to Money.sum(rows.map { it.amount }) }
            .sortedByDescending { it.second }.take(5)
    }
    val limit = ledger.budget?.limit ?: 0
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, top = 6.dp, end = 20.dp, bottom = 95.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item("balance") { BalanceCard(ledger.budget?.name.orEmpty(), balance, t) }
        item("month") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric(Modifier.weight(1f), t("Przychody", "Income"), totals.income, Icons.Default.KeyboardArrowDown, scheme.primaryContainer)
                Metric(Modifier.weight(1f), t("Wydatki", "Expenses"), totals.expense, Icons.Default.KeyboardArrowUp, scheme.tertiaryContainer)
            }
        }
        item("budget") {
            Surface(onClick = openBudget, shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Badge(Icons.Default.CheckCircle, scheme.primaryContainer)
                        Column(Modifier.weight(1f)) {
                            Text(t("Budżet miesięczny", "Monthly budget"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (limit > 0) t("Pozostało", "Remaining") + " · " + Money.format(limit - totals.expense)
                                else t("Ustaw limit wydatków", "Set a spending limit"),
                                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                    if (limit > 0) SpendingBar(totals.expense, limit)
                }
            }
        }
        item("spending") {
            SectionTitle(t("Wydatki w tym miesiącu", "Spending this month"), t("Analiza", "Insights"), openStats)
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                if (categories.isEmpty()) {
                    EmptyRow(Icons.Default.Info, t("Brak wydatków w tym miesiącu", "No spending this month"))
                } else Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    for ((category, amount) in categories) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(category?.icon ?: "•", color = scheme.primary)
                                Text(category?.name ?: t("Bez kategorii", "Uncategorized"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Text(Money.format(amount), style = MaterialTheme.typography.labelLarge)
                            }
                            SpendingBar(amount, totals.expense)
                        }
                    }
                }
            }
        }
        item("recent-heading") { SectionTitle(t("Ostatnie transakcje", "Recent transactions")) }
        if (ledger.transactions.isEmpty()) item("recent-empty") {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                EmptyRow(Icons.Default.List, t("Brak transakcji", "No transactions"))
            }
        }
        items(ledger.transactions.take(5), key = { it.id }, contentType = { "transaction" }) { entry ->
            val income = entry.kind == Kind.INCOME
            val icon = when (entry.kind) {
                Kind.INCOME -> Icons.Default.KeyboardArrowDown
                Kind.EXPENSE -> Icons.Default.KeyboardArrowUp
                Kind.TRANSFER -> Icons.AutoMirrored.Filled.ArrowForward
            }
            ActivityRow(
                entry.name, entry.day.polishDate(), Money.format(if (entry.kind == Kind.EXPENSE) -entry.amount else entry.amount),
                icon, if (income) scheme.primaryContainer else scheme.secondaryContainer
            ) { openTransaction(entry) }
        }
        item("bill-heading") { SectionTitle(t("Nadchodzące rachunki", "Upcoming bills")) }
        if (ledger.schedules.isEmpty()) item("bill-empty") {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                EmptyRow(Icons.Default.DateRange, t("Brak zaplanowanych rachunków", "No scheduled bills"))
            }
        }
        items(ledger.schedules.take(5), key = { it.id }, contentType = { "bill" }) { bill ->
            ActivityRow(bill.name, bill.next.polishDate(), Money.format(bill.amount), Icons.Default.DateRange, scheme.tertiaryContainer, openBudget)
        }
        item("sync") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, null, Modifier.size(15.dp), tint = scheme.primary)
                Text(sync, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BalanceCard(name: String, balance: Long, t: Labels) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF122B23), Color(0xFF285B49))))
    ) {
        Image(painterResource(R.drawable.budget_hero), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xEE10251E), Color(0xC210251E), Color.Transparent))))
        Column(Modifier.fillMaxWidth().padding(horizontal = 23.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Home, null, Modifier.size(18.dp), tint = Color(0xFFB3E8CB))
                Text(name, color = Color(0xFFCBE6D8), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(8.dp))
            Text(t("Aktualne saldo", "Current balance"), color = Color(0xFFD2E9DD), style = MaterialTheme.typography.bodyMedium)
            Text(Money.format(balance), color = Color(0xFFF1FFF7), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.displaySmall)
        }
    }
}

@Composable
private fun Metric(modifier: Modifier, label: String, amount: Long, icon: ImageVector, color: Color) {
    Surface(modifier, shape = RoundedCornerShape(23.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Badge(icon, color)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Money.format(amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Badge(icon: ImageVector, color: Color) {
    Box(Modifier.size(39.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ActivityRow(title: String, date: String, amount: String, icon: ImageVector, color: Color, open: () -> Unit) {
    Surface(onClick = open, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Badge(icon, color)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(amount, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun EmptyRow(icon: ImageVector, label: String) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Badge(icon, MaterialTheme.colorScheme.secondaryContainer)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SpendingBar(amount: Long, maximum: Long) {
    val fraction = if (maximum > 0) amount.coerceIn(0, maximum).toBigDecimal()
        .divide(maximum.toBigDecimal(), 4, RoundingMode.HALF_UP).toFloat() else 0f
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val progress by animateFloatAsState(if (visible) fraction else 0f, tween(450), label = "spending")
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape))
}
