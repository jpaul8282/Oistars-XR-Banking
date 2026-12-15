package com.example.ui.xr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.xr.compose.spatial.SpatialElevation
import androidx.xr.compose.spatial.SpatialElevationLevel
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.formatCents
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class TrendTimeWindow(val label: String, val days: Int, val targetBuckets: Int) {
  DAYS_7("7D", 7, 7),
  DAYS_30("30D", 30, 6),
  ALL("All", 0, 8),
}

enum class TrendSeriesFilter(val label: String) {
  BOTH("Income & Expense"),
  INCOME("Income"),
  EXPENSE("Expenses"),
}

data class TrendBucket3D(
  val index: Int,
  val label: String,
  val rangeLabel: String,
  val startMs: Long,
  val endMs: Long,
  val incomeCents: Long,
  val expenseCents: Long,
  val netCents: Long,
  val cumulativeNetCents: Long,
  val incomeCount: Int,
  val expenseCount: Int,
  val transactions: List<BankTransaction>,
)

data class IncomeExpenseTrendDataset(
  val window: TrendTimeWindow,
  val buckets: List<TrendBucket3D>,
  val totalIncomeCents: Long,
  val totalExpenseCents: Long,
  val netCashflowCents: Long,
  val maxBarCents: Long,
  val minNetCents: Long,
  val maxNetCents: Long,
  val activeTransactionCount: Int,
)

private data class TrendVec3(val x: Float, val y: Float, val z: Float)

private data class TrendHitTarget(
  val bucketIndex: Int,
  val screenCenter: Offset,
  val radiusPx: Float,
  val depthOrder: Float,
)

private const val DAY_MS = 86_400_000L

