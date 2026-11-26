package moneyman.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import moneyman.domain.Entry
import moneyman.domain.EntryType

@Entity(tableName = "accounts", indices = [Index("name", unique = true)])
data class AccountRow(@PrimaryKey val id: String, val name: String, val kind: String)

@Entity(tableName = "categories", indices = [Index(value = ["name", "type"], unique = true)])
data class CategoryRow(@PrimaryKey val id: String, val name: String, val type: String)

@Entity(tableName = "spaces")
data class SpaceRow(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val icon: String,
    val startDay: Int?,
    val endDay: Int?,
    val totalBudget: Long,
    val mode: String,
    val status: String,
)

@Entity(
    tableName = "space_items",
    foreignKeys = [ForeignKey(entity = SpaceRow::class, parentColumns = ["id"], childColumns = ["spaceId"])],
    indices = [Index("spaceId"), Index(value = ["spaceId", "id"], unique = true)],
)
data class SpaceItemRow(
    @PrimaryKey val id: String,
    val spaceId: String,
    val title: String,
    val estimated: Long?,
    val completed: Boolean,
)

@Entity(
    tableName = "ledger",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account"]),
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["destination"]),
        ForeignKey(entity = CategoryRow::class, parentColumns = ["id"], childColumns = ["category"]),
        ForeignKey(entity = SpaceRow::class, parentColumns = ["id"], childColumns = ["space"]),
        ForeignKey(entity = SpaceItemRow::class, parentColumns = ["spaceId", "id"], childColumns = ["space", "item"]),
    ],
    indices = [
        Index("account"), Index("destination"), Index("category"), Index(value = ["space", "item"]),
        Index(value = ["item"], unique = true), Index("day"), Index(value = ["amount", "type", "day"]),
    ],
)
data class EntryRow(
    @PrimaryKey val id: String,
    val type: String,
    val amount: Long,
    val account: String,
    val day: Int,
    val destination: String?,
    val category: String?,
    val space: String?,
    val item: String?,
    val title: String,
    val description: String?,
    val createdAt: Long,
    val modifiedAt: Long,
) {
    fun toDomain() = Entry(id, EntryType.valueOf(type), amount, account, day, destination, category, space)
}

@Entity(tableName = "budgets", primaryKeys = ["period", "startDay"])
data class BudgetRow(val period: String, val startDay: Int, val amount: Long)

@Entity(
    tableName = "space_allocations",
    primaryKeys = ["spaceId", "monthStart"],
    foreignKeys = [ForeignKey(entity = SpaceRow::class, parentColumns = ["id"], childColumns = ["spaceId"])],
    indices = [Index("monthStart")],
)
data class AllocationRow(val spaceId: String, val monthStart: Int, val amount: Long)

