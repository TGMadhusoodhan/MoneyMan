package moneyman.app.security

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moneyman.app.Choice
import moneyman.app.Panel
import moneyman.app.automation.AutomationNotificationAccess
import java.text.DateFormat
import java.util.Date

@Composable
internal fun SecurityScreen(
    lock: AppLock,
    backup: BackupController,
    screenshotsBlocked: Boolean,
    changeScreenshots: (Boolean) -> Unit,
    hideLedger: () -> Unit,
) {
    val policy by lock.settings.collectAsStateWithLifecycle()
    val status by lock.status.collectAsStateWithLifecycle()
    val authBusy by lock.busy.collectAsStateWithLifecycle()
    val state by backup.state.collectAsStateWithLifecycle()
    val export = state.passphraseRequest
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("Storage security", style = MaterialTheme.typography.titleLarge)
            Text("Ledger encryption unavailable")
            Text("This build opens your existing app-private ledger. Encrypted migration and replacement restore are pending verification.")
        }
        Panel {
            Text("Application lock", style = MaterialTheme.typography.titleLarge)
            Text("Use your Android screen lock. Strong biometrics are available on supported Android versions.")
            Button(enabled = !authBusy, onClick = { if (policy.enabled) lock.disable() else lock.enable() }) {
                Text(if (policy.enabled) "Disable app lock" else "Enable app lock")
            }
            Choice("Lock after leaving the app", policy.timeoutMillis.toString(),
                lockTimeoutChoices.map { it.first.toString() to it.second }) { lock.setTimeout(it.toLong()) }
            if (policy.enabled) TextButton(onClick = lock::lockNow) { Text("Lock now") }
            status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Panel {
            Text("Privacy", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = hideLedger) { Text("Hide financial screens") }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Block screenshots and recording", Modifier.weight(1f))
                Switch(checked = screenshotsBlocked, onCheckedChange = changeScreenshots, enabled = !authBusy)
            }
            Text("Recent-app previews are protected when the activity leaves the foreground.")
        }
        Panel {
            Text("Backup and recovery", style = MaterialTheme.typography.titleLarge)
            Text("Portable encrypted .moneyman backup")
            if (state.lastBackup != 0L) {
                Text("Last verified export · ${DateFormat.getDateTimeInstance().format(Date(state.lastBackup))}")
            }
            Button(enabled = !state.busy, onClick = { lock.authorize { backup.requestPassphrase(true) } }) { Text("Export encrypted backup") }
            OutlinedButton(enabled = !state.busy, onClick = { lock.authorize(backup::select) }) { Text("Open backup for validation") }
            if (state.selectedFile) TextButton(enabled = !state.busy, onClick = { lock.authorize { backup.requestPassphrase(false) } }) {
                Text("Enter backup passphrase")
            }
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = backup::cancel) { Text("Cancel operation") }
            }
            state.message?.let { Text(it) }
            state.preview?.let {
                Text("Validated backup", style = MaterialTheme.typography.titleMedium)
                Text(it)
                Text("Replacing the ledger requires verified encrypted storage.")
                TextButton(onClick = backup::clearPreview) { Text("Close preview") }
            }
        }
        Panel {
            Text("Automation security", style = MaterialTheme.typography.titleLarge)
            Text(AutomationNotificationAccess.disclosure)
        }
    }
    export?.let { writing ->
        var password by remember { mutableStateOf("") }
        var repeated by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = backup::dismissPassphrase,
            title = { Text(if (writing) "Protect this backup" else "Unlock backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (writing) Text("Use a long, unique passphrase. A forgotten passphrase cannot be recovered.")
                    OutlinedTextField(password, { if (it.length <= 256) password = it },
                        label = { Text("Backup passphrase") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        singleLine = true)
                    if (writing) OutlinedTextField(repeated, { if (it.length <= 256) repeated = it },
                        label = { Text("Repeat passphrase") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = if (writing) password.length >= 12 && password == repeated else password.isNotEmpty(), onClick = {
                    val secret = password.toCharArray()
                    password = ""
                    repeated = ""
                    backup.dismissPassphrase()
                    if (writing) backup.prepareExport(secret) else backup.inspect(secret)
                }) { Text(if (writing) "Create backup" else "Validate file") }
            },
            dismissButton = { TextButton(onClick = backup::dismissPassphrase) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun PrivacyCover(locked: Boolean, lock: AppLock, show: () -> Unit) {
    val busy by lock.busy.collectAsStateWithLifecycle()
    val message by lock.status.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("MoneyMan", style = MaterialTheme.typography.headlineLarge)
                Text(if (locked) "Application locked" else "Financial screens hidden")
                Button(enabled = !busy, onClick = if (locked) lock::unlock else show) {
                    Text(if (locked) "Unlock" else "Show financial screens")
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
