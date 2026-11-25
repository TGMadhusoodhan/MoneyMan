package moneyman.app.security

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moneyman.data.LedgerDatabase
import moneyman.data.security.exportSnapshot
import moneyman.data.security.verifyBackup

internal class BackupController(private val activity: ComponentActivity, private val database: () -> LedgerDatabase) {
    private val resolver get() = activity.contentResolver
    private val preferences = activity.getSharedPreferences("backup-status", android.content.Context.MODE_PRIVATE)
    val state = MutableStateFlow(State(lastBackup = preferences.getLong("last", 0L)))
    private var pendingExport: ByteArray? = null
    private var pendingImport: Uri? = null
    private var job: Job? = null

    data class State(
        val busy: Boolean = false,
        val selectedFile: Boolean = false,
        val message: String? = null,
        val preview: String? = null,
        val lastBackup: Long = 0L,
        val passphraseRequest: Boolean? = null,
    )

    private val create = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data = pendingExport
        pendingExport = null
        if (data != null && uri != null) work("Could not save and verify the encrypted backup.") {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { output ->
                        var offset = 0
                        while (offset < data.size) {
                            coroutineContext.ensureActive()
                            val count = minOf(64 * 1024, data.size - offset)
                            output.write(data, offset, count)
                            offset += count
                        }
                    }
                    val written = read(uri)
                    try {
                        check(written.contentEquals(data))
                    } finally {
                        written.fill(0)
                    }
                }
                val now = System.currentTimeMillis()
                preferences.edit().putLong("last", now).apply()
                state.value = state.value.copy(lastBackup = now, message = "Encrypted backup saved and verified.")
            } finally {
                data.fill(0)
            }
        } else data?.fill(0)
    }

    private val open = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImport = uri
        state.value = state.value.copy(selectedFile = uri != null, preview = null, message = null)
    }

    fun requestPassphrase(export: Boolean) {
        state.value = state.value.copy(passphraseRequest = export)
    }

    fun dismissPassphrase() {
        state.value = state.value.copy(passphraseRequest = null)
    }

    fun cancel() { job?.cancel() }

    fun select() = open.launch(arrayOf("application/octet-stream", "*/*"))

    fun prepareExport(secret: CharArray) = work("Could not prepare the encrypted backup.", secret) {
        val sealed = withContext(Dispatchers.Default) {
            val snapshot = database().exportSnapshot()
            val payload = SnapshotFormat.encode(snapshot)
            try {
                BackupCodec.encrypt(payload, secret).also { encrypted ->
                    val reopened = BackupCodec.decrypt(encrypted, secret)
                    try {
                        check(reopened.contentEquals(payload))
                    } finally {
                        reopened.fill(0)
                    }
                }
            } finally {
                payload.fill(0)
            }
        }
        pendingExport?.fill(0)
        pendingExport = sealed
        try {
            create.launch("MoneyMan-backup.moneyman")
        } catch (failure: Exception) {
            sealed.fill(0)
            pendingExport = null
            throw failure
        }
    }

    fun inspect(secret: CharArray) = work("Could not authenticate or validate this backup.", secret) {
        val uri = requireNotNull(pendingImport)
        val preview = withContext(Dispatchers.IO) {
            val encrypted = read(uri)
            try {
                val payload = BackupCodec.decrypt(encrypted, secret)
                try {
                    val snapshot = SnapshotFormat.decode(payload)
                    verifyBackup(activity, snapshot)
                    val counts = snapshot.associate { it.name to it.rows.size }
                    "${counts["accounts"]} accounts · ${counts["ledger"]} transactions · ${counts["spaces"]} Spaces"
                } finally {
                    payload.fill(0)
                }
            } finally {
                encrypted.fill(0)
            }
        }
        state.value = state.value.copy(preview = preview, message = null)
    }

    fun clearPreview() {
        pendingImport = null
        state.value = state.value.copy(preview = null, selectedFile = false, message = null)
    }

    private fun read(uri: Uri): ByteArray = requireNotNull(resolver.openInputStream(uri)).use(::readBounded)

    private fun readBounded(input: InputStream): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val count = input.read(chunk)
            if (count < 0) break
            require(count <= BackupCodec.MAX_BACKUP_BYTES - buffer.size())
            buffer.write(chunk, 0, count)
        }
        return buffer.toByteArray()
    }

    private fun work(error: String, secret: CharArray? = null, action: suspend () -> Unit) {
        if (state.value.busy) {
            secret?.fill('\u0000')
            return
        }
        state.value = state.value.copy(busy = true, message = null)
        job = activity.lifecycleScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                state.value = state.value.copy(message = "Backup operation cancelled.")
                throw cancelled
            } catch (_: Exception) {
                state.value = state.value.copy(message = error)
            } finally {
                secret?.fill('\u0000')
                state.value = state.value.copy(busy = false)
            }
        }
    }
}
