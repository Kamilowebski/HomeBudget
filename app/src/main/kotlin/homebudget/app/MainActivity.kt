package homebudget.app

import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import homebudget.core.Money
import homebudget.domain.*
import homebudget.feature_budget.BudgetScreen
import homebudget.feature_dashboard.Dashboard
import homebudget.feature_receipts.*
import homebudget.feature_statistics.Statistics
import homebudget.feature_transactions.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

class MainActivity : FragmentActivity() {
    private val model by lazy { ViewModelProvider(this)[HomeModel::class.java] }
    private var activeAt = 0L
    private var backgroundAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeAt = SystemClock.elapsedRealtime()
        setContent { Home(model, this) }
        lifecycleScope.run {
            launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (isActive) {
                        delay(1000)
                        if (SystemClock.elapsedRealtime() - activeAt >= 120_000) model.lock()
                    }
                }
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        activeAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (backgroundAt != 0L && SystemClock.elapsedRealtime() - backgroundAt >= 120_000) model.lock()
        activeAt = SystemClock.elapsedRealtime()
    }

    override fun onStop() {
        backgroundAt = SystemClock.elapsedRealtime()
        model.services.value?.lan?.close()
        super.onStop()
    }

    fun screenshotProtection(enabled: Boolean) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun biometric(t: Labels, result: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) { onUserInteraction(); result() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("HomeBudget")
            .setNegativeButtonText(t("Użyj PIN-u", "Use PIN"))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build())
    }
}

