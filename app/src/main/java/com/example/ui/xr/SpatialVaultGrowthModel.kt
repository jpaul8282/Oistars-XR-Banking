package com.example.ui.xr

import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin

enum class VaultGrowthTimeframe(val label: String, val days: Int, val targetBuckets: Int) {
  DAYS_7("7D", 7, 7),
  DAYS_30("30D", 30, 8),
  DAYS_90("90D", 90, 9),
  YEAR_1("1Y", 365, 10),
  ALL("All", 0, 10),
}

enum class VaultInspectionMode(val label: String) {
  HYBRID("Hybrid 3D"),
  BALANCE_TOWERS("Balance Towers"),
  GROWTH_TRAJECTORY("Growth Curve"),
}

data class VaultVec3(val x: Float, val y: Float, val z: Float)

data class VaultGrowthPoint(
  val index: Int,
  val label: String,
  val fullDateLabel: String,
  val startMs: Long,
  val endMs: Long,
  val balanceCents: Long,
  val inflowCents: Long,
  val outflowCents: Long,
  val netDeltaCents: Long,
  val growthPercentFromStart: Float,
  val txCount: Int,
  val isProjected: Boolean = false,
)

data class VaultBlockMetric(
  val block: BankingBlock,
  val sharePercent: Float,
  val utilizationPercent: Float,
  val heightRatio: Float,
)

data class VaultGrowthDataset(
  val timeframe: VaultGrowthTimeframe,
  val points: List<VaultGrowthPoint>,
  val projectedPoints: List<VaultGrowthPoint>,
  val totalBalanceCents: Long,
  val totalCapacityCents: Long,
  val overallUtilizationPercent: Float,
  val startBalanceCents: Long,
  val periodDeltaCents: Long,
  val periodGrowthPercent: Float,
  val peakBalanceCents: Long,
  val minBalanceCents: Long,
  val avgNetFlowPerBucketCents: Long,
  val blockMetrics: List<VaultBlockMetric>,
  val hasRealTransactions: Boolean,
  val hasBlocks: Boolean,
)

internal fun rotateVaultVec3(v: VaultVec3, yaw: Float, pitch: Float): VaultVec3 {
  val cosY = cos(yaw)
  val sinY = sin(yaw)
  val x1 = v.x * cosY + v.z * sinY
  val z1 = -v.x * sinY + v.z * cosY
  val cosP = cos(pitch)
  val sinP = sin(pitch)
  val y2 = v.y * cosP - z1 * sinP
  val z2 = v.y * sinP + z1 * cosP
  return VaultVec3(x1, y2, z2)
}

internal fun projectVaultPoint(
  v: VaultVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  cameraDist: Float = 9.2f,
): Pair<Float, Float> {
  val r = rotateVaultVec3(v, yaw, pitch)
  val perspective = cameraDist / max(1.6f, cameraDist + r.z)
  return (cx + r.x * scale * perspective) to (cy + r.y * scale * perspective)
}

/**
 * Reconstructs historical vault balance checkpoints backward from the user's current total block
 * balance using real non-cancelled transactions. Deposits increase total liquidity; payouts and
 * billing settlements decrease it; internal block transfers are net-neutral to total balance.
 */
