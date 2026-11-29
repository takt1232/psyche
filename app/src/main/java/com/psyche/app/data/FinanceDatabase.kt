package com.psyche.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        LedgerEntryEntity::class,
        GoalEntity::class,
        QuickTransactionEntity::class,
        RecurringPaymentEntity::class,
        DebtTermsEntity::class,
        EntryRevisionEntity::class,
        SettingEntity::class,
        WorkEntryEntity::class,
        WorkPayoutEntity::class,
    ],
    version = 10,
    exportSchema = false,
)
abstract class FinanceDatabase : RoomDatabase() {
    abstract fun financeDao(): FinanceDao

    abstract fun workDao(): WorkDao

    companion object {
        private val feedDefaultAccount = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                db.execSQL(
                    """
                    INSERT INTO accounts
                        (name, type, openingBalanceCents, creditLimitCents, lastFour, sortOrder, archived, isDefault)
                    VALUES
                        ('Cash', 'cash', 0, 0, NULL, 0, 0, 1)
                    """.trimIndent(),
                )
            }
        }

        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN isDefault INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE accounts
                    SET isDefault = 1
                    WHERE id = (
                        SELECT id FROM accounts
                        WHERE type = 'cash' AND archived = 0
                        ORDER BY sortOrder ASC, id ASC
                        LIMIT 1
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO accounts
                        (name, type, openingBalanceCents, creditLimitCents, lastFour, sortOrder, archived, isDefault)
                    SELECT
                        'Cash', 'cash', 0, 0, NULL, 0, 0, 1
                    WHERE NOT EXISTS (
                        SELECT 1 FROM accounts WHERE isDefault = 1
                    )
                    """.trimIndent(),
                )
            }
        }

        private val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quick_transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `label` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `categoryId` INTEGER,
                        `note` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `archived` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    DELETE FROM app_settings
                    WHERE key IN (
                        'notifications_enabled',
                        'show_amount_on_lock_screen',
                        'notification_prompt_seen'
                    )
                    """.trimIndent(),
                )
            }
        }

        private val migration3To4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `monthly_budgets`")
                db.execSQL("DROP TABLE IF EXISTS `category_allocations`")
            }
        }

        private val migration4To5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `debt_terms` (
                        `accountId` INTEGER NOT NULL,
                        `originalPrincipalCents` INTEGER NOT NULL,
                        `annualRateBps` INTEGER NOT NULL,
                        `interestMethod` TEXT NOT NULL,
                        `termMonths` INTEGER NOT NULL,
                        `firstDueAt` INTEGER NOT NULL,
                        `paymentsPerYear` INTEGER NOT NULL,
                        `scheduleStartBalanceCents` INTEGER NOT NULL,
                        `scheduleStartAt` INTEGER NOT NULL,
                        `counterparty` TEXT,
                        PRIMARY KEY(`accountId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "ALTER TABLE ledger_entries ADD COLUMN interestCents INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        private val migration5To6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE debt_terms ADD COLUMN downPaymentCents INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        private val migration6To7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recurring_payments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `categoryId` INTEGER,
                        `note` TEXT NOT NULL,
                        `intervalCount` INTEGER NOT NULL,
                        `intervalUnit` TEXT NOT NULL,
                        `firstDueAt` INTEGER NOT NULL,
                        `nextDueAt` INTEGER NOT NULL,
                        `nextOccurrenceIndex` INTEGER NOT NULL,
                        `lastPaidForDueAt` INTEGER,
                        `lastPaidAt` INTEGER,
                        `sortOrder` INTEGER NOT NULL,
                        `archived` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_payments_accountId` " +
                        "ON `recurring_payments` (`accountId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_payments_categoryId` " +
                        "ON `recurring_payments` (`categoryId`)",
                )
                db.execSQL(
                    "ALTER TABLE ledger_entries ADD COLUMN recurringPaymentId INTEGER",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_entries_recurringPaymentId` " +
                        "ON `ledger_entries` (`recurringPaymentId`)",
                )
            }
        }

        private val migration7To8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE accounts ADD COLUMN openingLocked INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    UPDATE accounts
                    SET openingLocked = 1
                    WHERE EXISTS (
                        SELECT 1 FROM ledger_entries
                        WHERE ledger_entries.accountId = accounts.id
                           OR ledger_entries.transferAccountId = accounts.id
                    )
                    """.trimIndent(),
                )
                db.execSQL("ALTER TABLE ledger_entries ADD COLUMN fromGoalId INTEGER")
                db.execSQL("ALTER TABLE ledger_entries ADD COLUMN recurringDueAt INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_entries_fromGoalId` " +
                        "ON `ledger_entries` (`fromGoalId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `entry_revisions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `entryId` INTEGER NOT NULL,
                        `action` TEXT NOT NULL,
                        `reason` TEXT,
                        `changedAt` INTEGER NOT NULL,
                        `beforeType` TEXT,
                        `beforeAmountCents` INTEGER,
                        `beforeInterestCents` INTEGER,
                        `beforeAccountId` INTEGER,
                        `beforeTransferAccountId` INTEGER,
                        `beforeGoalId` INTEGER,
                        `beforeFromGoalId` INTEGER,
                        `beforeCategoryId` INTEGER,
                        `beforeDescription` TEXT,
                        `beforeOccurredAt` INTEGER,
                        `afterType` TEXT,
                        `afterAmountCents` INTEGER,
                        `afterInterestCents` INTEGER,
                        `afterAccountId` INTEGER,
                        `afterTransferAccountId` INTEGER,
                        `afterGoalId` INTEGER,
                        `afterFromGoalId` INTEGER,
                        `afterCategoryId` INTEGER,
                        `afterDescription` TEXT,
                        `afterOccurredAt` INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_entry_revisions_entryId` " +
                        "ON `entry_revisions` (`entryId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_entry_revisions_changedAt` " +
                        "ON `entry_revisions` (`changedAt`)",
                )
            }
        }

        private val migration8To9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `work_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `client` TEXT NOT NULL,
                        `task` TEXT NOT NULL,
                        `startAt` INTEGER NOT NULL,
                        `endAt` INTEGER NOT NULL,
                        `dayRateCents` INTEGER NOT NULL,
                        `dayMinutes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `payoutId` INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_work_entries_startAt` " +
                        "ON `work_entries` (`startAt`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_work_entries_payoutId` " +
                        "ON `work_entries` (`payoutId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `work_payouts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `paidAt` INTEGER NOT NULL,
                        `totalCents` INTEGER NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `ledgerEntryId` INTEGER,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_work_payouts_paidAt` " +
                        "ON `work_payouts` (`paidAt`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_work_payouts_accountId` " +
                        "ON `work_payouts` (`accountId`)",
                )
            }
        }

        private val migration9To10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE debt_terms ADD COLUMN intervalCount INTEGER NOT NULL DEFAULT 1",
                )
                db.execSQL(
                    "ALTER TABLE debt_terms ADD COLUMN intervalUnit TEXT NOT NULL DEFAULT 'month'",
                )
            }
        }

        fun build(context: Context): FinanceDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                FinanceDatabase::class.java,
                "psyche-finance.db",
            )
                .addMigrations(
                    migration1To2,
                    migration2To3,
                    migration3To4,
                    migration4To5,
                    migration5To6,
                    migration6To7,
                    migration7To8,
                    migration8To9,
                    migration9To10,
                )
                .addCallback(feedDefaultAccount)
                .build()
    }
}