private enum class Page { DASHBOARD, TRANSACTIONS, RECEIPTS, STATISTICS, SETTINGS, BUDGET, CAMERA, IMAGE, REVIEW, DETAIL }
private data class TxDialog(val kind: Kind, val entry: Transaction? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(model: HomeModel, activity: MainActivity) {
    val services by model.services.collectAsStateWithLifecycle()
    val ledger by model.ledger.collectAsStateWithLifecycle()
    val budgetId by model.budget.collectAsStateWithLifecycle()
    val unlocked by model.unlocked.collectAsStateWithLifecycle()
    val role by model.role.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val settings = model.settings
    var english by remember { mutableStateOf(settings.getBoolean("english", Locale.getDefault().language == "en")) }
    var theme by remember { mutableStateOf(settings.getString("theme", "system") ?: "system") }
    var secure by remember { mutableStateOf(settings.getBoolean("secure", true)) }
    var bio by remember { mutableStateOf(settings.getBoolean("bio", false)) }
    var notifications by remember { mutableStateOf(settings.getBoolean("notifications", false)) }
    var pinSet by remember { mutableStateOf(false) }
    val t = Labels(english)
    val dark = theme == "dark" || theme == "system" && isSystemInDarkTheme()
    val context = LocalContext.current
    val biometricAvailable = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    SideEffect {
        activity.screenshotProtection(secure || !unlocked)
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    LaunchedEffect(services) {
        pinSet = services?.vault?.hasPin == true
        if (services != null) Reminders.configure(context)
        budgetId?.let { model.role.value = services?.lan?.binding(it)?.role ?: Role.OWNER; services?.lan?.restoreLast(it) }
    }
    MaterialTheme(colorScheme = if (Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) darkColorScheme(primary = Color(0xffa8d5b9)) else lightColorScheme(primary = Color(0xff2f674d))) {
        val session = services
        Surface(Modifier.fillMaxSize()) {
            if (session == null) {
                Box(contentAlignment = Alignment.Center) {
                    if (error == "database") Text(t("Nie można otworzyć bezpiecznej bazy danych.", "Unable to open the encrypted database."))
                    else CircularProgressIndicator()
                }
            } else if (!unlocked) {
                PinEntry(t, false, bio && biometricAvailable, busy, error == "pin",
                    onBiometric = { activity.biometric(t, model::unlock) }, submit = { pin ->
                        model.error.value = null
                        model.operation("pin", success = model::unlock) { check(it.vault.verifyPin(pin)) }
                    })
            } else {
                Workspace(model, session, activity, ledger, budgetId, role, t, busy, error, pinSet, bio, secure, theme, notifications,
                    changeEnglish = { english = it; settings.edit().putBoolean("english", it).apply() },
                    changeTheme = { theme = it; settings.edit().putString("theme", it).apply() },
                    changeSecure = { secure = it; settings.edit().putBoolean("secure", it).apply() },
                    changeBio = { enabled ->
                        if (enabled && biometricAvailable) activity.biometric(t) {
                            bio = true
                            settings.edit().putBoolean("bio", true).apply()
                        } else {
                            bio = false
                            settings.edit().putBoolean("bio", false).apply()
                        }
                    }, changePinSet = { pinSet = true },
                    changeNotifications = { notifications = it; settings.edit().putBoolean("notifications", it).apply()
                        Reminders.check(context) }, biometricAvailable = biometricAvailable)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Workspace(model: HomeModel, session: Services, activity: MainActivity, ledger: Ledger, budgetId: String?, role: Role,
    t: Labels, busy: Boolean, error: String?, pinSet: Boolean, bio: Boolean, secure: Boolean, theme: String, notifications: Boolean,
    changeEnglish: (Boolean) -> Unit, changeTheme: (String) -> Unit, changeSecure: (Boolean) -> Unit, changeBio: (Boolean) -> Unit,
    changePinSet: () -> Unit, changeNotifications: (Boolean) -> Unit, biometricAvailable: Boolean) {
    val context = LocalContext.current
    val lan = session.lan
    val discovered by lan.discovered.collectAsStateWithLifecycle()
    val last by lan.last.collectAsStateWithLifecycle()
    val pending by lan.request.collectAsStateWithLifecycle()
    val devices by lan.devices.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(Page.DASHBOARD) }
    var transaction by remember(budgetId) { mutableStateOf<TxDialog?>(null) }
    var attachment by remember(transaction) { mutableStateOf<ByteArray?>(null) }
    var showAttachment by remember { mutableStateOf<Bitmap?>(null) }
    var scan by remember { mutableStateOf<Bitmap?>(null) }
    var draft by remember { mutableStateOf<Receipt?>(null) }
    var detail by remember { mutableStateOf<Receipt?>(null) }
    var receiptPhoto by remember(detail) { mutableStateOf<Bitmap?>(null) }
    var quick by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var verifyOldPin by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val writable = role != Role.VIEWER && ledger.budget != null
    val shared = ledger.budget?.shared == true
    val link = remember(budgetId, role, shared) { budgetId?.let { lan.binding(it) } }
    val syncLabel = if (!shared) t("Budżet prywatny", "Private budget") else if (last == null) {
        t("Oczekuje na synchronizację", "Waiting to sync")
    } else {
        val formatted = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(last)
        "${t("Ostatnia synchronizacja", "Last sync")} · $formatted"
    }

    LaunchedEffect(budgetId, shared, link) {
        if (budgetId == null) return@LaunchedEffect
        activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (shared && link == null) {
                while (isActive) {
                    try { lan.host(budgetId) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    delay(5000)
                }
            } else if (link != null) {
                lan.discover()
                while (isActive) {
                    for (host in (listOf(link.host) + lan.discovered.value).distinct()) {
                        try { lan.sync(link, host); break }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    }
                    delay(45_000)
                }
            }
        }
    }
    LaunchedEffect(page) { if (page == Page.SETTINGS) runCatching { lan.discover() } }
    LaunchedEffect(error, message) {
        val text = message ?: when (error) {
            "duplicate" -> t("Podobny paragon jest już zapisany. Sprawdź archiwum.", "A similar receipt was saved. Check the archive.")
            "image" -> t("Nie można odczytać zdjęcia.", "Unable to read image.")
            "backup" -> t("Nie udało się odczytać lub zapisać pliku. Sprawdź hasło, format i rozmiar.", "File operation failed. Check the password, format and size.")
            "sync" -> t("Synchronizacja nie powiodła się. Sprawdź Wi-Fi i dostęp urządzenia.", "Sync failed. Check Wi-Fi and device access.")
            "pin" -> null
            null -> null
            else -> t("Nie udało się zapisać zmian. Sprawdź wprowadzone dane.", "Could not save changes. Check the entered data.")
        }
        if (text != null) { snackbar.showSnackbar(text); message = null; model.error.value = null }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            var image: Bitmap? = null
            model.operation("image", success = { scan = image; page = Page.IMAGE }) { image = Images.read(context, uri) }
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            var bytes: ByteArray? = null
            model.operation("image", success = { attachment = bytes }) { bytes = Images.compress(Images.read(context, uri)) }
        }
    }
    fun gallery() = photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun openReceipt(receipt: Receipt) {
        detail = receipt
        page = Page.DETAIL
    }
    fun goBack() {
        page = when (page) { Page.CAMERA, Page.IMAGE, Page.REVIEW, Page.DETAIL -> Page.RECEIPTS; else -> Page.DASHBOARD }
        scan = null
        draft = null
        detail = null
    }
    val mainPages = listOf(Page.DASHBOARD, Page.TRANSACTIONS, Page.RECEIPTS, Page.STATISTICS, Page.SETTINGS)
    val labels = listOf(t("Pulpit", "Dashboard"), t("Transakcje", "Transactions"), t("Paragony", "Receipts"), t("Statystyki", "Statistics"), t("Ustawienia", "Settings"))
    val icons = listOf(R.drawable.nav_home, R.drawable.nav_transactions, R.drawable.nav_receipts, R.drawable.nav_statistics, R.drawable.nav_settings)
    val title = labels.getOrNull(mainPages.indexOf(page)) ?: if (page == Page.BUDGET) t("Budżet", "Budget") else t("Paragon", "Receipt")
    BackHandler(page !in mainPages, onBack = ::goBack)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            title = {
                Text(if (page == Page.DASHBOARD) "HomeBudget" else title, fontWeight = FontWeight.SemiBold)
            }, navigationIcon = {
            if (page !in mainPages) IconButton(onClick = ::goBack) { Icon(Icons.Default.ArrowBack, t("Wróć", "Back")) }
        }, actions = {
            if (busy) CircularProgressIndicator(Modifier.padding(10.dp).size(24.dp), strokeWidth = 2.dp)
        }) },
        bottomBar = {
            if (page in mainPages) NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
            ) {
                mainPages.forEachIndexed { index, item ->
                    NavigationBarItem(selected = item == page, onClick = { page = item }, icon = { Icon(androidx.compose.ui.res.painterResource(icons[index]), labels[index], Modifier.size(22.dp)) },
                        label = { Text(labels[index], maxLines = 1, overflow = TextOverflow.Ellipsis) }, alwaysShowLabel = true)
                }
            }
        },
        floatingActionButton = {
            if (writable && page in mainPages && page != Page.SETTINGS) Box {
                FloatingActionButton(
                    onClick = { quick = true }, shape = RoundedCornerShape(22.dp),
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary
                ) { Icon(Icons.Default.Add, t("Szybkie dodawanie", "Quick add")) }
                DropdownMenu(quick, { quick = false }) {
                    Kind.entries.forEach { kind -> DropdownMenuItem(text = { Text(kindName(kind, t)) }, onClick = {
                        quick = false; transaction = TxDialog(kind)
                    }) }
                    DropdownMenuItem(text = { Text(t("Skanuj paragon", "Scan receipt")) }, onClick = { quick = false; page = Page.CAMERA })
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize().padding(padding),
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 45)) + slideInVertically(tween(240)) { it / 22 })
                    .togetherWith(fadeOut(tween(125)))
            },
            label = "screen",
        ) { screen ->
            when (screen) {
                Page.DASHBOARD -> Dashboard(ledger, t, syncLabel, { transaction = TxDialog(it.kind, it) }, { page = Page.BUDGET }, { page = Page.STATISTICS })
                Page.TRANSACTIONS -> Transactions(ledger, t) { transaction = TxDialog(it.kind, it) }
                Page.RECEIPTS -> Archive(ledger, t, writable, { page = Page.CAMERA }, ::gallery,
                    { draft = Receipt(); page = Page.REVIEW }, ::openReceipt)
                Page.STATISTICS -> Statistics(ledger, t)
                Page.BUDGET -> BudgetScreen(ledger, t, writable, role == Role.OWNER,
                    save = { value -> model.mutation(owner = value is Budget) { repository, id -> repository.save(id, value) } },
                    pay = { plan -> model.mutation { repository, id -> repository.pay(id, plan.id, plan.next) } },
                    contribute = { goal, amount -> model.mutation { repository, id -> repository.contribute(id, goal.id, amount) } },
                    removeSchedule = { plan -> model.mutation { repository, id -> repository.deleteSchedule(id, plan.id) } })
                Page.CAMERA -> ReceiptCamera(t, ::goBack) { scan = it; page = Page.IMAGE }
                Page.IMAGE -> scan?.let { bitmap -> PrepareImage(bitmap, t, ::goBack) { draft = it; scan = null; page = Page.REVIEW } }
                Page.REVIEW -> draft?.let { receipt ->
                    ReceiptEditor(receipt, ledger, t, ::goBack) { reviewed, wallet, person, confirm ->
                        model.mutation(success = { goBack(); message = t("Paragon zapisany.", "Receipt saved.") }) { repository, id ->
                            repository.saveReceipt(id, reviewed, wallet, person, confirm)
                        }
                    }
                }
                Page.DETAIL -> detail?.let { receipt ->
                    ReceiptDetail(receipt, ledger, t, writable, receiptPhoto,
                        load = {
                            var bitmap: Bitmap? = null
                            model.operation("image", success = {
                                if (bitmap == null) message = t("Paragon nie ma zdjęcia.", "This receipt has no photo.")
                                receiptPhoto = bitmap
                            }) { current -> bitmap = budgetId?.let { current.repository.attachment(it, "receipt", receipt.id) }?.let { Images.decode(it) } }
                        },
                        remove = { model.mutation(success = ::goBack) { repo, id -> repo.deleteReceipt(id, receipt.id) } })
                }
                Page.SETTINGS -> SettingsPanel(model, session, ledger, budgetId, role, t, pinSet, bio, secure, theme, notifications,
                    changeEnglish, changeTheme, changeSecure, changeBio, changeNotifications, biometricAvailable, syncLabel,
                    discovered, devices, pending, link, changePin = {
                        model.error.value = null; verifyOldPin = pinSet; showPin = true
                    }, setMessage = { message = it })
            }
        }
    }
    transaction?.let { dialog ->
        val entry = dialog.entry
        if (writable) TransactionEditor(ledger, t, entry, dialog.kind, { transaction = null },
            save = { value -> model.mutation(success = { transaction = null }) { repo, id -> repo.save(id, value) } },
            remove = { id -> model.mutation(success = { transaction = null }) { repo, budget -> repo.deleteTransaction(budget, id) } },
            openReceipt = { id -> ledger.receipts.find { it.id == id }?.let(::openReceipt); transaction = null },
            chooseAttachment = { attachmentPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            attachment = attachment,
            viewAttachment = entry?.takeIf { it.receipt == null }?.let {
                {
                    var bitmap: Bitmap? = null
                    model.operation("image", success = {
                        showAttachment = bitmap
                        if (bitmap == null) message = t("Brak załącznika.", "No attachment.")
                    }) { current -> bitmap = budgetId?.let { id -> current.repository.attachment(id, "transaction", entry.id) }?.let { bytes -> Images.decode(bytes) } }
                }
            })
        else if (entry != null) AlertDialog(onDismissRequest = { transaction = null }, title = { Text(entry.name) },
            text = { Text("${Money.format(entry.amount)} · ${entry.day.polishDate()}\n${entry.note}") },
            confirmButton = { TextButton(onClick = { transaction = null }) { Text(t("Zamknij", "Close")) } })
    }
    showAttachment?.let { image -> AlertDialog(onDismissRequest = { showAttachment = null },
        text = { Image(image.asImageBitmap(), t("Załącznik", "Attachment"), Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { showAttachment = null }) { Text(t("Zamknij", "Close")) } }) }
    if (showPin) AlertDialog(onDismissRequest = { showPin = false; model.error.value = null }, text = {
        key(verifyOldPin) {
            PinEntry(t, !verifyOldPin, false, busy, error == "pin", {}, submit = { pin ->
                model.error.value = null
                model.operation("pin", success = {
                    if (verifyOldPin) verifyOldPin = false
                    else { showPin = false; changePinSet() }
                }) { if (verifyOldPin) check(it.vault.verifyPin(pin)) else it.vault.setPin(pin) }
            })
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = { showPin = false; model.error.value = null }) { Text(t("Anuluj", "Cancel")) } })
}

