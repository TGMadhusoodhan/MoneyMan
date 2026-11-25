package moneyman.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

fun openLedger(context: Context): LedgerDatabase = Room.databaseBuilder<LedgerDatabase>(
    context.applicationContext,
    context.getDatabasePath("moneyman-v2.db").absolutePath,
).addMigrations(AUTOMATION_MIGRATION_1_2).setDriver(BundledSQLiteDriver()).build()
