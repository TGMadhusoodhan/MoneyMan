package moneyman.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "automation_candidates",
    foreignKeys = [ForeignKey(
        entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"],
        onDelete = ForeignKey.SET_NULL,
    )],
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index("entryId"),
        Index(value = ["status", "timestamp"]),
        Index(value = ["currency", "amount", "type", "merchantKey", "timestamp"]),
    ],
)
data class CandidateRow(
    @PrimaryKey val id: String,
    val fingerprint: String,
    val source: String,
    val merchant: String,
    val merchantKey: String,
    val currency: String,
    val amount: Long,
    val type: String,
    val timestamp: Long,
    val day: Int,
    val accountHint: String? = null,
    val categoryHint: String? = null,
    val referenceHash: String? = null,
    val confidence: String,
    val parser: String,
    val status: String = "NEEDS_REVIEW",
    val entryId: String? = null,
)

data class CandidateApproval(
    val title: String,
    val account: String,
    val category: String? = null,
    val space: String? = null,
    val item: String? = null,
    val resolveDuplicate: Boolean = false,
    val rememberRule: Boolean = false,
    val reviewedPendingMatches: Boolean = false,
)

data class DuplicateMatches(val candidateIds: List<String>, val entries: List<EntryRow>, val referenceConflict: Boolean = false)

const val STATEMENT_SOURCE = "statement:csv"

data class StatementImportSummary(
    val batch: String,
    val stagedCount: Int,
    val pendingCount: Int,
    val confirmedCount: Int,
    val closedCount: Int,
    val firstDay: Int,
    val lastDay: Int,
)

@Entity(
    tableName = "automation_merchant_rules",
    primaryKeys = ["merchantKey", "type"],
    foreignKeys = [ForeignKey(
        entity = CategoryRow::class, parentColumns = ["id"], childColumns = ["category"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("category")],
)
data class MerchantRuleRow(
    val merchantKey: String,
    val type: String,
    val category: String,
    val merchantName: String? = null,
)

@Entity(
    tableName = "automation_account_mappings",
    primaryKeys = ["source", "account", "maskedSuffix"],
    foreignKeys = [ForeignKey(
        entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("account")],
)
data class AccountMappingRow(val source: String, val account: String, val maskedSuffix: String = "")