@Composable
private fun PinEntry(t: Labels, create: Boolean, biometric: Boolean, busy: Boolean, error: Boolean, onBiometric: () -> Unit, submit: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (create) t("Ustaw kod PIN", "Set PIN") else t("Odblokuj HomeBudget", "Unlock HomeBudget"), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(pin, { pin = it.filter { c -> c in '0'..'9' }.take(12) }, label = { Text("PIN (6–12)") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
        if (create) OutlinedTextField(confirmation, { confirmation = it.filter { c -> c in '0'..'9' }.take(12) },
            label = { Text(t("Powtórz PIN", "Repeat PIN")) }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
        if (error) Text(t("Błędny PIN lub blokada czasowa. Spróbuj później.", "Incorrect PIN or temporary lockout. Try again later."), color = MaterialTheme.colorScheme.error)
        Button(enabled = !busy && pin.length >= 6 && (!create || pin == confirmation), onClick = { submit(pin); pin = ""; confirmation = "" }) {
            Text(if (create) t("Zapisz PIN", "Save PIN") else t("Odblokuj", "Unlock"))
        }
        if (biometric) TextButton(onClick = onBiometric) { Text(t("Użyj biometrii", "Use biometrics")) }
    }
}

@Composable
private fun ReceiptDetail(receipt: Receipt, ledger: Ledger, t: Labels, writable: Boolean, photo: Bitmap?, load: () -> Unit, remove: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(receipt.store ?: t("Paragon", "Receipt"), style = MaterialTheme.typography.headlineSmall)
            Text(receipt.total?.let(Money::format) ?: "—", style = MaterialTheme.typography.headlineMedium)
            if (receipt.id in ledger.uncountedReceiptIds) Text(t(
                "Poza bilansem. Paragon jest identyczny z innym lub synchronizacja jego pozycji jeszcze trwa.",
                "Excluded from balance. An identical receipt exists or its items are still syncing."
            ))
            Text(listOfNotNull(receipt.day?.polishDate(), receipt.time, receipt.number, receipt.nip, receipt.payment).joinToString(" · "))
            if (photo == null) TextButton(onClick = load) { Text(t("Otwórz zdjęcie", "Open photo")) }
            else Image(photo.asImageBitmap(), t("Zdjęcie paragonu", "Receipt photo"), Modifier.fillMaxWidth().height(320.dp))
        }
        items(receipt.items) { item ->
            ListItem(headlineContent = { Text(item.name) },
                supportingContent = {
                    Text(listOfNotNull(item.quantity, item.unitPrice?.let(Money::format),
                        item.discount?.let { "−${Money.format(it)}" }, ledger.categories.find { it.id == item.category }?.name).joinToString(" · "))
                }, trailingContent = { Text(item.total?.let(Money::format) ?: "—") })
        }
        if (writable) item { TextButton(onClick = { confirm = true }) { Text(t("Usuń paragon", "Delete receipt")) } }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(t("Usunąć paragon i jego wydatki?", "Delete receipt and its expenses?")) },
        confirmButton = { Button(onClick = { confirm = false; remove() }) { Text(t("Usuń", "Delete")) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("Anuluj", "Cancel")) } })
}
