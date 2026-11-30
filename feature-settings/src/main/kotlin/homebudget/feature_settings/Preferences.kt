package homebudget.feature_settings

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import homebudget.domain.Labels
import homebudget.feature_transactions.Choice

@Composable
fun Preferences(t: Labels, theme: String, screenshots: Boolean, pin: Boolean, biometric: Boolean,
    biometricAvailable: Boolean, notifications: Boolean, language: (Boolean) -> Unit,
    setTheme: (String) -> Unit, setScreenshots: (Boolean) -> Unit, setPin: () -> Unit,
    setBiometric: (Boolean) -> Unit, setNotifications: (Boolean) -> Unit, lock: () -> Unit) {
    Choice(t("Język", "Language"), t.english, listOf(false, true), { if (it) "English" else "Polski" }, language)
    Choice(t("Motyw", "Theme"), theme, listOf("system", "light", "dark"), {
        when (it) { "light" -> t("Jasny", "Light"); "dark" -> t("Ciemny", "Dark"); else -> t("Systemowy", "System") }
    }, setTheme)
    ListItem(headlineContent = { Text(t("Blokuj zrzuty ekranu", "Block screenshots")) },
        trailingContent = { Switch(screenshots, setScreenshots) })
    ListItem(headlineContent = { Text(t("Powiadomienia", "Notifications")) },
        supportingContent = { Text(t("Terminy rachunków i limity", "Due bills and spending limits")) },
        trailingContent = { Switch(notifications, setNotifications) })
    TextButton(onClick = setPin) { Text(if (pin) t("Zmień PIN", "Change PIN") else t("Ustaw PIN", "Set PIN")) }
    if (pin) {
        ListItem(headlineContent = { Text(t("Odblokowanie biometryczne", "Biometric unlock")) },
            trailingContent = { Switch(biometric, setBiometric, enabled = biometricAvailable) })
        TextButton(onClick = lock) { Text(t("Zablokuj teraz", "Lock now")) }
    }
}