fun buildIncomeExpenseTrendDataset(
  transactions: List<BankTransaction>,
  window: TrendTimeWindow = TrendTimeWindow.DAYS_7,
  nowEpochMs: Long = System.currentTimeMillis(),
): IncomeExpenseTrendDataset {
  val activeCashflowTxs = transactions
    .filter {
      it.statusEnum != TransactionStatus.CANCELLED &&
        (it.txTypeEnum == TransactionType.DEPOSIT ||
          it.txTypeEnum == TransactionType.PAYOUT ||
          it.txTypeEnum == TransactionType.BILLING_SETTLEMENT)
    }

  val txWithTimes = activeCashflowTxs.map { tx ->
    val timeMs = tx.createdAt?.toDate()?.time ?: nowEpochMs
    tx to timeMs
  }

  val endOfTodayMs = endOfDayMillis(nowEpochMs)
  val bucketCount: Int
  val rangeStartMs: Long
  val rangeEndMs: Long

  when (window) {
    TrendTimeWindow.DAYS_7 -> {
      bucketCount = TrendTimeWindow.DAYS_7.targetBuckets
      rangeEndMs = endOfTodayMs
      rangeStartMs = startOfDayMillis(nowEpochMs) - (window.days - 1) * DAY_MS
    }

    TrendTimeWindow.DAYS_30 -> {
      bucketCount = TrendTimeWindow.DAYS_30.targetBuckets
      rangeEndMs = endOfTodayMs
      rangeStartMs = startOfDayMillis(nowEpochMs) - (window.days - 1) * DAY_MS
    }

    TrendTimeWindow.ALL -> {
      val earliestTxMs = txWithTimes.minOfOrNull { it.second } ?: nowEpochMs
      val latestTxMs = max(nowEpochMs, txWithTimes.maxOfOrNull { it.second } ?: nowEpochMs)
      val earliestDayStart = startOfDayMillis(earliestTxMs)
      val latestDayEnd = endOfDayMillis(latestTxMs)
      val spannedDays = ((latestDayEnd - earliestDayStart) / DAY_MS).toInt().coerceAtLeast(1)
      if (spannedDays <= 7) {
        bucketCount = 7
        rangeEndMs = latestDayEnd
        rangeStartMs = startOfDayMillis(latestTxMs) - 6 * DAY_MS
      } else {
        bucketCount = TrendTimeWindow.ALL.targetBuckets
        rangeStartMs = earliestDayStart
        rangeEndMs = latestDayEnd
      }
    }
  }

  val totalSpanMs = (rangeEndMs - rangeStartMs + 1L).coerceAtLeast(DAY_MS)
  val shortFormatter = SimpleDateFormat("MMM d", Locale.US)
  val dayFormatter = SimpleDateFormat("EEE d", Locale.US)

  val rawBuckets = (0 until bucketCount).map { idx ->
    val bStart = rangeStartMs + (totalSpanMs * idx) / bucketCount
    val bEnd = if (idx == bucketCount - 1) {
      rangeEndMs
    } else {
      rangeStartMs + (totalSpanMs * (idx + 1)) / bucketCount - 1L
    }
    val spanDays = ((bEnd - bStart) / DAY_MS).toInt().coerceAtLeast(0)
    val shortLabel = if (spanDays <= 1) {
      if (window == TrendTimeWindow.DAYS_7) dayFormatter.format(Date(bStart))
      else shortFormatter.format(Date(bStart))
    } else {
      shortFormatter.format(Date(bStart))
    }
    val rangeLabel = if (spanDays <= 0) {
      shortFormatter.format(Date(bStart))
    } else {
      "${shortFormatter.format(Date(bStart))} – ${shortFormatter.format(Date(bEnd))}"
    }
    Triple(bStart, bEnd, shortLabel to rangeLabel)
  }

  var runningNet = 0L
  var totalIncome = 0L
  var totalExpense = 0L
  var includedCount = 0

  val buckets = rawBuckets.mapIndexed { idx, (bStart, bEnd, labels) ->
    val matched = txWithTimes
      .filter { (_, ts) -> ts in bStart..bEnd }
      .map { it.first }

    val incomeTxs = matched.filter { it.txTypeEnum == TransactionType.DEPOSIT }
    val expenseTxs = matched.filter {
      it.txTypeEnum == TransactionType.PAYOUT || it.txTypeEnum == TransactionType.BILLING_SETTLEMENT
    }

    val incomeCents = incomeTxs.sumOf { it.amountCents }
    val expenseCents = expenseTxs.sumOf { it.amountCents }
    val netCents = incomeCents - expenseCents
    runningNet += netCents
    totalIncome += incomeCents
    totalExpense += expenseCents
    includedCount += matched.size

    TrendBucket3D(
      index = idx,
      label = labels.first,
      rangeLabel = labels.second,
      startMs = bStart,
      endMs = bEnd,
      incomeCents = incomeCents,
      expenseCents = expenseCents,
      netCents = netCents,
      cumulativeNetCents = runningNet,
      incomeCount = incomeTxs.size,
      expenseCount = expenseTxs.size,
      transactions = matched,
    )
  }

  val maxBar = buckets.maxOfOrNull { max(it.incomeCents, it.expenseCents) }?.coerceAtLeast(1L) ?: 1L
  val minNet = buckets.minOfOrNull { it.netCents } ?: 0L
  val maxNet = buckets.maxOfOrNull { it.netCents } ?: 0L

  return IncomeExpenseTrendDataset(
    window = window,
    buckets = buckets,
    totalIncomeCents = totalIncome,
    totalExpenseCents = totalExpense,
    netCashflowCents = totalIncome - totalExpense,
    maxBarCents = maxBar,
    minNetCents = minNet,
    maxNetCents = maxNet,
    activeTransactionCount = includedCount,
  )
}

private fun startOfDayMillis(epochMs: Long): Long {
  val cal = Calendar.getInstance().apply {
    timeInMillis = epochMs
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
  }
  return cal.timeInMillis
}

private fun endOfDayMillis(epochMs: Long): Long {
  val cal = Calendar.getInstance().apply {
    timeInMillis = epochMs
    set(Calendar.HOUR_OF_DAY, 23)
    set(Calendar.MINUTE, 59)
    set(Calendar.SECOND, 59)
    set(Calendar.MILLISECOND, 999)
  }
  return cal.timeInMillis
}

