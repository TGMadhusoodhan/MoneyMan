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
        Index(value = ["item"], unique = true), Index("day"),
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
}

@Database(
    entities = [AccountRow::class, CategoryRow::class, EntryRow::class, SpaceRow::class,
        SpaceItemRow::class, BudgetRow::class, AllocationRow::class, SettingsRow::class],
    version = 1,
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
