package moneyman.data.security

internal enum class MigrationPhase {
    NOT_STARTED,
    PREPARING,
    COPYING,
    VALIDATING,
    READY_TO_SWITCH,
    SWITCHED,
    VERIFIED,
    RECOVERY_REQUIRED,
}

internal data class LedgerEvidence(val schemaVersion: Int, val logicalDigest: String) {
    init {
        require(schemaVersion > 0 && logicalDigest.length == 64 && logicalDigest.all { it in '0'..'9' || it in 'a'..'f' })
    }
}

internal data class MigrationMarker(val phase: MigrationPhase, val source: LedgerEvidence? = null) {
    init {
        when (phase) {
            MigrationPhase.NOT_STARTED, MigrationPhase.PREPARING -> require(source == null)
            MigrationPhase.RECOVERY_REQUIRED -> Unit
            else -> requireNotNull(source)
        }
    }
}

/**
 * Contract for a disposable migration or restore workspace. A platform implementation
 * must lock across processes and quiesce any other ledger writers before calling [run].
 * The marker is the authoritative selection record. Save it via atomic durable replacement.
 */
internal interface MigrationWorkspace {
    suspend fun <T> exclusive(run: suspend () -> T): T

    /**
     * Return NOT_STARTED only when the workspace is known to be uninitialized. A
     * missing marker alongside target artifacts, or an invalid marker, is an error.
     */
    suspend fun readMarker(): MigrationMarker
    suspend fun saveMarker(marker: MigrationMarker)

    /** Verify and freeze the original database or the authenticated restore snapshot. */
    suspend fun prepareSource(): LedgerEvidence

    /**
     * Retryable copy into a distinct, operation-private encrypted destination. Verify
     * the source still matches [expected] before copying. Never mutate the source,
     * and never reuse this callback to regenerate a missing key.
     */
    suspend fun copyToStaging(expected: LedgerEvidence)

    /**
     * Close/reopen the destination using its existing key and verify ciphertext and
     * schema, integrity, foreign keys and canonical logical contents. Return false
     * for invalid evidence. Throw on retryable I/O failure or interruption.
     */
    suspend fun verifyStaging(expected: LedgerEvidence): Boolean

    /**
     * Open the selected encrypted destination through the intended production path.
     * Treat missing/corrupt files and keys as failures without creating files.
     */
    suspend fun verifySelected(expected: LedgerEvidence): Boolean
}

/**
 * Advances one durable transition at a time. Normal ledger access remains closed
 * during migration. Only VERIFIED permits opening the encrypted target. A platform
 * opener must still fail closed when the target or key is unavailable after verification.
 *
 * This protocol never deletes the original database or chooses a plaintext fallback.
 */
internal class MigrationProtocol(private val workspace: MigrationWorkspace) {
    suspend fun run(): MigrationPhase = workspace.exclusive {
        var marker = workspace.readMarker()
        while (true) {
            val next = when (marker.phase) {
                MigrationPhase.NOT_STARTED -> MigrationMarker(MigrationPhase.PREPARING)
                MigrationPhase.PREPARING -> MigrationMarker(MigrationPhase.COPYING, workspace.prepareSource())
                MigrationPhase.COPYING -> {
                    workspace.copyToStaging(requireNotNull(marker.source))
                    marker.copy(phase = MigrationPhase.VALIDATING)
                }
                MigrationPhase.VALIDATING -> checked(marker, MigrationPhase.READY_TO_SWITCH, workspace::verifyStaging)
                // A restart may have invalidated the staged file or key since the first verification.
                MigrationPhase.READY_TO_SWITCH -> checked(marker, MigrationPhase.SWITCHED, workspace::verifyStaging)
                MigrationPhase.SWITCHED -> checked(marker, MigrationPhase.VERIFIED, workspace::verifySelected)
                MigrationPhase.VERIFIED, MigrationPhase.RECOVERY_REQUIRED -> break
            }
            workspace.saveMarker(next)
            marker = next
        }
        marker.phase
    }

    private suspend fun checked(
        marker: MigrationMarker,
        onSuccess: MigrationPhase,
        verify: suspend (LedgerEvidence) -> Boolean,
    ): MigrationMarker = marker.copy(
        phase = if (verify(requireNotNull(marker.source))) onSuccess else MigrationPhase.RECOVERY_REQUIRED,
    )
}
