package moneyman.data.security

import android.content.Context
import androidx.room.Room
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import moneyman.data.LedgerDatabase
import moneyman.domain.EntryType

/** Builds a disposable, in-memory copy and checks relational and ledger invariants. */
suspend fun verifyBackup(context: Context, tables: List<SnapshotTable>) {
    require(tables.map { it.name } == snapshotSpecs.map { it.name })
    val scratch = Room.inMemoryDatabaseBuilder<LedgerDatabase>(context.applicationContext)
        .setDriver(BundledSQLiteDriver())
        .build()
    try {
        scratch.useWriterConnection { writer ->
            writer.immediateTransaction {
                usePrepared("PRAGMA foreign_keys") { query ->
                    check(query.step() && query.getLong(0) == 1L)
                }
                for ((spec, table) in snapshotSpecs.zip(tables)) {
                    require(table.columns == spec.columns)
                    val placeholders = spec.columns.joinToString(",") { "?" }
                    usePrepared("INSERT INTO ${spec.name} (${spec.columns.joinToString(",")}) VALUES ($placeholders)") { insert ->
                        for (row in table.rows) {
                            insert.bindSnapshotRow(spec, row)
                            insert.step()
                            insert.reset()
                        }
                    }
                }
                usePrepared("PRAGMA foreign_key_check") { require(!it.step()) { "Invalid backup relationships" } }
                usePrepared("PRAGMA integrity_check") { require(it.step() && it.getText(0) == "ok" && !it.step()) }
                val invalidRows = listOf(
                    "SELECT 1 FROM budgets WHERE amount < 0 OR period NOT IN ('MONTH','WEEK')",
                    "SELECT 1 FROM spaces WHERE totalBudget < 0 OR mode NOT IN ('ADDITIONAL','ALLOCATED') OR status NOT IN ('ACTIVE','COMPLETED','ARCHIVED') OR startDay > endDay",
                    "SELECT 1 FROM space_items WHERE completed NOT IN (0,1) OR estimated < 0",
                    "SELECT 1 FROM space_allocations WHERE amount < 0",
                    "SELECT 1 FROM space_allocations JOIN spaces ON spaceId=spaces.id GROUP BY spaceId HAVING SUM(amount) > MAX(totalBudget)",
                    """SELECT 1 FROM space_allocations a JOIN spaces s ON s.id=a.spaceId
                        LEFT JOIN budgets b ON b.period='MONTH' AND b.startDay=a.monthStart
                        WHERE s.mode='ALLOCATED' GROUP BY a.monthStart HAVING SUM(a.amount)>COALESCE(MAX(b.amount),0)""",
                    """SELECT 1 FROM ledger l JOIN categories c ON l.category=c.id WHERE l.type!=c.type""",
                    """SELECT 1 FROM ledger l JOIN space_items i ON l.item=i.id
                        WHERE l.space IS NULL OR l.space!=i.spaceId OR l.type!='EXPENSE' OR i.estimated IS NULL""",
                    "SELECT 1 FROM ledger WHERE type='OPENING' GROUP BY account HAVING COUNT(*)>1",
                    "SELECT 1 FROM settings WHERE id!=0 OR weekStart NOT BETWEEN 1 AND 7",
                    """SELECT 1 FROM automation_candidates WHERE status NOT IN ('NEEDS_REVIEW','POSSIBLE_DUPLICATE','CONFIRMED','LINKED','REJECTED','EXPIRED')
                        OR (status IN ('NEEDS_REVIEW','POSSIBLE_DUPLICATE','REJECTED','EXPIRED') AND entryId IS NOT NULL)""",
                )
                for (query in invalidRows) usePrepared(query) { require(!it.step()) { "Invalid financial backup" } }
                usePrepared("SELECT currency, reportingZone FROM settings") { query ->
                    if (query.step()) {
                        java.util.Currency.getInstance(query.getText(0))
                        java.time.ZoneId.of(query.getText(1))
                    }
                }
                usePrepared("SELECT id,type,amount,account,day,destination,category,space FROM ledger") { query ->
                    var income = 0L
                    var expenses = 0L
                    val balances = mutableMapOf<String, Long>()
                    while (query.step()) {
                        fun text(index: Int) = if (query.isNull(index)) null else query.getText(index)
                        val entry = moneyman.domain.Entry(
                            query.getText(0), EntryType.valueOf(query.getText(1)), query.getLong(2), query.getText(3),
                            Math.toIntExact(query.getLong(4)), text(5), text(6), text(7),
                        )
                        val amount = if (entry.type == EntryType.EXPENSE || entry.type == EntryType.TRANSFER) -entry.amount else entry.amount
                        balances[entry.account] = Math.addExact(balances[entry.account] ?: 0, amount)
                        entry.destination?.let { balances[it] = Math.addExact(balances[it] ?: 0, entry.amount) }
                        if (entry.type == EntryType.INCOME) income = Math.addExact(income, entry.amount)
                        if (entry.type == EntryType.EXPENSE) expenses = Math.addExact(expenses, entry.amount)
                    }
                }
            }
        }
    } finally {
        scratch.close()
    }
}