@Entity(tableName = "settings")
data class SettingsRow(
    @PrimaryKey val id: Int = 0,
    val currency: String = "USD",
    val theme: String = "SYSTEM",
    val weekStart: Int = 1,
    val reportingZone: String = "UTC",
)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM accounts ORDER BY name") fun accounts(): Flow<List<AccountRow>>
    @Query("SELECT * FROM categories ORDER BY name") fun categories(): Flow<List<CategoryRow>>
    @Query("SELECT * FROM ledger ORDER BY day DESC, createdAt DESC, id") fun entries(): Flow<List<EntryRow>>
    @Query("SELECT * FROM spaces ORDER BY name") fun spaces(): Flow<List<SpaceRow>>
    @Query("SELECT * FROM space_items ORDER BY title") fun items(): Flow<List<SpaceItemRow>>
    @Query("SELECT * FROM budgets") fun budgets(): Flow<List<BudgetRow>>
    @Query("SELECT * FROM space_allocations") fun allocations(): Flow<List<AllocationRow>>
    @Query("SELECT * FROM settings WHERE id = 0") fun settings(): Flow<SettingsRow?>
    @Query("SELECT * FROM settings WHERE id = 0") suspend fun currentSettings(): SettingsRow?
    @Query("SELECT EXISTS(SELECT 1 FROM ledger)") suspend fun hasEntries(): Boolean
    @Query("SELECT * FROM ledger WHERE id = :id") suspend fun entry(id: String): EntryRow?
    @Query("SELECT * FROM ledger WHERE item = :id") suspend fun linkedEntry(id: String): EntryRow?
    @Query("SELECT * FROM space_items WHERE id = :id") suspend fun item(id: String): SpaceItemRow?
    @Query("SELECT * FROM categories WHERE id = :id") suspend fun category(id: String): CategoryRow?
    @Query("SELECT * FROM ledger WHERE account = :account AND type = 'OPENING'") suspend fun opening(account: String): EntryRow?
    @Query("SELECT COUNT(*) FROM budgets") suspend fun budgetCount(): Int
    @Query("SELECT * FROM spaces WHERE id = :id") suspend fun space(id: String): SpaceRow?
    @Query("SELECT * FROM space_allocations WHERE spaceId = :id") suspend fun spaceAllocations(id: String): List<AllocationRow>
    @Query("SELECT * FROM space_allocations WHERE monthStart = :day") suspend fun monthAllocations(day: Int): List<AllocationRow>
    @Query("SELECT * FROM budgets WHERE period = 'MONTH' AND startDay = :day") suspend fun monthBudget(day: Int): BudgetRow?
    @Query("SELECT COUNT(*) FROM spaces") suspend fun spaceCount(): Int

    @Upsert suspend fun saveAccount(row: AccountRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategories(rows: List<CategoryRow>)
    @Upsert suspend fun saveCategory(row: CategoryRow)
    @Upsert suspend fun saveEntry(row: EntryRow)
    @Upsert suspend fun saveSpace(row: SpaceRow)
    @Upsert suspend fun saveItem(row: SpaceItemRow)
    @Upsert suspend fun saveBudget(row: BudgetRow)
    @Upsert suspend fun saveAllocation(row: AllocationRow)
    @Upsert suspend fun saveSettings(row: SettingsRow)
    @Query("DELETE FROM ledger WHERE id = :id") suspend fun deleteEntry(id: String)

    @Query("SELECT * FROM automation_candidates WHERE status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE') ORDER BY timestamp DESC")
    fun candidates(): Flow<List<CandidateRow>>
    @Query("SELECT * FROM automation_candidates WHERE id = :id")
    suspend fun candidate(id: String): CandidateRow?
    @Query("SELECT * FROM automation_candidates WHERE fingerprint = :fingerprint")
    suspend fun candidateByFingerprint(fingerprint: String): CandidateRow?
    @Query("""
        SELECT * FROM automation_candidates WHERE id != :id AND currency = :currency AND amount = :amount
        AND type = :type AND merchantKey = :merchantKey AND timestamp BETWEEN :from AND :to
        AND source != 'statement:csv'
        AND status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE', 'CONFIRMED', 'LINKED')
        ORDER BY timestamp DESC
    """)
    suspend fun candidatesMatching(id: String, currency: String, amount: Long, type: String,
                                   merchantKey: String, from: Long, to: Long): List<CandidateRow>

    @Query("""
        SELECT * FROM automation_candidates WHERE id != :id AND currency = :currency AND amount = :amount
        AND type = :type AND merchantKey = :merchantKey AND day BETWEEN :firstDay AND :lastDay
        AND (:fromStatement OR source = 'statement:csv')
        AND status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE', 'CONFIRMED', 'LINKED')
        ORDER BY day DESC, id
    """)
    suspend fun statementDateMatches(id: String, currency: String, amount: Long, type: String,
                                     merchantKey: String, firstDay: Int, lastDay: Int,
                                     fromStatement: Boolean): List<CandidateRow>

    @Query("""
        SELECT * FROM automation_candidates WHERE id != :id AND source = 'statement:csv'
        AND currency = :currency AND accountHint = :account AND referenceHash = :reference
        AND status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE', 'CONFIRMED', 'LINKED')
        ORDER BY day DESC, id LIMIT 100
    """)
    suspend fun statementReferenceMatches(id: String, currency: String, account: String, reference: String): List<CandidateRow>

    @Query("""
        SELECT parser AS batch, COUNT(*) AS stagedCount,
            SUM(CASE WHEN status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE') THEN 1 ELSE 0 END) AS pendingCount,
            SUM(CASE WHEN status IN ('CONFIRMED', 'LINKED') THEN 1 ELSE 0 END) AS confirmedCount,
            SUM(CASE WHEN status IN ('REJECTED', 'EXPIRED') THEN 1 ELSE 0 END) AS closedCount,
            MIN(day) AS firstDay, MAX(day) AS lastDay
        FROM automation_candidates WHERE source = 'statement:csv'
        GROUP BY parser ORDER BY MAX(timestamp) DESC, parser DESC LIMIT 20
    """)
    fun statementHistory(): Flow<List<StatementImportSummary>>

    @Query("""
        SELECT * FROM ledger WHERE amount = :amount AND type = :type AND day BETWEEN :firstDay AND :lastDay
        ORDER BY day DESC, createdAt DESC
    """)
    suspend fun entriesMatching(amount: Long, type: String, firstDay: Int, lastDay: Int): List<EntryRow>
    @Query("""
        SELECT ledger.* FROM ledger JOIN automation_candidates ON ledger.id = automation_candidates.entryId
        WHERE automation_candidates.merchantKey = :merchantKey AND ledger.type = :type
        AND automation_candidates.status = 'CONFIRMED'
        ORDER BY ledger.createdAt DESC LIMIT 30
    """)
    suspend fun approvedHistory(merchantKey: String, type: String): List<EntryRow>
    @Insert suspend fun insertCandidate(row: CandidateRow)
    @Update suspend fun updateCandidate(row: CandidateRow)
    @Query("""
        UPDATE automation_candidates SET status = 'EXPIRED', merchant = '', merchantKey = '', referenceHash = NULL,
        accountHint = NULL, categoryHint = NULL, amount = 0
        WHERE status IN ('NEEDS_REVIEW', 'POSSIBLE_DUPLICATE') AND timestamp < :cutoff
    """)
    suspend fun expireCandidates(cutoff: Long)

    @Query("SELECT * FROM automation_merchant_rules ORDER BY merchantKey, type")
    fun merchantRules(): Flow<List<MerchantRuleRow>>
    @Upsert suspend fun saveMerchantRule(row: MerchantRuleRow)
    @Query("DELETE FROM automation_merchant_rules WHERE merchantKey = :merchantKey AND type = :type")
    suspend fun deleteMerchantRule(merchantKey: String, type: String)

    @Query("SELECT * FROM automation_account_mappings ORDER BY source, account, maskedSuffix")
    fun accountMappings(): Flow<List<AccountMappingRow>>
    @Upsert suspend fun saveAccountMapping(row: AccountMappingRow)
    @Query("DELETE FROM automation_account_mappings WHERE source = :source AND account = :account AND maskedSuffix = :maskedSuffix")
    suspend fun deleteAccountMapping(source: String, account: String, maskedSuffix: String)

}

@Database(
    entities = [AccountRow::class, CategoryRow::class, EntryRow::class, SpaceRow::class,
        SpaceItemRow::class, BudgetRow::class, AllocationRow::class, SettingsRow::class,
        CandidateRow::class, MerchantRuleRow::class, AccountMappingRow::class],
    version = 2,
    exportSchema = true,
)
@ConstructedBy(LedgerDatabaseConstructor::class)
abstract class LedgerDatabase : RoomDatabase() {
    internal abstract fun dao(): LedgerDao
}

@Suppress("KotlinNoActualForExpect")
expect object LedgerDatabaseConstructor : RoomDatabaseConstructor<LedgerDatabase> {
    override fun initialize(): LedgerDatabase
}
