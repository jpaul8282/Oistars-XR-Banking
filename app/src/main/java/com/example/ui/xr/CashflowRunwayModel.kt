package com.example.ui.xr

import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

data class CashflowRunwayPoint(
  val dayOffset: Int,
  val dateLabel: String,
  val projectedBalanceCents: Long,
  val scheduledDeltaCents: Long,
)

data class CashflowRunwayProjection(
  val horizonDays: Int = 90,
  val startingBalanceCents: Long,
  val endingBalanceCents: Long,
  val netDailyBurnCents: Long, // positive = net inflow/day, negative = net burn/day
  val monthlyNetBurnCents: Long,
  val scheduled90dNetCents: Long,
  val runwayDaysUntilZero: Int?,
  val points: List<CashflowRunwayPoint>,
) {
  val isDepleting: Boolean get() = endingBalanceCents < startingBalanceCents
  val peakBalanceCents: Long
    get() = maxOf(
      startingBalanceCents,
      points.maxOfOrNull { it.projectedBalanceCents } ?: startingBalanceCents,
    ).coerceAtLeast(1L)
  val minBalanceCents: Long
    get() = minOf(
      0L,
      points.minOfOrNull { it.projectedBalanceCents } ?: 0L,
    )
}

/**
 * Computes a deterministic 90-day treasury cashflow runway projection combining:
 * 1) current active vault balance across blocks,
 * 2) trailing 30-day average daily net cashflow (deposits minus outflows), and
 * 3) upcoming active recurring [ScheduledTransfer] occurrences falling inside days 1..90.
 */
fun buildCashflowRunwayProjection(
  blocks: List<BankingBlock>,
  transactions: List<BankTransaction>,
  schedules: List<ScheduledTransfer> = emptyList(),
  horizonDays: Int = 90,
  nowEpochMs: Long = System.currentTimeMillis(),
): CashflowRunwayProjection {
  val dayMs = 86_400_000L
  val startingBalance = blocks.sumOf { it.balanceCents }
  val lookbackStartMs = nowEpochMs - 30L * dayMs

  // Trailing 30-day organic net flow (excluding internal block transfers & cancelled records)
  val trailing30dNet = transactions
    .filter { tx ->
      tx.statusEnum != TransactionStatus.CANCELLED &&
        tx.txTypeEnum != TransactionType.BLOCK_TRANSFER &&
        (tx.createdAt?.toDate()?.time ?: nowEpochMs) >= lookbackStartMs
    }
    .sumOf { tx ->
      when (tx.txTypeEnum) {
        TransactionType.DEPOSIT -> tx.amountCents
        TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT -> -tx.amountCents
        TransactionType.BLOCK_TRANSFER -> 0L
      }
    }
  val netDailyBurn = (trailing30dNet.toDouble() / 30.0).roundToLong()

  // Map scheduled delta by future day offset (1..horizonDays)
  val scheduledByDay = LongArray(horizonDays + 1)
  var totalScheduledNet = 0L
  schedules
    .filter { it.statusEnum == ScheduleStatus.ACTIVE && it.txTypeEnum != TransactionType.BLOCK_TRANSFER }
    .forEach { sched ->
      var nextMs = sched.nextRunEpochMs.takeIf { it > 0L } ?: (nowEpochMs + sched.frequencyEnum.intervalDays * dayMs)
      val signedAmount = if (sched.txTypeEnum == TransactionType.DEPOSIT) sched.amountCents else -sched.amountCents
      // If slightly overdue, project occurrence on day 1
      if (nextMs < nowEpochMs) {
        nextMs = nowEpochMs + dayMs
      }
      var guard = 0
      while (nextMs <= nowEpochMs + horizonDays * dayMs && guard < 120) {
        val offset = ((nextMs - nowEpochMs) / dayMs).toInt().coerceIn(1, horizonDays)
        scheduledByDay[offset] += signedAmount
        totalScheduledNet += signedAmount
        nextMs = sched.frequencyEnum.nextRunAfter(nextMs)
        guard++
      }
    }

  val fmt = SimpleDateFormat("MMM d", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
  }

  // Sample every 10 days (plus exact day 0 and day 90) so the 3D curve is smooth & readable
  var runningBalance = startingBalance
  var runwayDaysUntilZero: Int? = null
  val points = mutableListOf<CashflowRunwayPoint>()
  points += CashflowRunwayPoint(
    dayOffset = 0,
    dateLabel = "Now",
    projectedBalanceCents = startingBalance,
    scheduledDeltaCents = 0L,
  )

  var bucketScheduledDelta = 0L
  for (day in 1..horizonDays) {
    runningBalance += netDailyBurn + scheduledByDay[day]
    bucketScheduledDelta += scheduledByDay[day]
    if (runwayDaysUntilZero == null && runningBalance <= 0L) {
      runwayDaysUntilZero = day
    }
    if (day % 10 == 0 || day == horizonDays) {
      points += CashflowRunwayPoint(
        dayOffset = day,
        dateLabel = fmt.format(Date(nowEpochMs + day * dayMs)),
        projectedBalanceCents = runningBalance,
        scheduledDeltaCents = bucketScheduledDelta,
      )
      bucketScheduledDelta = 0L
    }
  }

  return CashflowRunwayProjection(
    horizonDays = horizonDays,
    startingBalanceCents = startingBalance,
    endingBalanceCents = runningBalance,
    netDailyBurnCents = netDailyBurn,
    monthlyNetBurnCents = trailing30dNet,
    scheduled90dNetCents = totalScheduledNet,
    runwayDaysUntilZero = runwayDaysUntilZero,
    points = points,
  )
}
