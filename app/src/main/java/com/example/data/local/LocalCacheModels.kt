package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local encrypted cache of payout & reconciliation receipts.
 * Never stores full PAN, CVC, full IBAN, or Stripe secret keys.
 */
@Entity(tableName = "cached_payout_audits")
data class CachedPayoutAuditEntity(
  @PrimaryKey val id: String,
  val userId: String,
  val amountCents: Long,
  val currency: String,
  val encryptedSummary: String,
  val encryptedReference: String,
  val status: String,
  val createdAtEpochMs: Long,
  val idempotencyKey: String? = null,
  val remoteStatus: String? = null,
  val reconciledAtEpochMs: Long? = null,
)

@Entity(tableName = "cached_balance_snapshots")
data class CachedBalanceSnapshotEntity(
  @PrimaryKey val id: String,
  val userId: String,
  val currency: String,
  val availableCents: Long,
  val pendingCents: Long,
  val updatedAtEpochMs: Long,
)
