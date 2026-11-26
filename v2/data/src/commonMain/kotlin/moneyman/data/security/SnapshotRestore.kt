package moneyman.data.security

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import moneyman.data.LedgerDatabase
import moneyman.domain.EntryType

/**
 * Copies a previously authenticated logical snapshot into a caller-owned, empty staging database.
 * No file replacement or active database selection is performed here.
 * Failed checks roll back the entire copy.
 */
internal suspend fun LedgerDatabase.restoreSnapshotIntoEmpty(
    tables: List<SnapshotTable>,
    validateSettings: (currency: String, reportingZone: String) -> Unit,
) {
    require(tables.map { it.name } == snapshotSpecs.map { it.name }) { "Unsupported backup table set" }
    var remainingRows = 250_000
    var remainingBytes = 24 * 1024 * 1024
    for ((spec, table) in snapshotSpecs.zip(tables)) {
        require(table.columns == spec.columns) { "Unsupported backup columns" }
        require(table.rows.size <= remainingRows) { "Backup row limit exceeded" }
        remainingRows -= table.rows.size
        for (row in table.rows) {
            require(row.size == spec.columns.size) { "Invalid backup row shape" }
            for (cell in row) {
                if (cell == null) continue
                require(cell.length <= remainingBytes) { "Backup payload limit exceeded" }
                remainingBytes -= cell.encodeToByteArray().size
                require(remainingBytes >= 0) { "Backup payload limit exceeded" }
            }
        }
    }
    useWriterConnection { writer ->
        writer.immediateTransaction {
            usePrepared("PRAGMA foreign_keys") { query ->
                check(query.step() && query.getLong(0) == 1L)
            }
            usePrepared("PRAGMA user_version") { query ->
                require(query.step() && query.getLong(0) == 2L) { "Unsupported staging schema version" }
            }
            usePrepared("SELECT name FROM sqlite_schema WHERE type='table'") { query ->
                val names = buildSet {
                    while (query.step()) {
                        val name = query.getText(0)
                        if (!name.startsWith("sqlite_") && name != "room_master_table" && name != "android_metadata") add(name)
                    }
                }
                require(names == snapshotSpecs.map { it.name }.toSet()) { "Unsupported staging tables" }
            }
            // Check all tables before the first write, even if an individual source table is empty.
            for (spec in snapshotSpecs) {
                usePrepared("PRAGMA table_info(${spec.name})") { query ->
                    val columns = buildList { while (query.step()) add(query.getText(1)) }
                    require(columns == spec.columns) { "Unsupported staging columns" }
                }
                usePrepared("SELECT 1 FROM ${spec.name} LIMIT 1") { query ->
                    require(!query.step()) { "Backup destination must be empty" }
                }
            }
            for ((spec, table) in snapshotSpecs.zip(tables)) {
                val placeholders = spec.columns.joinToString(",") { "?" }
                usePrepared("INSERT INTO ${spec.name} (${spec.columns.joinToString(",")}) VALUES ($placeholders)") { insert ->
                    for (row in table.rows) {
                        insert.bindSnapshotRow(spec, row)
                        insert.step()
                        insert.reset()
                    }
                }
            }
            for ((spec, table) in snapshotSpecs.zip(tables)) {
                usePrepared("SELECT COUNT(*) FROM ${spec.name}") { query ->
                    check(query.step() && query.getLong(0) == table.rows.size.toLong()) { "Backup copy count differs" }
                }
            }
            usePrepared("PRAGMA foreign_key_check") { require(!it.step()) { "Invalid backup relationships" } }
            usePrepared("PRAGMA integrity_check") { require(it.step() && it.getText(0) == "ok" && !it.step()) }
            val invalidRows = listOf(
                "SELECT 1 FROM accounts WHERE TRIM(id)='' OR TRIM(name)='' OR kind NOT IN ('CASH','CHECKING','SAVINGS','CREDIT_CARD')",
                "SELECT 1 FROM categories WHERE TRIM(id)='' OR TRIM(name)='' OR type NOT IN ('INCOME','EXPENSE')",
                "SELECT 1 FROM ledger WHERE TRIM(title)='' OR modifiedAt<createdAt",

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
                "SELECT 1 FROM settings WHERE id!=0 OR weekStart NOT BETWEEN 1 AND 7 OR theme NOT IN ('SYSTEM','LIGHT','DARK')",
                """SELECT 1 FROM space_allocations a JOIN spaces s ON s.id=a.spaceId
                    LEFT JOIN budgets b ON b.period='MONTH' AND b.startDay=a.monthStart
                    WHERE s.mode='ADDITIONAL' GROUP BY a.monthStart
                    HAVING SUM(a.amount)>9223372036854775807-COALESCE(MAX(b.amount),0)""",
                """SELECT 1 FROM automation_merchant_rules r JOIN categories c ON r.category=c.id
                    WHERE r.type!=c.type OR TRIM(r.merchantKey)=''""",
                """SELECT 1 FROM automation_candidates WHERE status NOT IN ('NEEDS_REVIEW','POSSIBLE_DUPLICATE','CONFIRMED','LINKED','REJECTED','EXPIRED')
                    OR (status IN ('NEEDS_REVIEW','POSSIBLE_DUPLICATE','REJECTED','EXPIRED') AND entryId IS NOT NULL)
                    OR type NOT IN ('INCOME','EXPENSE') OR currency NOT GLOB '[A-Z][A-Z][A-Z]'
                    OR length(fingerprint)!=64 OR fingerprint GLOB '*[^a-f0-9]*'
                    OR (status IN ('NEEDS_REVIEW','POSSIBLE_DUPLICATE','CONFIRMED','LINKED') AND amount <= 0)""",
            )
            for (query in invalidRows) usePrepared(query) { require(!it.step()) { "Invalid financial backup" } }
            usePrepared("SELECT currency, reportingZone FROM settings") { query ->
                if (query.step()) {
                    validateSettings(query.getText(0), query.getText(1))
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
                        query.getLong(4).also { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) }.toInt(), text(5), text(6), text(7),
                    )
                    val amount = if (entry.type == EntryType.EXPENSE || entry.type == EntryType.TRANSFER) -entry.amount else entry.amount
                    balances[entry.account] = addExact(balances[entry.account] ?: 0, amount)
                    entry.destination?.let { balances[it] = addExact(balances[it] ?: 0, entry.amount) }
                    if (entry.type == EntryType.INCOME) income = addExact(income, entry.amount)
                    if (entry.type == EntryType.EXPENSE) expenses = addExact(expenses, entry.amount)
                }
            }
        }
    }
}

private fun addExact(left: Long, right: Long): Long {
    val sum = left + right
    require(((left xor sum) and (right xor sum)) >= 0) { "Backup financial totals exceed the supported range" }
    return sum
}
