package moneyman.data.security

import androidx.room.deferredTransaction
import androidx.room.useReaderConnection
import androidx.sqlite.SQLiteStatement
import moneyman.data.LedgerDatabase

data class SnapshotTable(val name: String, val columns: List<String>, val rows: List<List<String?>>)

internal data class SnapshotSpec(val name: String, val fields: String) {
    val columns = fields.split(',').map { it.removeSuffix("#") }
    val integerColumns = fields.split(',').map { it.endsWith('#') }
}

// Dependency order allows the same representation to be checked by inserting into a fresh schema.
internal val snapshotSpecs = listOf(
    SnapshotSpec("accounts", "id,name,kind"),
    SnapshotSpec("categories", "id,name,type"),
    SnapshotSpec("spaces", "id,name,description,icon,startDay#,endDay#,totalBudget#,mode,status"),
    SnapshotSpec("space_items", "id,spaceId,title,estimated#,completed#"),
    SnapshotSpec("ledger", "id,type,amount#,account,day#,destination,category,space,item,title,description,createdAt#,modifiedAt#"),
    SnapshotSpec("budgets", "period,startDay#,amount#"),
    SnapshotSpec("space_allocations", "spaceId,monthStart#,amount#"),
    SnapshotSpec("settings", "id#,currency,theme,weekStart#,reportingZone"),
    SnapshotSpec("automation_candidates", "id,fingerprint,source,merchant,merchantKey,currency,amount#,type,timestamp#,day#,accountHint,categoryHint,referenceHash,confidence,parser,status,entryId"),
    SnapshotSpec("automation_merchant_rules", "merchantKey,type,category,merchantName"),
    SnapshotSpec("automation_account_mappings", "source,account,maskedSuffix"),
)

suspend fun LedgerDatabase.exportSnapshot(maxRows: Int = 250_000, maxTextBytes: Int = 24 * 1024 * 1024): List<SnapshotTable> =
    useReaderConnection { reader ->
        reader.deferredTransaction {
            var remainingRows = maxRows
            var remainingBytes = maxTextBytes
            snapshotSpecs.map { spec ->
                val columns = spec.columns.joinToString(",")
                usePrepared("SELECT $columns FROM ${spec.name} ORDER BY $columns") { query ->
                    val rows = buildList {
                        while (query.step()) {
                            require(remainingRows-- > 0) { "Backup row limit exceeded" }
                            add(spec.columns.indices.map { index ->
                                if (query.isNull(index)) null else {
                                    val value = if (spec.integerColumns[index]) query.getLong(index).toString() else query.getText(index)
                                    remainingBytes -= value.encodeToByteArray().size
                                    require(remainingBytes >= 0) { "Backup payload limit exceeded" }
                                    value
                                }
                            })
                        }
                    }
                    SnapshotTable(spec.name, spec.columns, rows)
                }
            }
        }
    }

internal fun SQLiteStatement.bindSnapshotRow(spec: SnapshotSpec, row: List<String?>) {
    require(row.size == spec.columns.size)
    row.forEachIndexed { index, value ->
        when {
            value == null -> bindNull(index + 1)
            spec.integerColumns[index] -> bindLong(index + 1, requireNotNull(value.toLongOrNull()))
            else -> bindText(index + 1, value)
        }
    }
}
