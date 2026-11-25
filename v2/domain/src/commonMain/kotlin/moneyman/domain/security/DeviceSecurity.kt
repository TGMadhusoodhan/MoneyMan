package moneyman.domain.security

/**
 * Platform-backed storage for small secrets such as a wrapped database key.
 * A read returns null only for an absent entry. Storage and authentication errors
 * must propagate so the caller can distinguish them from a missing key.
 */
interface SecureStorage {
    suspend fun read(alias: String): ByteArray?

    suspend fun write(alias: String, secret: ByteArray)

    suspend fun delete(alias: String)
}

enum class BiometricResult {
    AUTHENTICATED,
    CANCELLED,
    UNAVAILABLE,
    FAILED,
}

interface BiometricAuthenticator {
    suspend fun authenticate(): BiometricResult
}
