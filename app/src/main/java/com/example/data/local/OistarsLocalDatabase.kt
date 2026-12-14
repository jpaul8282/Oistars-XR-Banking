package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    CachedPayoutAuditEntity::class,
    CachedBalanceSnapshotEntity::class,
  ],
  version = 2,
  exportSchema = false,
)
abstract class OistarsLocalDatabase : RoomDatabase() {
  abstract fun localCacheDao(): LocalCacheDao

  companion object {
    const val DATABASE_NAME = "oistars_encrypted_cache.db"

    /**
     * Explicit non-destructive migration from v1 to v2 preserving existing cached payout audits
     * while adding idempotency and server-side reconciliation metadata columns.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cached_payout_audits ADD COLUMN idempotencyKey TEXT")
        db.execSQL("ALTER TABLE cached_payout_audits ADD COLUMN remoteStatus TEXT")
        db.execSQL("ALTER TABLE cached_payout_audits ADD COLUMN reconciledAtEpochMs INTEGER")
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `cached_balance_snapshots` (
            `id` TEXT NOT NULL,
            `userId` TEXT NOT NULL,
            `currency` TEXT NOT NULL,
            `availableCents` INTEGER NOT NULL,
            `pendingCents` INTEGER NOT NULL,
            `updatedAtEpochMs` INTEGER NOT NULL,
            PRIMARY KEY(`id`)
          )
          """.trimIndent(),
        )
      }
    }

    @Volatile
    private var instance: OistarsLocalDatabase? = null

    fun getInstance(context: Context): OistarsLocalDatabase =
      instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
          context.applicationContext,
          OistarsLocalDatabase::class.java,
          DATABASE_NAME,
        )
          .addMigrations(MIGRATION_1_2)
          .build()
          .also { instance = it }
      }
  }
}
