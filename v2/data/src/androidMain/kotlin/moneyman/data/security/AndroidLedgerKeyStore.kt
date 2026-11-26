package moneyman.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LedgerKeyFailure {
    MISSING_WRAPPED_KEY,
    MISSING_DEVICE_KEY,
    INVALIDATED_DEVICE_KEY,
    DAMAGED_WRAPPED_KEY,
    EXISTING_KEY_OR_LEDGER,
    DEVICE_STORAGE_UNAVAILABLE,
}

class LedgerKeyException(val reason: LedgerKeyFailure) : IllegalStateException(reason.name)

/**
 * Prepares a device-bound key for a future verified encrypted ledger.
 *
 * The caller owns any returned bytes and must wipe them when the last consumer releases them.
 * A lazily opening database factory may need the key until close.
 * Call on a background thread. A failed setup requires explicit recovery.
 */
class AndroidLedgerKeyStore internal constructor(private val directory: File, private val keyAlias: String) {
    constructor(context: Context) : this(
        File(context.applicationContext.noBackupFilesDir, "ledger-key-v1"),
        KEY_ALIAS,
    )
    private val metadata = AtomicFile(File(directory, "wrapped-key"))
    private val lockFile = File(directory, "operation.lock")

    fun openExisting(): ByteArray = guarded {
        val record = readRecord()
        val key = keystore().getKey(keyAlias, null) as? SecretKey
            ?: fail(LedgerKeyFailure.MISSING_DEVICE_KEY)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, record, HEADER.size, NONCE_BYTES))
        cipher.updateAAD(HEADER)
        val clear = try {
            cipher.doFinal(record, HEADER.size + NONCE_BYTES, KEY_BYTES + TAG_BITS / 8)
        } catch (_: javax.crypto.AEADBadTagException) {
            fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
        }
        if (clear.size != KEY_BYTES) {
            clear.fill(0)
            fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
        }
        clear
    }

    /**
     * Only called before any encrypted ledger or staging file exists.
     * Pass every alternative ledger path that may contain encrypted data.
     */
    fun initializeNew(encryptedLedgerPaths: List<File>): ByteArray = guarded {
        require(encryptedLedgerPaths.isNotEmpty())
        val store = keystore()
        if (store.containsAlias(keyAlias) || metadataFiles().any(File::exists) ||
            encryptedLedgerPaths.any { path -> ledgerFiles(path).any(File::exists) }
        ) {
            fail(LedgerKeyFailure.EXISTING_KEY_OR_LEDGER)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        val wrapper = generator.generateKey()
        val clear = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        var returned = false
        try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, wrapper)
            check(cipher.iv.size == NONCE_BYTES)
            cipher.updateAAD(HEADER)
            val record = HEADER + cipher.iv + cipher.doFinal(clear)
            val stream = metadata.startWrite()
            try {
                stream.write(record)
                stream.fd.sync()
                metadata.finishWrite(stream)
            } catch (failure: Exception) {
                metadata.failWrite(stream)
                throw failure
            }
            check(readRecord().contentEquals(record))
            returned = true
            clear
        } finally {
            if (!returned) clear.fill(0)
        }
    }

    private fun readRecord(): ByteArray {
        if (metadataFiles().none(File::exists)) fail(LedgerKeyFailure.MISSING_WRAPPED_KEY)
        val expectedBytes = HEADER.size + NONCE_BYTES + KEY_BYTES + TAG_BITS / 8
        val record = ByteArray(expectedBytes)
        val input = try {
            metadata.openRead()
        } catch (_: FileNotFoundException) {
            fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
        }
        input.use { stream ->
            var offset = 0
            while (offset < record.size) {
                val read = stream.read(record, offset, record.size - offset)
                if (read <= 0) fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
                offset += read
            }
            if (stream.read() != -1) fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
        }
        if (!HEADER.indices.all { record[it] == HEADER[it] }) fail(LedgerKeyFailure.DAMAGED_WRAPPED_KEY)
        return record
    }

    private fun metadataFiles(): List<File> = listOf(
        metadata.baseFile,
        File(directory, "wrapped-key.new"),
        File(directory, "wrapped-key.bak"),
    )

    private fun ledgerFiles(path: File): List<File> =
        listOf(path, File("${path.path}-wal"), File("${path.path}-shm"), File("${path.path}-journal"))

    private fun keystore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun <T> guarded(block: () -> T): T = synchronized(processLock) {
        try {
            if (!directory.isDirectory) directory.mkdirs()
            check(directory.isDirectory)
            RandomAccessFile(lockFile, "rw").use { file ->
                file.channel.lock().use { block() }
            }
        } catch (failure: LedgerKeyException) {
            throw failure
        } catch (failure: Exception) {
            val invalidated = generateSequence<Throwable>(failure) { it.cause }.take(8)
                .any { it is KeyPermanentlyInvalidatedException }
            fail(if (invalidated) LedgerKeyFailure.INVALIDATED_DEVICE_KEY else LedgerKeyFailure.DEVICE_STORAGE_UNAVAILABLE)
        }
    }

    private fun fail(reason: LedgerKeyFailure): Nothing = throw LedgerKeyException(reason)

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "moneyman-ledger-wrapper-v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        val HEADER = "MoneyMan:wrapped-ledger-key:1".encodeToByteArray()
        val processLock = Any()
    }
}
