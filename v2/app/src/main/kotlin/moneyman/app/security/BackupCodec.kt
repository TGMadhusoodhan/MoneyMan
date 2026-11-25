package moneyman.app.security

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Version 1 portable envelope. All multibyte integers are big-endian.
 * Header: 8-byte magic, version, cipher ID, KDF ID, rounds, payload size, salt, and nonce.
 * The header is authenticated as AAD. The ciphertext includes the 16-byte GCM tag.
 * Callers own and should clear the supplied passphrase and plaintext arrays.
 */
internal object BackupCodec {
    private val magic = "MMBACKUP".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()
    private const val VERSION: Byte = 1
    private const val AES_GCM: Byte = 1
    private const val PBKDF2_SHA256: Byte = 1
    private const val ITERATIONS = 600_000
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val HEADER_BYTES = 8 + 3 + 4 + 4 + SALT_BYTES + NONCE_BYTES
    private const val MAX_PASSPHRASE_CHARS = 1024
    const val MAX_PAYLOAD_BYTES = 32 * 1024 * 1024
    const val MAX_BACKUP_BYTES = HEADER_BYTES + MAX_PAYLOAD_BYTES + TAG_BYTES

    fun encrypt(payload: ByteArray, passphrase: CharArray): ByteArray {
        require(payload.size in 1..MAX_PAYLOAD_BYTES) { "Backup payload size is invalid." }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val backup = ByteArray(HEADER_BYTES + payload.size + TAG_BYTES)
        ByteBuffer.wrap(backup)
            .put(magic).put(VERSION).put(AES_GCM).put(PBKDF2_SHA256)
            .putInt(ITERATIONS).putInt(payload.size).put(salt).put(nonce)
        val cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, nonce)
        cipher.updateAAD(backup, 0, HEADER_BYTES)
        check(cipher.doFinal(payload, 0, payload.size, backup, HEADER_BYTES) == payload.size + TAG_BYTES)
        return backup
    }

    fun decrypt(backup: ByteArray, passphrase: CharArray): ByteArray {
        require(backup.size in HEADER_BYTES + TAG_BYTES + 1..MAX_BACKUP_BYTES) { "Backup size is invalid." }
        val fields = ByteBuffer.wrap(backup)
        val marker = ByteArray(magic.size).also { fields.get(it) }
        require(marker.contentEquals(magic)) { "Unrecognized backup format." }
        require(fields.get() == VERSION) { "Unsupported backup version." }
        require(fields.get() == AES_GCM && fields.get() == PBKDF2_SHA256) { "Unsupported backup algorithms." }
        require(fields.int == ITERATIONS) { "Unsupported backup key parameters." }
        val payloadSize = fields.int
        require(payloadSize == backup.size - HEADER_BYTES - TAG_BYTES) { "Backup length does not match its header." }
        val salt = ByteArray(SALT_BYTES).also { fields.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { fields.get(it) }
        val cipher = cipher(Cipher.DECRYPT_MODE, passphrase, salt, nonce)
        cipher.updateAAD(backup, 0, HEADER_BYTES)
        // No plaintext is returned until the provider has verified the entire tag.
        return try {
            cipher.doFinal(backup, HEADER_BYTES, payloadSize + TAG_BYTES)
        } catch (_: AEADBadTagException) {
            throw IllegalArgumentException("Incorrect passphrase or damaged backup.")
        }
    }

    private fun cipher(mode: Int, passphrase: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        require(passphrase.size in 1..MAX_PASSPHRASE_CHARS) { "Backup passphrase length is invalid." }
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            }
        } finally {
            key.fill(0)
        }
    }
}
