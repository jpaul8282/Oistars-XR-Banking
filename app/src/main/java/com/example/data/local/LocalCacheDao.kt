package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalCacheDao {
  @Query("SELECT * FROM cached_payout_audits WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
  fun observePayoutAudits(userId: String): Flow<List<CachedPayoutAuditEntity>>

  @Query("SELECT * FROM cached_payout_audits WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
  suspend fun getPayoutAudits(userId: String): List<CachedPayoutAuditEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPayoutAudit(entity: CachedPayoutAuditEntity)

  @Query(
    "UPDATE cached_payout_audits SET remoteStatus = :remoteStatus, status = :status, reconciledAtEpochMs = :reconciledAtEpochMs WHERE id = :id",
  )
  suspend fun updateReconciledStatus(
    id: String,
    remoteStatus: String,
    status: String,
    reconciledAtEpochMs: Long,
  )

  @Query("DELETE FROM cached_payout_audits WHERE userId = :userId")
  suspend fun clearPayoutAuditsForUser(userId: String)

  @Query("SELECT * FROM cached_balance_snapshots WHERE userId = :userId")
  fun observeBalanceSnapshots(userId: String): Flow<List<CachedBalanceSnapshotEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBalanceSnapshots(items: List<CachedBalanceSnapshotEntity>)

  @Query("DELETE FROM cached_balance_snapshots WHERE userId = :userId")
  suspend fun clearBalanceSnapshotsForUser(userId: String)
}
