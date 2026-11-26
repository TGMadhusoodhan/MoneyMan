package moneyman.data.security

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import moneyman.data.LedgerDatabase

/** Builds a disposable, in-memory copy and checks relational and ledger invariants. */
suspend fun verifyBackup(context: Context, tables: List<SnapshotTable>) {
    val scratch = Room.inMemoryDatabaseBuilder<LedgerDatabase>(context.applicationContext)
        .setDriver(BundledSQLiteDriver())
        .build()
    try {
        scratch.restoreSnapshotIntoEmpty(tables) { currency, zone ->
            java.util.Currency.getInstance(currency)
            java.time.ZoneId.of(zone)
        }
    } finally {
        scratch.close()
    }
}
