package homebudget.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import homebudget.core.Money
import homebudget.data.Repository
import homebudget.database.BudgetDatabase
import homebudget.database.useDatabase
import homebudget.domain.*
import homebudget.security.Vault
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal object Reminders {
    private const val NAME = "homebudget-daily"
    fun configure(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build())
        check(context)
    }
    fun check(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("$NAME-now", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(10, TimeUnit.SECONDS).build())
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val prefs = context.getSharedPreferences("preferences", 0)
        val notify = prefs.getBoolean("notifications", false)
        val author = prefs.getString("device", null) ?: return@withContext Result.success()
        try {
            val vault = Vault(context)
            BudgetDatabase.open(context, vault.databaseKey()).useDatabase { db ->
                val repo = Repository(db, vault, author)
                val lan = LanSync(context, homebudget.data.Replication(repo), vault, author)
                val today = LocalDate.now()
                val month = YearMonth.from(today)
                val t = Labels(prefs.getBoolean("english", Locale.getDefault().language == "en"))
                val alerts = mutableListOf<String>()
                for (budget in db.records().budgets().first()) {
                    val ledger = repo.observe(budget.id).first()
                    if (lan.binding(budget.id) == null) {
                        ledger.schedules.filter { it.type == ScheduleType.RECURRING && it.next <= today }.forEach { plan ->
                            var occurrence = plan
                            repeat(12) {
                                if (occurrence.next > today) return@forEach
                                try { repo.pay(budget.id, occurrence.id, occurrence.next) }
                                catch (_: IllegalArgumentException) { return@forEach }
                                catch (_: IllegalStateException) { return@forEach }
                                occurrence = occurrence.advance()
                            }
                        }
                    }
                    if (!notify) continue
                    val current = repo.observe(budget.id).first()
                    val monthly = current.transactions.filter { it.kind == Kind.EXPENSE && YearMonth.from(it.day) == month }
                    if (current.budget?.limit?.let { it > 0 && Finance.totals(monthly).expense > it } == true) {
                        alerts += t("Przekroczono limit budżetu.", "A budget limit was exceeded.")
                    }
                    if (current.categories.any { category ->
                            val ids = mutableSetOf(category.id)
                            while (ids.addAll(current.categories.filter { it.parent in ids }.map { it.id })) Unit
                            category.limit > 0 && Money.sum(monthly.filter { it.category in ids }.map { it.amount }) > category.limit
                        }) alerts += t("Przekroczono limit kategorii.", "A category limit was exceeded.")
                    if (current.schedules.any { it.next <= today.plusDays(3) && it.type != ScheduleType.RECURRING }) {
                        alerts += t("Sprawdź terminy rachunków.", "Check upcoming bill due dates.")
                    }
                }
                if (alerts.isNotEmpty()) notify(context, alerts.distinct().joinToString(" "), t, today.toString())
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun notify(context: Context, message: String, t: Labels, day: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val prefs = context.getSharedPreferences("reminders", 0)
        if (prefs.getString("day", null) == day && prefs.getString("text", null) == message) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "homebudget-reminders"
        manager.createNotificationChannel(NotificationChannel(channel, t("Przypomnienia budżetowe", "Budget reminders"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(101, NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("HomeBudget").setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
        prefs.edit().putString("day", day).putString("text", message).apply()
    }
}