fun buildVaultGrowthDataset(
  blocks: List<BankingBlock>,
  transactions: List<BankTransaction>,
  timeframe: VaultGrowthTimeframe,
  nowMs: Long = System.currentTimeMillis(),
): VaultGrowthDataset {
  val totalBalanceCents = blocks.sumOf { max(0L, it.balanceCents) }
  val totalCapacityCents = blocks.sumOf { max(0L, it.allocatedLimitCents) }
  val overallUtilizationPercent = if (totalCapacityCents > 0L) {
    ((totalBalanceCents.toFloat() / totalCapacityCents.toFloat()) * 100f).coerceIn(0f, 100f)
  } else {
    0f
  }

  val maxBlockBal = blocks.maxOfOrNull { max(1L, it.balanceCents) }?.toFloat() ?: 1f
  val blockMetrics = blocks.map { block ->
    val bal = max(0L, block.balanceCents)
    val cap = max(0L, block.allocatedLimitCents)
    val share = if (totalBalanceCents > 0L) (bal.toFloat() / totalBalanceCents.toFloat()) * 100f else 0f
    val util = if (cap > 0L) ((bal.toFloat() / cap.toFloat()) * 100f).coerceIn(0f, 100f) else 0f
    val hRatio = (bal.toFloat() / maxBlockBal).coerceIn(0.18f, 1f)
    VaultBlockMetric(
      block = block,
      sharePercent = share,
      utilizationPercent = util,
      heightRatio = hRatio,
    )
  }

  val activeTxs = transactions.filter { it.statusEnum != TransactionStatus.CANCELLED }
  val datedTxs = activeTxs.map { tx ->
    val tsMs = tx.createdAt?.toDate()?.time ?: nowMs
    tx to tsMs
  }

  val dayMs = 86_400_000L
  val bucketCount = timeframe.targetBuckets
  val rangeStartMs = when {
    timeframe.days > 0 -> {
      val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -(timeframe.days - 1))
      }
      cal.timeInMillis
    }
    datedTxs.isNotEmpty() -> {
      val earliest = datedTxs.minOf { it.second }
      minOf(earliest, nowMs - (bucketCount - 1) * dayMs)
    }
    else -> nowMs - (bucketCount - 1) * dayMs
  }
  val totalSpanMs = max(dayMs * bucketCount, nowMs - rangeStartMs)
  val bucketSpanMs = max(dayMs / 2L, totalSpanMs / bucketCount)

  val shortFmt = when (timeframe) {
    VaultGrowthTimeframe.DAYS_7 -> SimpleDateFormat("EEE", Locale.US)
    VaultGrowthTimeframe.DAYS_30 -> SimpleDateFormat("MMM d", Locale.US)
    VaultGrowthTimeframe.DAYS_90 -> SimpleDateFormat("MMM d", Locale.US)
    VaultGrowthTimeframe.YEAR_1 -> SimpleDateFormat("MMM", Locale.US)
    VaultGrowthTimeframe.ALL -> SimpleDateFormat("MMM yy", Locale.US)
  }
  val fullFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)

  val bucketRanges = (0 until bucketCount).map { idx ->
    val start = rangeStartMs + idx * bucketSpanMs
    val end = if (idx == bucketCount - 1) max(nowMs + 1L, start + bucketSpanMs) else rangeStartMs + (idx + 1) * bucketSpanMs
    start to end
  }

  val bucketInflows = LongArray(bucketCount)
  val bucketOutflows = LongArray(bucketCount)
  val bucketCounts = IntArray(bucketCount)

  for ((tx, tsMs) in datedTxs) {
    if (tsMs < bucketRanges.first().first || tsMs > bucketRanges.last().second) continue
    val bucketIdx = bucketRanges.indexOfFirst { (s, e) -> tsMs in s until e }
      .takeIf { it >= 0 }
      ?: (bucketCount - 1)
    val amt = max(0L, tx.amountCents)
    when (tx.txTypeEnum) {
      TransactionType.DEPOSIT -> {
        bucketInflows[bucketIdx] += amt
        bucketCounts[bucketIdx]++
      }
      TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT -> {
        bucketOutflows[bucketIdx] += amt
        bucketCounts[bucketIdx]++
      }
      TransactionType.BLOCK_TRANSFER -> {
        bucketCounts[bucketIdx]++
      }
    }
  }

  // Walk backward from current total balance so the final bucket always equals totalBalanceCents
  val closingBalances = LongArray(bucketCount)
  var runningBalance = totalBalanceCents
  for (idx in bucketCount - 1 downTo 0) {
    closingBalances[idx] = max(0L, runningBalance)
    val net = bucketInflows[idx] - bucketOutflows[idx]
    runningBalance -= net
  }

  val startBalance = if (bucketCount > 0) closingBalances.first() else totalBalanceCents
  val points = bucketRanges.mapIndexed { idx, (start, end) ->
    val bal = closingBalances[idx]
    val inflow = bucketInflows[idx]
    val outflow = bucketOutflows[idx]
    val net = inflow - outflow
    val growthPct = computeGrowthPercent(startBalance, bal)
    val labelDate = Date(if (idx == bucketCount - 1) nowMs else end - 1L)
    VaultGrowthPoint(
      index = idx,
      label = shortFmt.format(labelDate),
      fullDateLabel = fullFmt.format(labelDate),
      startMs = start,
      endMs = end,
      balanceCents = bal,
      inflowCents = inflow,
      outflowCents = outflow,
      netDeltaCents = net,
      growthPercentFromStart = growthPct,
      txCount = bucketCounts[idx],
      isProjected = false,
    )
  }

  val avgNetFlow = if (points.isNotEmpty()) {
    points.sumOf { it.netDeltaCents } / points.size
  } else {
    0L
  }

  // Build 2 forward-looking projected checkpoints from average historical net flow
  val projectedPoints = if (points.isNotEmpty() && activeTxs.isNotEmpty()) {
    (1..2).map { step ->
      val pStart = bucketRanges.last().second + (step - 1) * bucketSpanMs
      val pEnd = pStart + bucketSpanMs
      val projBal = max(0L, totalBalanceCents + avgNetFlow * step)
      val projLabel = when (step) {
        1 -> "+1P"
        else -> "+2P"
      }
      VaultGrowthPoint(
        index = bucketCount - 1 + step,
        label = projLabel,
        fullDateLabel = "Forecast • ${fullFmt.format(Date(pEnd))}",
        startMs = pStart,
        endMs = pEnd,
        balanceCents = projBal,
        inflowCents = 0L,
        outflowCents = 0L,
        netDeltaCents = avgNetFlow,
        growthPercentFromStart = computeGrowthPercent(startBalance, projBal),
        txCount = 0,
        isProjected = true,
      )
    }
  } else {
    emptyList()
  }

  val allBalances = (points + projectedPoints).map { it.balanceCents }
  val periodDelta = totalBalanceCents - startBalance
  val periodGrowthPct = computeGrowthPercent(startBalance, totalBalanceCents)

  return VaultGrowthDataset(
    timeframe = timeframe,
    points = points,
    projectedPoints = projectedPoints,
    totalBalanceCents = totalBalanceCents,
    totalCapacityCents = totalCapacityCents,
    overallUtilizationPercent = overallUtilizationPercent,
    startBalanceCents = startBalance,
    periodDeltaCents = periodDelta,
    periodGrowthPercent = periodGrowthPct,
    peakBalanceCents = allBalances.maxOrNull() ?: totalBalanceCents,
    minBalanceCents = allBalances.minOrNull() ?: 0L,
    avgNetFlowPerBucketCents = avgNetFlow,
    blockMetrics = blockMetrics,
    hasRealTransactions = activeTxs.isNotEmpty(),
    hasBlocks = blocks.isNotEmpty(),
  )
}

