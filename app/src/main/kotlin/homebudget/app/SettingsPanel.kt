package homebudget.app

import android.Manifest
import android.os.Build
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import homebudget.data.PortableBackup
import homebudget.data.Reports
import homebudget.domain.*
import kotlinx.coroutines.flow.first
import homebudget.feature_settings.Preferences
import homebudget.feature_transactions.Choice

@Composable
internal fun SettingsPanel(model: HomeModel, session: Services, ledger: Ledger, budgetId: String?, role: Role, t: Labels,
    pinSet: Boolean, bio: Boolean, secure: Boolean, theme: String, notifications: Boolean,
    changeEnglish: (Boolean) -> Unit, changeTheme: (String) -> Unit, changeSecure: (Boolean) -> Unit,
    changeBio: (Boolean) -> Unit, changeNotifications: (Boolean) -> Unit, biometricAvailable: Boolean,
    sync: String, discovered: List<String>, devices: List<Device>, pending: Pending?, link: Link?,
    changePin: () -> Unit, setMessage: (String) -> Unit) {
    val context = LocalContext.current
    val lan = session.lan
    var create by remember { mutableStateOf(false) }
    var shared by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf<String?>(null) }
    var join by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var device by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var ownFingerprint by remember { mutableStateOf<String?>(null) }
    var pairingRole by remember(pending) { mutableStateOf(Role.MEMBER) }
    var revoke by remember { mutableStateOf<Device?>(null) }
    var exportType by remember { mutableStateOf<String?>(null) }
    var passwordMode by remember { mutableStateOf<String?>(null) }
    var pass by remember { mutableStateOf("") }
    var filePassword by remember { mutableStateOf<CharArray?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changeNotifications(it) }

    fun write(uri: Uri?, kind: String) {
        val password = filePassword
        filePassword = null
        if (uri != null) model.operation("backup", success = { setMessage(t("Plik zapisany.", "File saved.")) }) {
            try {
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                    when (kind) {
                        "backup" -> PortableBackup(it.repository).export(output, requireNotNull(password))
                        "csv" -> Reports.csv(ledger, output)
                        "pdf" -> Reports.pdf(ledger, output)
                    }
                }
            } finally { password?.fill('\u0000') }
        } else password?.fill('\u0000')
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { write(it, "backup") }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { write(it, "csv") }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { write(it, "pdf") }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val password = filePassword
        filePassword = null
        var initial: String? = null
        if (uri != null && password != null) model.operation("backup", success = {
            initial?.let(model::select)
            setMessage(t("Przywrócono kopię zapasową.", "Backup restored."))
        }) {
            try {
                it.lan.stop()
                requireNotNull(context.contentResolver.openInputStream(uri)).use { input -> PortableBackup(it.repository).restore(input, password) }
                it.lan.clearBindings()
                initial = it.repository.db.records().budgets().first().first().id
            } finally { password.fill('\u0000') }
        } else password?.fill('\u0000')
    }
    fun roleLabel(value: Role) = when (value) {
        Role.OWNER -> t("Właściciel", "Owner"); Role.MEMBER -> t("Użytkownik", "Member"); Role.VIEWER -> t("Obserwator", "Viewer")
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item {
            Text(t("Budżety", "Budgets"), style = MaterialTheme.typography.titleLarge)
            Choice(t("Aktywny budżet", "Active budget"), budgetId, ledger.budgets.map { it.id },
                { id -> ledger.budgets.find { it.id == id }?.name ?: "—" }) { it?.let(model::select) }
            TextButton(onClick = { name = ""; shared = false; create = true }) { Text(t("Nowy budżet", "New budget")) }
            Text(t("Współdzielenie przez Wi-Fi", "Sharing over Wi-Fi"), style = MaterialTheme.typography.titleLarge)
            Text(sync)
            if (ledger.budget?.shared == true) Text(roleLabel(role))
            if (ledger.budget?.shared == true && role == Role.OWNER) {
                TextButton(onClick = {
                    var ticket: String? = null
                    model.operation("sync", success = { invite = ticket }) { ticket = it.lan.invite() }
                }) { Text(t("Utwórz kod parowania", "Create pairing code")) }
            }
            TextButton(onClick = { join = true; code = ""; device = "" }) { Text(t("Dołącz do budżetu", "Join a budget")) }
            if (link != null) {
                OutlinedTextField(host, { host = it.take(128) }, singleLine = true, label = { Text(t("Adres IP właściciela (opcjonalnie)", "Owner IP address (optional)")) })
                if (discovered.isNotEmpty()) Choice(t("Wykryte adresy", "Discovered addresses"), host, discovered, { it.ifBlank { "—" } }) { host = it }
                Button(onClick = {
                    val address = host.trim().ifBlank { null }
                    model.operation("sync", success = { setMessage(t("Zsynchronizowano.", "Synced.")) }) { it.lan.sync(link, address) }
                }) { Text(t("Synchronizuj teraz", "Sync now")) }
            }
            if (devices.isNotEmpty() && role == Role.OWNER) {
                Text(t("Zaufane urządzenia", "Trusted devices"), style = MaterialTheme.typography.titleMedium)
                devices.forEach { peer ->
                    ListItem(headlineContent = { Text(peer.name) }, supportingContent = { Text(roleLabel(peer.role)) },
                        trailingContent = { TextButton(onClick = { revoke = peer }) { Text(t("Cofnij", "Revoke")) } })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(t("Kopie i raporty", "Backups and reports"), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { pass = ""; passwordMode = "export" }) { Text(t("Eksportuj zaszyfrowaną kopię", "Export encrypted backup")) }
            TextButton(onClick = { pass = ""; passwordMode = "restore" }) { Text(t("Przywróć kopię", "Restore backup")) }
            TextButton(onClick = { exportType = "csv" }) { Text(t("Eksportuj transakcje do CSV", "Export transactions to CSV")) }
            TextButton(onClick = { exportType = "pdf" }) { Text(t("Eksportuj raport PDF", "Export PDF report")) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(t("Preferencje i bezpieczeństwo", "Preferences and security"), style = MaterialTheme.typography.titleLarge)
            Preferences(t, theme, secure, pinSet, bio, biometricAvailable, notifications, changeEnglish, changeTheme, changeSecure, changePin,
                changeBio, setNotifications = {
                    if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else changeNotifications(it)
                }, lock = model::lock)
        }
    }
    if (create) AlertDialog(onDismissRequest = { create = false }, title = { Text(t("Utwórz budżet", "Create budget")) },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(160) }, label = { Text(t("Nazwa", "Name")) })
                Choice(t("Widoczność", "Visibility"), shared, listOf(false, true),
                    { if (it) t("Współdzielony", "Shared") else t("Prywatny", "Private") }) { shared = it }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = {
                val requestedName = name
                val requestedShared = shared
                var id: String? = null
                model.operation(success = { create = false; id?.let(model::select) }) { id = it.repository.createBudget(requestedName, requestedShared, labels = t) }
            }) { Text(t("Utwórz", "Create")) }
        }, dismissButton = { TextButton(onClick = { create = false }) { Text(t("Anuluj", "Cancel")) } })
    invite?.let { value ->
        AlertDialog(onDismissRequest = { invite = null }, title = { Text(t("Kod parowania", "Pairing code")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Przekaż kod bezpośrednio domownikowi. Wygasa po 3 minutach i działa jednorazowo.", "Share this code directly with the household member. It expires in 3 minutes and can be used once."))
                    SelectionContainer { Text(value) }
                }
            }, confirmButton = { TextButton(onClick = { invite = null }) { Text(t("Zamknij", "Close")) } })
    }
    if (join) AlertDialog(onDismissRequest = { join = false }, title = { Text(t("Dołącz do budżetu", "Join budget")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(device, { device = it.take(64) }, label = { Text(t("Nazwa urządzenia", "Device name")) }, singleLine = true)
                OutlinedTextField(code, { code = it.take(256) }, label = { Text(t("Pełny kod parowania", "Full pairing code")) })
                OutlinedTextField(host, { host = it.take(128) }, label = { Text(t("Inny adres IP (opcjonalnie)", "Alternate IP address (optional)")) }, singleLine = true)
                if (discovered.isNotEmpty()) Choice(t("Wykryte adresy", "Discovered addresses"), host, discovered, { it.ifBlank { "—" } }) { host = it }
                ownFingerprint?.let { key -> SelectionContainer { Text(key.chunked(8).joinToString(" ")) } }
                Text(t("Po zatwierdzeniu przez właściciela ponów połączenie.", "Connect again after the owner approves."))
            }
        }, confirmButton = {
            Button(enabled = code.count { it == '|' } == 2 && device.isNotBlank(), onClick = {
                val address = host.trim()
                val full = if (address.isBlank()) code else address + "|" + code.substringAfter('|')
                val deviceName = device
                var id: String? = null
                var fingerprint: String? = null
                model.operation("sync", success = {
                    ownFingerprint = fingerprint
                    if (id != null) { model.select(requireNotNull(id)); join = false; code = "" }
                    else setMessage(t("Poproś właściciela o zatwierdzenie.", "Ask the owner to approve the request."))
                }) {
                    fingerprint = it.lan.fingerprint
                    val paired = it.lan.join(full, deviceName)
                    if (paired != null) {
                        it.lan.sync(requireNotNull(it.lan.binding(paired.first)))
                        id = paired.first
                    }
                }
            }) { Text(t("Połącz", "Connect")) }
        }, dismissButton = { TextButton(onClick = { join = false }) { Text(t("Zamknij", "Close")) } })
    if (pending != null && role == Role.OWNER) AlertDialog(onDismissRequest = { lan.approve(null) },
        title = { Text(t("Zatwierdzić urządzenie?", "Approve device?")) }, text = {
            Column {
                Text(pending.device.name)
                SelectionContainer { Text(pending.device.pin.chunked(8).joinToString(" ")) }
                Text(t("Porównaj odcisk certyfikatu z odciskiem pokazanym na drugim urządzeniu.", "Compare the certificate fingerprint against the other device."))
                Choice(t("Rola", "Role"), pairingRole, listOf(Role.MEMBER, Role.VIEWER), ::roleLabel) { pairingRole = it }
            }
        }, confirmButton = { Button(onClick = {
            val approvedRole = pairingRole
            model.operation("sync") { it.lan.approve(approvedRole) }
        }) { Text(t("Zatwierdź", "Approve")) } },
        dismissButton = { TextButton(onClick = { lan.approve(null) }) { Text(t("Odrzuć", "Reject")) } })
    revoke?.let { peer -> AlertDialog(onDismissRequest = { revoke = null }, title = { Text(peer.name) },
        text = { Text(t("Urządzenie straci dostęp do kolejnych synchronizacji. Wcześniej pobrane dane mogą pozostać na tym urządzeniu.",
            "The device will lose access to future syncs. Previously downloaded data may remain on the device.")) },
        confirmButton = { Button(onClick = { model.operation("sync", success = { revoke = null }) { it.lan.revoke(peer.pin) } }) { Text(t("Cofnij dostęp", "Revoke access")) } },
        dismissButton = { TextButton(onClick = { revoke = null }) { Text(t("Anuluj", "Cancel")) } }) }
    exportType?.let { kind -> AlertDialog(onDismissRequest = { exportType = null }, title = { Text(t("Nieszyfrowany eksport", "Unencrypted export")) },
        text = { Text(t("Plik zawiera jawne dane finansowe. Każdy z dostępem do pliku może je odczytać.", "Anyone with access to this file can read its financial data.")) },
        confirmButton = { Button(onClick = {
            exportType = null
            if (kind == "csv") csv.launch("homebudget-transactions.csv") else pdf.launch("homebudget-report.pdf")
        }) { Text(t("Eksportuj", "Export")) } },
        dismissButton = { TextButton(onClick = { exportType = null }) { Text(t("Anuluj", "Cancel")) } }) }
    passwordMode?.let { mode ->
        AlertDialog(onDismissRequest = { passwordMode = null; pass = "" },
            title = { Text(if (mode == "export") t("Hasło kopii zapasowej", "Backup password") else t("Zastąpić lokalne dane?", "Replace local data?")) },
            text = {
                Column {
                    if (mode == "restore") Text(t("Przywrócenie zastąpi wszystkie lokalne budżety. Sprowadzi budżety współdzielone do trybu prywatnego.",
                        "Restoring replaces all local budgets and converts shared budgets to private ones."))
                    OutlinedTextField(pass, { pass = it.take(256) }, label = { Text(t("Hasło (min. 10 znaków)", "Password (at least 10 characters)")) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            }, confirmButton = { Button(enabled = pass.length >= 10, onClick = {
                filePassword?.fill('\u0000')
                filePassword = pass.toCharArray()
                pass = ""
                passwordMode = null
                if (mode == "export") backup.launch("homebudget.hbk") else restore.launch(arrayOf("*/*"))
            }) { Text(t("Wybierz plik", "Choose file")) } },
            dismissButton = { TextButton(onClick = { passwordMode = null; pass = "" }) { Text(t("Anuluj", "Cancel")) } })
    }
}
