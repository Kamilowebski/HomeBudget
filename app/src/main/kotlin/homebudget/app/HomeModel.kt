package homebudget.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import homebudget.data.*
import homebudget.database.BudgetDatabase
import homebudget.domain.*
import homebudget.security.Vault
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class Services(val vault: Vault, val repository: Repository, val lan: LanSync)

class HomeModel(application: Application) : AndroidViewModel(application) {
    val settings = application.getSharedPreferences("preferences", 0)
    val services = MutableStateFlow<Services?>(null)
    val budget = MutableStateFlow(settings.getString("budget", null))
    val ledger = MutableStateFlow(Ledger())
    val unlocked = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val role = MutableStateFlow(Role.OWNER)
    private var generation = 0

    init {
        viewModelScope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    val vault = Vault(application)
                    val db = BudgetDatabase.open(application, vault.databaseKey())
                    val author = settings.getString("device", null) ?: newId().also {
                        check(settings.edit().putString("device", it).commit())
                    }
                    val repository = Repository(db, vault, author)
                    if (budget.value == null) {
                        val existing = db.records().budgets().first().firstOrNull()?.id
                        val language = Labels(settings.getBoolean("english", java.util.Locale.getDefault().language == "en"))
                        val id = existing ?: repository.createBudget(language("Dom", "Home"), false, labels = language)
                        budget.value = id
                        check(settings.edit().putString("budget", id).commit())
                    } else {
                        db.records().budgets().first()
                    }
                    Services(vault, repository, LanSync(application, Replication(repository), vault, author))
                }
                role.value = budget.value?.let { session.lan.binding(it)?.role } ?: Role.OWNER
                services.value = session
                unlocked.value = !session.vault.hasPin
                budget.filterNotNull().collectLatest { id ->
                    session.repository.observe(id).collect { ledger.value = it }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value = "database"
            }
        }
    }

    fun select(id: String) {
        val session = services.value ?: return
        session.lan.stop()
        settings.edit().putString("budget", id).apply()
        ledger.value = Ledger(budgets = ledger.value.budgets)
        role.value = session.lan.binding(id)?.role ?: Role.OWNER
        session.lan.restoreLast(id)
        budget.value = id
    }

    fun lock() {
        if (services.value?.vault?.hasPin == true) {
            generation++
            services.value?.lan?.close()
            unlocked.value = false
        }
    }

    fun unlock() {
        unlocked.value = true
    }

    fun operation(errorCode: String = "operation", success: () -> Unit = {}, action: suspend (Services) -> Unit) {
        val session = services.value ?: return
        if (busy.value) return
        busy.value = true
        val started = generation
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { action(session) }
                if (started == generation) success()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: DuplicateReceipt) {
                if (started == generation) error.value = "duplicate"
            } catch (_: Exception) {
                if (started == generation) error.value = errorCode
            } finally {
                busy.value = false
            }
        }
    }

    fun mutation(owner: Boolean = false, success: () -> Unit = {}, action: suspend (Repository, String) -> Unit) {
        val id = budget.value ?: return
        if (!unlocked.value || role.value == Role.VIEWER || owner && role.value != Role.OWNER) return
        operation(success = { success(); Reminders.check(getApplication()) }) { action(it.repository, id) }
    }

    override fun onCleared() {
        services.value?.lan?.close()
        services.value?.repository?.db?.close()
    }
}