private fun computeGrowthPercent(startBalanceCents: Long, currentBalanceCents: Long): Float {
  return when {
    startBalanceCents > 0L -> ((currentBalanceCents - startBalanceCents).toDouble() / startBalanceCents.toDouble() * 100.0).toFloat()
    currentBalanceCents > 0L -> 100f
    else -> 0f
  }
}

internal fun formatSignedCompactCurrency(cents: Long, symbol: String): String {
  val sign = if (cents > 0L) "+" else if (cents < 0L) "-" else ""
  val absVal = kotlin.math.abs(cents) / 100.0
  return when {
    absVal >= 1_000_000.0 -> "$sign$symbol${"%.1f".format(Locale.US, absVal / 1_000_000.0)}M"
    absVal >= 1_000.0 -> "$sign$symbol${"%.1f".format(Locale.US, absVal / 1_000.0)}K"
    else -> "$sign$symbol${absVal.roundToLong()}"
  }
}

internal fun formatCompactBalance(cents: Long, symbol: String): String {
  val absVal = max(0L, cents) / 100.0
  return when {
    absVal >= 1_000_000.0 -> "$symbol${"%.2f".format(Locale.US, absVal / 1_000_000.0)}M"
    absVal >= 1_000.0 -> "$symbol${"%.1f".format(Locale.US, absVal / 1_000.0)}K"
    else -> "$symbol${absVal.roundToLong()}"
  }
}