@Composable
fun SpatialIncomeExpenseTrendChart3D(
  transactions: List<BankTransaction>,
  defaultCurrency: CurrencyCode = CurrencyCode.USD,
  isSpatialSessionActive: Boolean = false,
  externalWindow: TrendTimeWindow? = null,
  onSelectWindow: ((TrendTimeWindow) -> Unit)? = null,
  onInspectTransaction: ((BankTransaction) -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var internalWindow by remember { mutableStateOf(TrendTimeWindow.DAYS_7) }
  val activeWindow = externalWindow ?: internalWindow
  var seriesFilter by remember { mutableStateOf(TrendSeriesFilter.BOTH) }

  val dataset = remember(transactions, activeWindow) {
    buildIncomeExpenseTrendDataset(transactions = transactions, window = activeWindow)
  }

  var yawRad by remember { mutableFloatStateOf(-0.36f) }
  var pitchRad by remember { mutableFloatStateOf(0.38f) }
  var zoomScale by remember { mutableFloatStateOf(1.0f) }
  var selectedBucketIndex by remember { mutableStateOf<Int?>(null) }
  var projectedTargets by remember { mutableStateOf<List<TrendHitTarget>>(emptyList()) }
  val textMeasurer = rememberTextMeasurer()

  // Animate 3D prism height reveal whenever window or dataset changes
  var revealTarget by remember(activeWindow, dataset.totalIncomeCents, dataset.totalExpenseCents) {
    mutableFloatStateOf(0.15f)
  }
  LaunchedEffect(activeWindow, dataset.totalIncomeCents, dataset.totalExpenseCents) {
    revealTarget = 1.0f
  }
  val revealProgress by animateFloatAsState(
    targetValue = revealTarget,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioLowBouncy,
      stiffness = Spring.StiffnessMediumLow,
    ),
    label = "trend_3d_reveal",
  )

  val infiniteTransition = rememberInfiniteTransition(label = "xr_trend_pulse")
  val pulseProgress by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 4200, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "trend_pulse_progress",
  )

  // Clear stale bucket index when window changes
  LaunchedEffect(activeWindow, dataset.buckets.size) {
    val idx = selectedBucketIndex
    if (idx != null && idx !in dataset.buckets.indices) {
      selectedBucketIndex = null
    }
  }

  val surfaceColor = MaterialTheme.colorScheme.surface
  val backgroundColor = MaterialTheme.colorScheme.background
  val primaryColor = MaterialTheme.colorScheme.primary
  val outlineColor = MaterialTheme.colorScheme.outline
  val labelTextColor = MaterialTheme.colorScheme.onBackground

  val selectedBucket = selectedBucketIndex?.let { dataset.buckets.getOrNull(it) }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("spatial_income_expense_trend_chart_3d"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Summary KPI strip: Income vs Expenses vs Net Cashflow
    Row(
      modifier = Modifier.fillMaxWidth().testTag("trend_summary_kpi_row"),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      TrendKpiPill(
        title = "Income (${activeWindow.label})",
        amountText = "+${formatCents(dataset.totalIncomeCents, defaultCurrency)}",
        accent = ElectricCyan,
        icon = Icons.AutoMirrored.Rounded.TrendingUp,
        modifier = Modifier.weight(1f),
      )
      TrendKpiPill(
        title = "Expenses (${activeWindow.label})",
        amountText = "-${formatCents(dataset.totalExpenseCents, defaultCurrency)}",
        accent = CoralAlert,
        icon = Icons.AutoMirrored.Rounded.TrendingDown,
        modifier = Modifier.weight(1f),
      )
      val netPositive = dataset.netCashflowCents >= 0L
      val netAccent = if (netPositive) EmeraldYield else CoralAlert
      val netPrefix = if (netPositive) "+" else "-"
      TrendKpiPill(
        title = "Net Flow",
        amountText = "$netPrefix${formatCents(abs(dataset.netCashflowCents), defaultCurrency)}",
        accent = netAccent,
        icon = Icons.AutoMirrored.Rounded.ShowChart,
        modifier = Modifier.weight(1f),
      )
    }

    // 3D Jetpack Compose XR Canvas Stage
    Surface(
      shape = MaterialTheme.shapes.large,
      color = surfaceColor,
      border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.34f)),
      modifier = Modifier
        .fillMaxWidth()
        .height(318.dp),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
              detectTransformGestures { _, pan, zoom, _ ->
                yawRad += pan.x * 0.0075f
                pitchRad = (pitchRad + pan.y * 0.0055f).coerceIn(-0.82f, 1.12f)
                if (zoom != 1f) {
                  zoomScale = (zoomScale * zoom).coerceIn(0.68f, 1.85f)
                }
              }
            }
            .pointerInput(projectedTargets) {
              detectTapGestures { tapOffset ->
                val hit = projectedTargets
                  .sortedBy { it.depthOrder }
                  .firstOrNull { target ->
                    val dx = tapOffset.x - target.screenCenter.x
                    val dy = tapOffset.y - target.screenCenter.y
                    (dx * dx + dy * dy) <= (target.radiusPx * target.radiusPx)
                  }
                selectedBucketIndex = if (hit == null || hit.bucketIndex == selectedBucketIndex) {
                  null
                } else {
                  hit.bucketIndex
                }
              }
            },
        ) {
          drawRect(
            brush = Brush.radialGradient(
              colors = listOf(
                primaryColor.copy(alpha = if (isSpatialSessionActive) 0.24f else 0.14f),
                backgroundColor,
              ),
              center = Offset(size.width * 0.5f, size.height * 0.45f),
              radius = max(size.width, size.height) * 0.82f,
            ),
          )

          val cx = size.width * 0.5f
          val cy = size.height * 0.56f
          val scale = min(size.width, size.height) * 0.21f * zoomScale

          drawTrendFloorAndAxes(
            cx = cx,
            cy = cy,
            scale = scale,
            yaw = yawRad,
            pitch = pitchRad,
            maxBarCents = dataset.maxBarCents,
            currency = defaultCurrency,
            gridColor = outlineColor.copy(alpha = 0.38f),
            axisColor = primaryColor.copy(alpha = 0.55f),
            textMeasurer = textMeasurer,
            labelColor = labelTextColor,
          )

          val buckets = dataset.buckets
          if (buckets.isEmpty()) {
            projectedTargets = emptyList()
            return@Canvas
          }

          val showIncome = seriesFilter == TrendSeriesFilter.BOTH || seriesFilter == TrendSeriesFilter.INCOME
          val showExpense = seriesFilter == TrendSeriesFilter.BOTH || seriesFilter == TrendSeriesFilter.EXPENSE
          val floorY = 0.94f
          val maxPrismHeight = 1.92f
          val count = buckets.size
          val spanX = 4.9f
          val startX = if (count == 1) 0f else -spanX / 2f
          val stepX = if (count == 1) 0f else spanX / (count - 1)
          val incomeZ = if (seriesFilter == TrendSeriesFilter.BOTH) -0.58f else 0f
          val expenseZ = if (seriesFilter == TrendSeriesFilter.BOTH) 0.58f else 0f

          val netRange = max(abs(dataset.maxNetCents), abs(dataset.minNetCents)).coerceAtLeast(1L)
          val netBaseY = 0.08f
          val netNodes3D = mutableListOf<Triple<TrendBucket3D, TrendVec3, Color>>()

          // Collect all 3D prisms for painter's depth sorting
          data class PrismRenderItem(
            val bucket: TrendBucket3D,
            val isIncome: Boolean,
            val center: TrendVec3,
            val halfH: Float,
            val color: Color,
            val amountCents: Long,
            val depth: Float,
          )

          val prismItems = mutableListOf<PrismRenderItem>()
          val hitTargets = mutableListOf<TrendHitTarget>()

          buckets.forEachIndexed { idx, bucket ->
            val x = startX + idx * stepX

            // X-axis bucket label along front floor
            val xLabelPos = projectTrendVec3(
              TrendVec3(x, floorY + 0.14f, 1.38f),
              cx, cy, scale, yawRad, pitchRad,
            )
            val isSel = selectedBucketIndex == bucket.index
            val measuredDate = textMeasurer.measure(
              text = bucket.label,
              style = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                fontSize = 8.sp,
                color = if (isSel) ElectricCyan else labelTextColor.copy(alpha = 0.78f),
              ),
            )
            drawText(
              measuredDate,
              topLeft = Offset(
                x = (xLabelPos.x - measuredDate.size.width / 2f).coerceIn(6f, size.width - measuredDate.size.width - 6f),
                y = (xLabelPos.y - measuredDate.size.height / 2f).coerceIn(36f, size.height - measuredDate.size.height - 52f),
              ),
            )

            if (showIncome) {
              val norm = if (dataset.totalIncomeCents == 0L && dataset.totalExpenseCents == 0L) {
                0.04f
              } else {
                (bucket.incomeCents.toFloat() / dataset.maxBarCents.toFloat()).coerceIn(0.04f, 1f)
              }
              val h = (0.08f + norm * maxPrismHeight) * revealProgress
              val center = TrendVec3(x = x, y = floorY - h / 2f, z = incomeZ)
              val rot = rotateTrendVec3(center, yawRad, pitchRad)
              prismItems += PrismRenderItem(
                bucket = bucket,
                isIncome = true,
                center = center,
                halfH = h / 2f,
                color = ElectricCyan,
                amountCents = bucket.incomeCents,
                depth = rot.z,
              )
            }

            if (showExpense) {
              val norm = if (dataset.totalIncomeCents == 0L && dataset.totalExpenseCents == 0L) {
                0.04f
              } else {
                (bucket.expenseCents.toFloat() / dataset.maxBarCents.toFloat()).coerceIn(0.04f, 1f)
              }
              val h = (0.08f + norm * maxPrismHeight) * revealProgress
              val center = TrendVec3(x = x, y = floorY - h / 2f, z = expenseZ)
              val rot = rotateTrendVec3(center, yawRad, pitchRad)
              prismItems += PrismRenderItem(
                bucket = bucket,
                isIncome = false,
                center = center,
                halfH = h / 2f,
                color = CoralAlert,
                amountCents = bucket.expenseCents,
                depth = rot.z,
              )
            }

            // Net cashflow floating trajectory point along center Z=0 plane
            val netNormalized = (bucket.netCents.toFloat() / netRange.toFloat()).coerceIn(-1f, 1f)
            val netY = (netBaseY - netNormalized * 0.72f * revealProgress).coerceIn(-1.15f, 0.78f)
            val netColor = if (bucket.netCents >= 0L) EmeraldYield else VaultGold
            netNodes3D += Triple(bucket, TrendVec3(x, netY, 0f), netColor)
          }

          // Draw back-to-front 3D prisms
          prismItems
            .sortedByDescending { it.depth }
            .forEach { item ->
              val isSel = selectedBucketIndex == item.bucket.index
              val showAmt = isSel || item.amountCents > 0L && item.amountCents == dataset.maxBarCents
              val screenCenter = drawTrend3DPrism(
                center3D = item.center,
                halfW = 0.24f,
                halfH = item.halfH,
                halfD = 0.24f,
                cx = cx,
                cy = cy,
                scale = scale,
                yaw = yawRad,
                pitch = pitchRad,
                accentColor = item.color,
                isSelected = isSel,
                valueLabel = if (showAmt) formatTrendCompactAmount(item.amountCents, defaultCurrency) else null,
                textMeasurer = textMeasurer,
                labelColor = labelTextColor,
              )
              hitTargets += TrendHitTarget(
                bucketIndex = item.bucket.index,
                screenCenter = screenCenter,
                radiusPx = scale * 0.62f,
                depthOrder = item.depth,
              )
            }

          // Draw 3D Net Cashflow Trend Trajectory Spine + Pulse
          if (netNodes3D.size >= 2 && seriesFilter == TrendSeriesFilter.BOTH) {
            val projectedSpine = netNodes3D.map { (_, vec, _) ->
              projectTrendVec3(vec, cx, cy, scale, yawRad, pitchRad)
            }
            val spinePath = Path().apply {
              moveTo(projectedSpine.first().x, projectedSpine.first().y)
              for (i in 0 until projectedSpine.size - 1) {
                val p0 = projectedSpine[i]
                val p1 = projectedSpine[i + 1]
                val midX = (p0.x + p1.x) * 0.5f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
              }
            }
            drawPath(
              path = spinePath,
              color = EmeraldYield.copy(alpha = 0.22f),
              style = Stroke(width = 7f, cap = StrokeCap.Round),
            )
            drawPath(
              path = spinePath,
              color = EmeraldYield.copy(alpha = 0.92f),
              style = Stroke(width = 2.6f, cap = StrokeCap.Round),
            )

            // Travelling pulse orb along segments
            val segFloat = pulseProgress * (projectedSpine.size - 1)
            val segIdx = segFloat.toInt().coerceIn(0, projectedSpine.size - 2)
            val localT = segFloat - segIdx
            val a = projectedSpine[segIdx]
            val b = projectedSpine[segIdx + 1]
            val pulseCenter = Offset(
              x = a.x + (b.x - a.x) * localT,
              y = a.y + (b.y - a.y) * localT,
            )
            drawCircle(color = ElectricCyan.copy(alpha = 0.32f), radius = 8.5f, center = pulseCenter)
            drawCircle(color = Color.White, radius = 3.5f, center = pulseCenter)
          }

          // Draw Net Cashflow Beacons on Z=0
          if (seriesFilter == TrendSeriesFilter.BOTH) {
            netNodes3D.forEach { (bucket, pos3D, color) ->
              val isSel = selectedBucketIndex == bucket.index
              val pt = projectTrendVec3(pos3D, cx, cy, scale, yawRad, pitchRad)
              val rot = rotateTrendVec3(pos3D, yawRad, pitchRad)
              val floorPt = projectTrendVec3(TrendVec3(pos3D.x, floorY, 0f), cx, cy, scale, yawRad, pitchRad)

              drawLine(
                color = color.copy(alpha = if (isSel) 0.55f else 0.18f),
                start = pt,
                end = floorPt,
                strokeWidth = 1.2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f),
              )
              drawCircle(
                color = color.copy(alpha = if (isSel) 0.45f else 0.22f),
                radius = if (isSel) 11f else 7f,
                center = pt,
              )
              drawCircle(
                color = if (isSel) Color.White else color,
                radius = if (isSel) 5.5f else 3.8f,
                center = pt,
              )
              hitTargets += TrendHitTarget(
                bucketIndex = bucket.index,
                screenCenter = pt,
                radiusPx = scale * 0.48f,
                depthOrder = rot.z,
              )
            }
          }

          projectedTargets = hitTargets
        }

        // Top HUD: XR Mode Badge + Legend + Camera Controls
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Surface(
              shape = CircleShape,
              color = backgroundColor.copy(alpha = 0.86f),
              border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = if (isSpatialSessionActive) Icons.Rounded.ViewInAr else Icons.AutoMirrored.Rounded.ShowChart,
                  contentDescription = null,
                  tint = primaryColor,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = if (isSpatialSessionActive) "OPENXR 3D TRENDS" else "INCOME & EXPENSE 3D",
                  style = MaterialTheme.typography.labelSmall,
                  color = primaryColor,
                )
              }
            }
            Row(
              modifier = Modifier.padding(start = 4.dp),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              LegendDot("Income", ElectricCyan)
              LegendDot("Expense", CoralAlert)
              if (seriesFilter == TrendSeriesFilter.BOTH) {
                LegendDot("Net", EmeraldYield)
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            IconButton(
              onClick = { zoomScale = (zoomScale - 0.18f).coerceAtLeast(0.68f) },
              modifier = Modifier.size(48.dp).testTag("trend_zoom_out_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Remove,
                  contentDescription = "Zoom out 3D trend chart",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
            IconButton(
              onClick = { zoomScale = (zoomScale + 0.18f).coerceAtMost(1.85f) },
              modifier = Modifier.size(48.dp).testTag("trend_zoom_in_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Add,
                  contentDescription = "Zoom in 3D trend chart",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
            IconButton(
              onClick = {
                yawRad = -0.36f
                pitchRad = 0.38f
                zoomScale = 1.0f
              },
              modifier = Modifier.size(48.dp).testTag("trend_reset_camera_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.CenterFocusStrong,
                  contentDescription = "Reset 3D trend camera",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
          }
        }

        // Bottom Controls: Time Window (7D/30D/All) & Series Lens
        Column(
          modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TrendTimeWindow.entries.forEach { win ->
              FilterChip(
                selected = activeWindow == win,
                onClick = {
                  internalWindow = win
                  onSelectWindow?.invoke(win)
                },
                label = { Text(win.label, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("trend_window_${win.name.lowercase()}"),
              )
            }
            Spacer(modifier = Modifier.size(4.dp))
            TrendSeriesFilter.entries.forEach { filter ->
              FilterChip(
                selected = seriesFilter == filter,
                onClick = { seriesFilter = filter },
                label = { Text(filter.label, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("trend_series_${filter.name.lowercase()}"),
              )
            }
          }
        }
      }
    }

    // Spatially elevated interactive period inspector (uses XR SpatialElevation in Full Space, clean Surface in 2D)
    AnimatedVisibility(
      visible = selectedBucket != null,
      enter = fadeIn() + expandVertically(),
      exit = fadeOut() + shrinkVertically(),
    ) {
      selectedBucket?.let { bucket ->
        SpatialElevation(elevation = SpatialElevationLevel.Level2) {
          TrendBucketInspectorCard(
            bucket = bucket,
            currency = defaultCurrency,
            onInspectLatest = if (onInspectTransaction != null && bucket.transactions.isNotEmpty()) {
              { onInspectTransaction(bucket.transactions.first()) }
            } else {
              null
            },
            onDismiss = { selectedBucketIndex = null },
          )
        }
      }
    }
  }
}

@Composable
private fun TrendKpiPill(
  title: String,
  amountText: String,
  accent: Color,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.labelSmall,
          color = accent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Text(
        text = amountText,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun LegendDot(label: String, color: Color) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Canvas(modifier = Modifier.size(7.dp)) {
      drawCircle(color = color)
    }
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun TrendBucketInspectorCard(
  bucket: TrendBucket3D,
  currency: CurrencyCode,
  onInspectLatest: (() -> Unit)?,
  onDismiss: () -> Unit,
) {
  val netPositive = bucket.netCents >= 0L
  val netPrefix = if (netPositive) "+" else "-"
  val accent = if (netPositive) EmeraldYield else CoralAlert

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier.fillMaxWidth().testTag("selected_trend_bucket_card"),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = "PERIOD TREND • ${bucket.rangeLabel.uppercase(Locale.US)}",
          style = MaterialTheme.typography.labelSmall,
          color = accent,
        )
        Text(
          text = "In +${formatCents(bucket.incomeCents, currency)}  •  Out -${formatCents(bucket.expenseCents, currency)}",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "Net $netPrefix${formatCents(abs(bucket.netCents), currency)} • ${bucket.incomeCount} deposits, ${bucket.expenseCount} expenses",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (onInspectLatest != null) {
        androidx.compose.material3.TextButton(onClick = onInspectLatest) {
          Text("Inspect")
        }
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Rounded.Close, contentDescription = "Close period trend inspector")
      }
    }
  }
}

private fun rotateTrendVec3(v: TrendVec3, yaw: Float, pitch: Float): TrendVec3 {
  val cosY = cos(yaw)
  val sinY = sin(yaw)
  val x1 = v.x * cosY - v.z * sinY
  val z1 = v.x * sinY + v.z * cosY

  val cosP = cos(pitch)
  val sinP = sin(pitch)
  val y2 = v.y * cosP - z1 * sinP
  val z2 = v.y * sinP + z1 * cosP
  return TrendVec3(x1, y2, z2)
}

private fun projectTrendVec3(
  v: TrendVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
): Offset {
  val r = rotateTrendVec3(v, yaw, pitch)
  val cameraDist = 7.2f
  val perspective = cameraDist / max(1.6f, cameraDist + r.z)
  return Offset(
    x = cx + r.x * scale * perspective,
    y = cy + r.y * scale * perspective,
  )
}

private fun DrawScope.drawTrendFloorAndAxes(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  maxBarCents: Long,
  currency: CurrencyCode,
  gridColor: Color,
  axisColor: Color,
  textMeasurer: TextMeasurer,
  labelColor: Color,
) {
  val floorY = 0.94f
  val minX = -3.1f
  val maxX = 3.1f
  val minZ = -1.4f
  val maxZ = 1.4f

  // Longitudinal lines across time
  listOf(-1.2f, -0.6f, 0f, 0.6f, 1.2f).forEach { z ->
    val p1 = projectTrendVec3(TrendVec3(minX, floorY, z), cx, cy, scale, yaw, pitch)
    val p2 = projectTrendVec3(TrendVec3(maxX, floorY, z), cx, cy, scale, yaw, pitch)
    drawLine(
      color = if (z == 0f) axisColor.copy(alpha = 0.45f) else gridColor,
      start = p1,
      end = p2,
      strokeWidth = if (z == 0f) 1.5f else 1f,
    )
  }

  // Cross time ribs
  var x = -3.0f
  while (x <= 3.01f) {
    val p1 = projectTrendVec3(TrendVec3(x, floorY, minZ), cx, cy, scale, yaw, pitch)
    val p2 = projectTrendVec3(TrendVec3(x, floorY, maxZ), cx, cy, scale, yaw, pitch)
    drawLine(color = gridColor, start = p1, end = p2, strokeWidth = 1f)
    x += 1.0f
  }

  // Left vertical Y-axis spine + scale ticks
  val axisBottom = projectTrendVec3(TrendVec3(minX, floorY, -1.1f), cx, cy, scale, yaw, pitch)
  val axisTop = projectTrendVec3(TrendVec3(minX, -1.18f, -1.1f), cx, cy, scale, yaw, pitch)
  drawLine(color = axisColor, start = axisBottom, end = axisTop, strokeWidth = 1.8f, cap = StrokeCap.Round)

  val tickSteps = listOf(0f to 0L, 0.5f to (maxBarCents / 2L), 1f to maxBarCents)
  tickSteps.forEach { (frac, cents) ->
    val y = floorY - frac * 1.98f
    val tickStart = projectTrendVec3(TrendVec3(minX, y, -1.1f), cx, cy, scale, yaw, pitch)
    val tickEnd = projectTrendVec3(TrendVec3(maxX, y, -1.1f), cx, cy, scale, yaw, pitch)
    if (frac > 0f) {
      drawLine(
        color = gridColor.copy(alpha = 0.45f),
        start = tickStart,
        end = tickEnd,
        strokeWidth = 0.9f,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f),
      )
    }
    val label = formatTrendCompactAmount(cents, currency)
    val measured = textMeasurer.measure(
      text = label,
      style = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 8.sp,
        color = labelColor.copy(alpha = 0.7f),
      ),
    )
    drawText(
      measured,
      topLeft = Offset(
        x = (tickStart.x - measured.size.width - 4f).coerceIn(4f, size.width - measured.size.width - 4f),
        y = (tickStart.y - measured.size.height / 2f).coerceIn(36f, size.height - measured.size.height - 52f),
      ),
    )
  }
}

private fun DrawScope.drawTrend3DPrism(
  center3D: TrendVec3,
  halfW: Float,
  halfH: Float,
  halfD: Float,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  accentColor: Color,
  isSelected: Boolean,
  valueLabel: String?,
  textMeasurer: TextMeasurer,
  labelColor: Color,
): Offset {
  val corners = listOf(
    TrendVec3(center3D.x - halfW, center3D.y - halfH, center3D.z - halfD),
    TrendVec3(center3D.x + halfW, center3D.y - halfH, center3D.z - halfD),
    TrendVec3(center3D.x + halfW, center3D.y + halfH, center3D.z - halfD),
    TrendVec3(center3D.x - halfW, center3D.y + halfH, center3D.z - halfD),
    TrendVec3(center3D.x - halfW, center3D.y - halfH, center3D.z + halfD),
    TrendVec3(center3D.x + halfW, center3D.y - halfH, center3D.z + halfD),
    TrendVec3(center3D.x + halfW, center3D.y + halfH, center3D.z + halfD),
    TrendVec3(center3D.x - halfW, center3D.y + halfH, center3D.z + halfD),
  )
  val rotated = corners.map { rotateTrendVec3(it, yaw, pitch) }
  val projected = corners.map { projectTrendVec3(it, cx, cy, scale, yaw, pitch) }

  val faces = listOf(
    listOf(0, 1, 2, 3) to 0.56f,
    listOf(4, 5, 6, 7) to 0.38f,
    listOf(0, 4, 7, 3) to 0.48f,
    listOf(1, 5, 6, 2) to 0.44f,
    listOf(0, 1, 5, 4) to 0.92f,
    listOf(3, 2, 6, 7) to 0.24f,
  )

  faces
    .sortedByDescending { (indices, _) -> indices.map { rotated[it].z }.average().toFloat() }
    .takeLast(4)
    .forEach { (indices, shade) ->
      val path = Path().apply {
        moveTo(projected[indices[0]].x, projected[indices[0]].y)
        lineTo(projected[indices[1]].x, projected[indices[1]].y)
        lineTo(projected[indices[2]].x, projected[indices[2]].y)
        lineTo(projected[indices[3]].x, projected[indices[3]].y)
        close()
      }
      val fillAlpha = (if (isSelected) 0.65f else 0.40f) * shade
      drawPath(path = path, color = accentColor.copy(alpha = fillAlpha.coerceIn(0.14f, 0.85f)))
      drawPath(
        path = path,
        color = if (isSelected) Color.White else accentColor.copy(alpha = 0.88f),
        style = Stroke(width = if (isSelected) 2.4f else 1.25f),
      )
    }

  if (!valueLabel.isNullOrBlank()) {
    val topPt = projectTrendVec3(
      TrendVec3(center3D.x, center3D.y - halfH - 0.16f, center3D.z),
      cx, cy, scale, yaw, pitch,
    )
    val measured = textMeasurer.measure(
      text = valueLabel,
      style = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 8.sp,
        color = if (isSelected) Color.White else labelColor.copy(alpha = 0.92f),
      ),
    )
    drawText(
      measured,
      topLeft = Offset(
        x = (topPt.x - measured.size.width / 2f).coerceIn(6f, size.width - measured.size.width - 6f),
        y = (topPt.y - measured.size.height / 2f).coerceIn(36f, size.height - measured.size.height - 52f),
      ),
    )
  }

  return projectTrendVec3(center3D, cx, cy, scale, yaw, pitch)
}

private fun formatTrendCompactAmount(cents: Long, currency: CurrencyCode): String {
  val absDollars = abs(cents) / 100.0
  val sign = if (cents < 0L) "-" else ""
  return when {
    absDollars >= 1_000_000.0 -> "$sign${currency.symbol}${"%.1f".format(Locale.US, absDollars / 1_000_000.0)}M"
    absDollars >= 1_000.0 -> "$sign${currency.symbol}${"%.1f".format(Locale.US, absDollars / 1_000.0)}k"
    else -> "$sign${currency.symbol}${"%.0f".format(Locale.US, absDollars)}"
  }
}
