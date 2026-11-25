package moneyman.data

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

val AUTOMATION_MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS automation_candidates (
                id TEXT NOT NULL PRIMARY KEY, fingerprint TEXT NOT NULL, source TEXT NOT NULL,
                merchant TEXT NOT NULL, merchantKey TEXT NOT NULL, currency TEXT NOT NULL,
                amount INTEGER NOT NULL, type TEXT NOT NULL, timestamp INTEGER NOT NULL, day INTEGER NOT NULL,
                accountHint TEXT, categoryHint TEXT, referenceHash TEXT, confidence TEXT NOT NULL,
                parser TEXT NOT NULL, status TEXT NOT NULL, entryId TEXT,
                FOREIGN KEY(entryId) REFERENCES ledger(id) ON UPDATE NO ACTION ON DELETE SET NULL
            )
        """.trimIndent())
        connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_automation_candidates_fingerprint ON automation_candidates(fingerprint)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_automation_candidates_entryId ON automation_candidates(entryId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_automation_candidates_status_timestamp ON automation_candidates(status,timestamp)")
        connection.execSQL("""
            CREATE INDEX IF NOT EXISTS index_automation_candidates_currency_amount_type_merchantKey_timestamp
            ON automation_candidates(currency,amount,type,merchantKey,timestamp)
        """.trimIndent())
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS automation_merchant_rules (
                merchantKey TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, merchantName TEXT,
                PRIMARY KEY(merchantKey,type),
                FOREIGN KEY(category) REFERENCES categories(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_automation_merchant_rules_category ON automation_merchant_rules(category)")
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS automation_account_mappings (
                source TEXT NOT NULL, account TEXT NOT NULL, maskedSuffix TEXT NOT NULL,
                PRIMARY KEY(source,account,maskedSuffix),
                FOREIGN KEY(account) REFERENCES accounts(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_automation_account_mappings_account ON automation_account_mappings(account)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_amount_type_day ON ledger(amount,type,day)")
    }
}
