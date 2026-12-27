package com.example.notifications

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.data.model.ScheduleAutomation
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.generateReferenceCode
import com.example.data.network.FxRatesClient
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that runs every 6 hours on any active network connection
 * to evaluate monthly spending cap warnings, due/overdue recurring schedules, and
 * triggered live FX target rate alerts for the signed-in owner.
 */
class TreasuryAlertsWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val user = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return Result.success()
    val uid = user.uid
    if (!TreasuryAlertsManager.hasNotificationPermission(applicationContext)) {
      return Result.success()
    }

    return try {
      val db = Firebase.firestore
      val userDoc = db.collection("users").document(uid)
      val profileSnap = userDoc.get().await()
      val profile = profileSnap.toObject(UserProfile::class.java)
      if (profile?.payoutAlertsEnabled == false) {
        return Result.success()
      }

      val blocks = userDoc.collection("banking_blocks").get().await()
        .toObjects(BankingBlock::class.java)
      val transactions = userDoc.collection("transactions").get().await()
        .toObjects(BankTransaction::class.java)
      val schedules = userDoc.collection("scheduled_transfers").get().await()
        .toObjects(ScheduledTransfer::class.java)

      // Safely queue due auto-execute payouts that require approval
      val nowMs = System.currentTimeMillis()
      val dueToQueue = ScheduleAutomation.findDueAutoExecutableSchedules(schedules, nowMs)
        .filter { it.requiresApproval && it.txTypeEnum == TransactionType.PAYOUT }
      val queuedTxAdditions = mutableListOf<BankTransaction>()
      for (sched in dueToQueue) {
        runCatching {
          val txRef = userDoc.collection("transactions").document()
          val schedRef = userDoc.collection("scheduled_transfers").document(sched.id)
          val nextRun = sched.frequencyEnum.nextRunAfter(maxOf(nowMs, sched.nextRunEpochMs))
          val batch = db.batch()
          val payload = mapOf(
            "title" to sched.title.take(80),
            "txType" to TransactionType.PAYOUT.name,
            "amountCents" to sched.amountCents,
            "currency" to sched.currencyEnum.name,
            "sourceBlockId" to sched.sourceBlockId,
            "sourceBlockName" to sched.sourceBlockName,
            "destinationId" to sched.destinationId,
            "destinationLabel" to sched.destinationLabel,
            "category" to sched.category.ifBlank { "Recurring" }.take(40),
            "note" to "Auto-queued ${sched.frequencyEnum.label}".take(200),
            "status" to TransactionStatus.PENDING.name,
            "referenceCode" to generateReferenceCode(),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ).filterValues { it != null }
          batch.set(txRef, payload)
          batch.update(
            schedRef,
            mapOf(
              "lastRunEpochMs" to nowMs,
              "nextRunEpochMs" to nextRun,
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
          batch.commit().await()
          queuedTxAdditions += BankTransaction(id = txRef.id, title = sched.title)
        }.onFailure { err ->
          Log.w(TAG, "Failed to auto-queue schedule ${sched.id}", err)
        }
      }

      val fxAlerts = FxRateAlertStore.loadAlerts(applicationContext, uid)
      val fxSnapshot = if (fxAlerts.isNotEmpty()) {
        val base = (profile?.currencyEnum ?: CurrencyCode.EUR).name
        val extra = fxAlerts.flatMap { listOf(it.baseCurrency, it.quoteCurrency) }.distinct()
        FxRatesClient().fetchLatestRates(
          baseCurrency = base,
          targetCurrencies = (FxRatesClient.DEFAULT_TARGET_CURRENCIES + extra).distinct(),
        ).getOrNull()
      } else {
        null
      }

      val alerts = TreasuryAlertsManager.evaluateTreasuryAlerts(
        blocks = blocks,
        transactions = transactions,
        schedules = schedules,
        fxSnapshot = fxSnapshot,
        fxAlerts = fxAlerts,
      )
      TreasuryAlertsManager.dispatchNewLocalAlerts(
        context = applicationContext,
        userId = uid,
        alerts = alerts,
      )
      Result.success()
    } catch (e: Exception) {
      Log.w(TAG, "Background treasury alert check failed; retrying", e)
      if (runAttemptCount < 2) Result.retry() else Result.success()
    }
  }

  companion object {
    private const val TAG = "TreasuryAlertsWorker"
  }
}

object TreasuryAlertsScheduler {
  const val UNIQUE_WORK_NAME = "oistars_treasury_alerts_6h"
  const val INTERVAL_HOURS = 6L

  fun buildPeriodicRequest(): PeriodicWorkRequest {
    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .build()
    return PeriodicWorkRequestBuilder<TreasuryAlertsWorker>(
      repeatInterval = INTERVAL_HOURS,
      repeatIntervalTimeUnit = TimeUnit.HOURS,
    )
      .setConstraints(constraints)
      .build()
  }

  fun schedulePeriodic(context: Context) {
    runCatching {
      WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
        UNIQUE_WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        buildPeriodicRequest(),
      )
    }.onFailure { err ->
      Log.w("TreasuryAlertsScheduler", "Unable to schedule periodic treasury worker", err)
    }
  }
}
