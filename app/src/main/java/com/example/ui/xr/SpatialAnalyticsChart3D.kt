package com.example.ui.xr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.formatCents
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class SpatialChartMode(val label: String) {
  GRAPH("3D Graph"),
  CATEGORIES("Categories"),
  TIMELINE("Timeline"),
  TRENDS("Income/Expense"),
}

enum class ChartNodeKind { CATEGORY, TRANSACTION, DESTINATION }

data class CategoryMetric3D(
  val name: String,
  val totalCents: Long,
  val txCount: Int,
  val shareFraction: Float,
  val color: Color,
)

data class DestinationMetric3D(
  val id: String,
  val label: String,
  val institutionName: String,
  val railLabel: String,
  val accountLast4: String,
  val routedCents: Long,
  val txCount: Int,
  val isPrimary: Boolean,
)

data class TransactionNode3D(
  val tx: BankTransaction,
  val categoryName: String,
  val destinationId: String?,
  val timestampMs: Long,
)

data class SpatialChartDataset(
  val categories: List<CategoryMetric3D>,
  val destinations: List<DestinationMetric3D>,
  val timelineNodes: List<TransactionNode3D>,
  val maxAmountCents: Long,
  val totalVolumeCents: Long,
)

sealed interface SelectedChartNode {
  data class Category(val metric: CategoryMetric3D) : SelectedChartNode
  data class Transaction(val node: TransactionNode3D) : SelectedChartNode
  data class Destination(val metric: DestinationMetric3D) : SelectedChartNode
}

private data class ChartVec3(val x: Float, val y: Float, val z: Float)

private data class ChartHitTarget(
  val key: String,
  val node: SelectedChartNode,
  val screenCenter: Offset,
  val radiusPx: Float,
  val depthOrder: Float,
)

private data class ChartEdge3D(
  val fromKey: String,
  val toKey: String,
  val from: ChartVec3,
  val to: ChartVec3,
  val color: Color,
  val isPending: Boolean,
  val phaseOffset: Float,
)

private val CATEGORY_PALETTE = listOf(
  ElectricCyan,
  VaultGold,
  EmeraldYield,
  VioletEscrow,
  CoralAlert,
)

fun buildSpatialChartDataset(
  transactions: List<BankTransaction>,
  destinations: List<PayoutDestination>,
): SpatialChartDataset {
  val activeTxs = transactions
    .filter { it.statusEnum != TransactionStatus.CANCELLED }
    .sortedBy { it.createdAt?.toDate()?.time ?: 0L }

  val totalVolume = activeTxs.sumOf { it.amountCents }.coerceAtLeast(1L)

  // Group into top 4 categories + "Other" if > 5 distinct categories
  val rawGroups = activeTxs
    .groupBy { it.category.trim().ifBlank { it.txTypeEnum.label } }
    .map { (cat, list) -> Triple(cat, list.sumOf { it.amountCents }, list.size) }
    .sortedByDescending { it.second }

  val compactGroups = if (rawGroups.size <= 5) {
    rawGroups
  } else {
    val top4 = rawGroups.take(4)
    val rest = rawGroups.drop(4)
    top4 + Triple(
      "Other",
      rest.sumOf { it.second },
      rest.sumOf { it.third },
    )
  }

  val topCategoryNames = compactGroups.map { it.first }.toSet()
  val categories = compactGroups.mapIndexed { idx, (name, cents, count) ->
    CategoryMetric3D(
      name = name,
      totalCents = cents,
      txCount = count,
      shareFraction = (cents.toFloat() / totalVolume.toFloat()).coerceIn(0.05f, 1f),
      color = CATEGORY_PALETTE[idx % CATEGORY_PALETTE.size],
    )
  }

  val destinationMetrics = destinations.take(6).map { dest ->
    val matching = activeTxs.filter { it.destinationId == dest.id }
    DestinationMetric3D(
      id = dest.id,
      label = dest.label,
      institutionName = dest.institutionName,
      railLabel = dest.railEnum.name,
      accountLast4 = dest.accountLast4,
      routedCents = matching.sumOf { it.amountCents },
      txCount = matching.size,
      isPrimary = dest.primaryDefault,
    )
  }

  val timelineNodes = activeTxs.takeLast(12).mapIndexed { idx, tx ->
    val rawCat = tx.category.trim().ifBlank { tx.txTypeEnum.label }
    val resolvedCat = if (rawCat in topCategoryNames || rawGroups.size <= 5) rawCat else "Other"
    TransactionNode3D(
      tx = tx,
      categoryName = resolvedCat,
      destinationId = tx.destinationId,
      timestampMs = tx.createdAt?.toDate()?.time ?: (idx * 60_000L),
    )
  }

  val maxAmount = activeTxs.maxOfOrNull { it.amountCents }?.coerceAtLeast(1L) ?: 1L
  return SpatialChartDataset(
    categories = categories,
    destinations = destinationMetrics,
    timelineNodes = timelineNodes,
    maxAmountCents = maxAmount,
    totalVolumeCents = if (activeTxs.isEmpty()) 0L else totalVolume,
  )
}

@Composable
fun SpatialAnalyticsChart3D(
  transactions: List<BankTransaction>,
  destinations: List<PayoutDestination>,
  defaultCurrency: CurrencyCode = CurrencyCode.USD,
  isSpatialSessionActive: Boolean = false,
  onSelectCategoryFilter: ((String?) -> Unit)? = null,
  onSelectTransaction: ((BankTransaction) -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val dataset = remember(transactions, destinations) {
    buildSpatialChartDataset(transactions = transactions, destinations = destinations)
  }

  var chartMode by remember { mutableStateOf(SpatialChartMode.GRAPH) }
  var yawRad by remember { mutableFloatStateOf(-0.42f) }
  var pitchRad by remember { mutableFloatStateOf(0.40f) }
  var zoomScale by remember { mutableFloatStateOf(1.0f) }
  var selectedNode by remember { mutableStateOf<SelectedChartNode?>(null) }
  var projectedTargets by remember { mutableStateOf<List<ChartHitTarget>>(emptyList()) }
  val textMeasurer = rememberTextMeasurer()

  // Clear stale selection if underlying dataset changes away from it
  LaunchedEffect(dataset) {
    when (val sel = selectedNode) {
      is SelectedChartNode.Category -> {
        if (dataset.categories.none { it.name == sel.metric.name }) selectedNode = null
      }
      is SelectedChartNode.Transaction -> {
        if (dataset.timelineNodes.none { it.tx.id == sel.node.tx.id }) selectedNode = null
      }
      is SelectedChartNode.Destination -> {
        if (dataset.destinations.none { it.id == sel.metric.id }) selectedNode = null
      }
      null -> Unit
    }
  }

  val infiniteTransition = rememberInfiniteTransition(label = "xr_chart_pulse")
  val pulsePhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 4800, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "chart_pulse_phase",
  )

  val surfaceColor = MaterialTheme.colorScheme.surface
  val backgroundColor = MaterialTheme.colorScheme.background
  val primaryColor = MaterialTheme.colorScheme.primary
  val outlineColor = MaterialTheme.colorScheme.outline
  val labelTextColor = MaterialTheme.colorScheme.onBackground

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("spatial_analytics_chart_3d"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (chartMode == SpatialChartMode.TRENDS) {
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        SpatialChartMode.entries.forEach { mode ->
          FilterChip(
            selected = chartMode == mode,
            onClick = { chartMode = mode },
            leadingIcon = if (mode == SpatialChartMode.TIMELINE) {
              { Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(14.dp)) }
            } else {
              null
            },
            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
            modifier = Modifier.testTag("chart_mode_${mode.name.lowercase()}"),
          )
        }
      }
      SpatialIncomeExpenseTrendChart3D(
        transactions = transactions,
        defaultCurrency = defaultCurrency,
        isSpatialSessionActive = isSpatialSessionActive,
        onInspectTransaction = onSelectTransaction,
      )
      return@Column
    }

    Surface(
      shape = MaterialTheme.shapes.large,
      color = surfaceColor,
      border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.32f)),
      modifier = Modifier
        .fillMaxWidth()
        .height(312.dp),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
              detectTransformGestures { _, pan, zoom, _ ->
                yawRad += pan.x * 0.0075f
                pitchRad = (pitchRad + pan.y * 0.0055f).coerceIn(-0.85f, 1.15f)
                if (zoom != 1f) {
                  zoomScale = (zoomScale * zoom).coerceIn(0.65f, 1.85f)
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
                selectedNode = if (hit?.node == selectedNode) null else hit?.node
                if (hit?.node is SelectedChartNode.Category) {
                  onSelectCategoryFilter?.invoke(hit.node.metric.name)
                } else if (hit == null) {
                  onSelectCategoryFilter?.invoke(null)
                }
              }
            },
        ) {
          drawRect(
            brush = Brush.radialGradient(
              colors = listOf(
                primaryColor.copy(alpha = if (isSpatialSessionActive) 0.22f else 0.14f),
                backgroundColor,
              ),
              center = Offset(size.width * 0.5f, size.height * 0.48f),
              radius = max(size.width, size.height) * 0.8f,
            ),
          )

          val cx = size.width * 0.5f
          val cy = size.height * 0.56f
          val scale = min(size.width, size.height) * 0.20f * zoomScale

          drawChartFloorPlane(
            cx = cx,
            cy = cy,
            scale = scale,
            yaw = yawRad,
            pitch = pitchRad,
            gridColor = outlineColor.copy(alpha = 0.42f),
            axisColor = primaryColor.copy(alpha = 0.5f),
          )

          val hitCollector = mutableListOf<ChartHitTarget>()

          if (dataset.categories.isEmpty() && dataset.destinations.isEmpty() && dataset.timelineNodes.isEmpty()) {
            drawEmpty3DAxisScaffold(
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = yawRad + sin(pulsePhase) * 0.08f,
              pitch = pitchRad,
              color = primaryColor.copy(alpha = 0.55f),
            )
            projectedTargets = emptyList()
            return@Canvas
          }

          val catCoords = mutableMapOf<String, ChartVec3>()
          val destCoords = mutableMapOf<String, ChartVec3>()
          val txCoords = mutableMapOf<String, ChartVec3>()
          val selectedKey = nodeKey(selectedNode)

          // Compute 3D node positions based on active lens
          val catCount = max(1, dataset.categories.size)
          val catSpacing = if (chartMode == SpatialChartMode.CATEGORIES) 1.45f else 1.38f
          val catStartX = -((catCount - 1) * catSpacing) / 2f
          val catZ = if (chartMode == SpatialChartMode.CATEGORIES) 0f else -1.55f

          dataset.categories.forEachIndexed { idx, cat ->
            val x = catStartX + idx * catSpacing
            val barH = 0.35f + cat.shareFraction * 1.65f
            val center = ChartVec3(x = x, y = 0.95f - (barH / 2f), z = catZ)
            catCoords["cat:${cat.name}"] = center
          }

          val destCount = max(1, dataset.destinations.size)
          val destRadius = if (chartMode == SpatialChartMode.TIMELINE) 2.75f else 2.85f
          val destZBase = if (chartMode == SpatialChartMode.TIMELINE) 1.5f else 1.3f

          dataset.destinations.forEachIndexed { idx, dest ->
            val angle = if (destCount == 1) 0.0 else (-0.42 * PI) + (idx.toDouble() / (destCount - 1)) * (0.84 * PI)
            val x = (sin(angle) * destRadius).toFloat()
            val z = (cos(angle) * 0.95f + destZBase).toFloat()
            val y = -0.15f + cos(pulsePhase + idx * 0.8f) * 0.05f
            destCoords["dst:${dest.id}"] = ChartVec3(x = x, y = y, z = z)
          }

          val txCount = max(1, dataset.timelineNodes.size)
          val txSpan = 4.2f
          val txStartX = if (txCount == 1) 0f else -txSpan / 2f
          val txStep = if (txCount == 1) 0f else txSpan / (txCount - 1)

          dataset.timelineNodes.forEachIndexed { idx, node ->
            val ratio = (node.tx.amountCents.toFloat() / dataset.maxAmountCents.toFloat()).coerceIn(0.12f, 1f)
            val x = txStartX + idx * txStep
            val y = 0.72f - ratio * 1.48f
            val z = when (chartMode) {
              SpatialChartMode.TIMELINE -> {
                val destIdx = dataset.destinations.indexOfFirst { it.id == node.destinationId }
                if (destIdx >= 0) -0.9f + (destIdx.toFloat() / max(1, destCount - 1)) * 1.8f else 0f
              }
              else -> ((idx % 3) - 1) * 0.28f
            }
            txCoords["tx:${node.tx.id}"] = ChartVec3(x = x, y = y, z = z)
          }

          // Collect 3D topological edges linking transactions -> categories & destinations
          val edges = mutableListOf<ChartEdge3D>()
          if (chartMode == SpatialChartMode.GRAPH || chartMode == SpatialChartMode.TIMELINE) {
            dataset.timelineNodes.forEachIndexed { idx, node ->
              val txKey = "tx:${node.tx.id}"
              val txPos = txCoords[txKey] ?: return@forEachIndexed
              val isPending = node.tx.statusEnum == TransactionStatus.PENDING
              val edgeColor = when (node.tx.txTypeEnum) {
                TransactionType.DEPOSIT -> ElectricCyan
                TransactionType.BLOCK_TRANSFER -> VioletEscrow
                TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT ->
                  if (isPending) VaultGold else EmeraldYield
              }

              if (chartMode == SpatialChartMode.GRAPH) {
                val catKey = "cat:${node.categoryName}"
                catCoords[catKey]?.let { catPos ->
                  edges += ChartEdge3D(
                    fromKey = catKey,
                    toKey = txKey,
                    from = catPos,
                    to = txPos,
                    color = edgeColor,
                    isPending = isPending,
                    phaseOffset = idx * 0.13f,
                  )
                }
              }

              val dstKey = node.destinationId?.let { "dst:$it" }
              if (dstKey != null) {
                destCoords[dstKey]?.let { dstPos ->
                  edges += ChartEdge3D(
                    fromKey = txKey,
                    toKey = dstKey,
                    from = txPos,
                    to = dstPos,
                    color = if (isPending) VaultGold else EmeraldYield,
                    isPending = isPending,
                    phaseOffset = idx * 0.19f,
                  )
                }
              }
            }
          }

          // Draw edges first (back-to-front visual hierarchy)
          edges.forEach { edge ->
            val highlighted = selectedKey == null || selectedKey == edge.fromKey || selectedKey == edge.toKey
            val progress = ((pulsePhase / (2f * PI.toFloat())) + edge.phaseOffset) % 1f
            drawChartEdge3D(
              from3D = edge.from,
              to3D = edge.to,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = yawRad,
              pitch = pitchRad,
              color = edge.color,
              alphaMultiplier = if (highlighted) 1f else 0.18f,
              pulseProgress = progress,
              isPending = edge.isPending,
            )
          }

          // Draw 3D Timeline Ribbon connecting chronological transactions
          if (chartMode != SpatialChartMode.CATEGORIES && dataset.timelineNodes.size >= 2) {
            val spinePoints = dataset.timelineNodes.mapNotNull { node ->
              txCoords["tx:${node.tx.id}"]?.let { projectChartVec3(it, cx, cy, scale, yawRad, pitchRad) }
            }
            if (spinePoints.size >= 2) {
              val spinePath = Path().apply {
                moveTo(spinePoints.first().x, spinePoints.first().y)
                spinePoints.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
              }
              drawPath(
                path = spinePath,
                color = ElectricCyan.copy(alpha = 0.65f),
                style = Stroke(width = 2.6f, cap = StrokeCap.Round),
              )
            }
          }

          // Draw 3D Category Prisms
          if (chartMode == SpatialChartMode.GRAPH || chartMode == SpatialChartMode.CATEGORIES) {
            val catDrawItems = dataset.categories.mapNotNull { cat ->
              val key = "cat:${cat.name}"
              val center = catCoords[key] ?: return@mapNotNull null
              val rot = rotateChartVec3(center, yawRad, pitchRad)
              Triple(cat, center, rot.z)
            }.sortedByDescending { it.third }

            catDrawItems.forEach { (cat, center, depth) ->
              val barH = 0.35f + cat.shareFraction * 1.65f
              val isSel = (selectedNode as? SelectedChartNode.Category)?.metric?.name == cat.name
              val screenCenter = draw3DCategoryPrism(
                center3D = center,
                halfW = 0.34f,
                halfH = barH / 2f,
                halfD = 0.34f,
                cx = cx,
                cy = cy,
                scale = scale,
                yaw = yawRad,
                pitch = pitchRad,
                accentColor = cat.color,
                isSelected = isSel,
                label = cat.name.take(10),
                valueLabel = formatCompactAmount(cat.totalCents, defaultCurrency),
                textMeasurer = textMeasurer,
                labelColor = labelTextColor,
              )
              hitCollector += ChartHitTarget(
                key = "cat:${cat.name}",
                node = SelectedChartNode.Category(cat),
                screenCenter = screenCenter,
                radiusPx = scale * 0.56f,
                depthOrder = depth,
              )
            }
          }

          // Draw 3D Transaction History Nodes
          if (chartMode == SpatialChartMode.GRAPH || chartMode == SpatialChartMode.TIMELINE) {
            val txDrawItems = dataset.timelineNodes.mapNotNull { node ->
              val key = "tx:${node.tx.id}"
              val center = txCoords[key] ?: return@mapNotNull null
              val rot = rotateChartVec3(center, yawRad, pitchRad)
              Triple(node, center, rot.z)
            }.sortedByDescending { it.third }

            txDrawItems.forEach { (node, center, depth) ->
              val isSel = (selectedNode as? SelectedChartNode.Transaction)?.node?.tx?.id == node.tx.id
              val nodeColor = when {
                node.tx.statusEnum == TransactionStatus.PENDING -> VaultGold
                node.tx.txTypeEnum == TransactionType.DEPOSIT -> ElectricCyan
                node.tx.txTypeEnum == TransactionType.BLOCK_TRANSFER -> VioletEscrow
                else -> EmeraldYield
              }
              val amountRatio = (node.tx.amountCents.toFloat() / dataset.maxAmountCents.toFloat()).coerceIn(0.2f, 1f)
              val screenCenter = draw3DTransactionBeacon(
                center3D = center,
                cx = cx,
                cy = cy,
                scale = scale,
                yaw = yawRad,
                pitch = pitchRad,
                color = nodeColor,
                radius = 9f + amountRatio * 9f,
                isSelected = isSel,
                label = formatCompactAmount(node.tx.amountCents, node.tx.currencyEnum),
                textMeasurer = textMeasurer,
                labelColor = labelTextColor,
                showLabel = isSel || chartMode == SpatialChartMode.TIMELINE,
              )
              hitCollector += ChartHitTarget(
                key = "tx:${node.tx.id}",
                node = SelectedChartNode.Transaction(node),
                screenCenter = screenCenter,
                radiusPx = scale * 0.44f,
                depthOrder = depth,
              )
            }
          }

          // Draw 3D Payout Destination Beacons
          if (chartMode == SpatialChartMode.GRAPH || chartMode == SpatialChartMode.TIMELINE) {
            val dstDrawItems = dataset.destinations.mapNotNull { dst ->
              val key = "dst:${dst.id}"
              val center = destCoords[key] ?: return@mapNotNull null
              val rot = rotateChartVec3(center, yawRad, pitchRad)
              Triple(dst, center, rot.z)
            }.sortedByDescending { it.third }

            dstDrawItems.forEach { (dst, center, depth) ->
              val isSel = (selectedNode as? SelectedChartNode.Destination)?.metric?.id == dst.id
              val screenCenter = draw3DDestinationDiamond(
                center3D = center,
                cx = cx,
                cy = cy,
                scale = scale,
                yaw = yawRad,
                pitch = pitchRad,
                color = if (dst.isPrimary) VaultGold else EmeraldYield,
                isSelected = isSel,
                label = "${dst.institutionName.take(9)} ••${dst.accountLast4}",
                textMeasurer = textMeasurer,
                labelColor = labelTextColor,
              )
              hitCollector += ChartHitTarget(
                key = "dst:${dst.id}",
                node = SelectedChartNode.Destination(dst),
                screenCenter = screenCenter,
                radiusPx = scale * 0.56f,
                depthOrder = depth,
              )
            }
          }

          projectedTargets = hitCollector
        }

        // Top HUD: OpenXR Badge + Camera Zoom/Reset Controls
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            shape = CircleShape,
            color = backgroundColor.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = if (isSpatialSessionActive) Icons.Rounded.ViewInAr else Icons.Rounded.Hub,
                contentDescription = null,
                tint = primaryColor,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = if (isSpatialSessionActive) "OPENXR 3D GRAPH" else "SPATIAL ANALYTICS 3D",
                style = MaterialTheme.typography.labelSmall,
                color = primaryColor,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            IconButton(
              onClick = { zoomScale = (zoomScale - 0.18f).coerceAtLeast(0.65f) },
              modifier = Modifier.size(48.dp).testTag("chart_zoom_out_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Remove,
                  contentDescription = "Zoom out 3D graph",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
            IconButton(
              onClick = { zoomScale = (zoomScale + 0.18f).coerceAtMost(1.85f) },
              modifier = Modifier.size(48.dp).testTag("chart_zoom_in_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Add,
                  contentDescription = "Zoom in 3D graph",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
            IconButton(
              onClick = {
                yawRad = -0.42f
                pitchRad = 0.40f
                zoomScale = 1.0f
              },
              modifier = Modifier.size(48.dp).testTag("chart_reset_camera_button"),
            ) {
              Surface(
                shape = CircleShape,
                color = backgroundColor.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.45f)),
              ) {
                Icon(
                  imageVector = Icons.Rounded.CenterFocusStrong,
                  contentDescription = "Reset 3D chart camera",
                  tint = labelTextColor,
                  modifier = Modifier.padding(7.dp).size(16.dp),
                )
              }
            }
          }
        }

        // Bottom Lens Switcher & Legend Hint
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
          ) {
            SpatialChartMode.entries.forEach { mode ->
              FilterChip(
                selected = chartMode == mode,
                onClick = { chartMode = mode },
                leadingIcon = if (mode == SpatialChartMode.TIMELINE) {
                  { Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else {
                  null
                },
                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chart_mode_${mode.name.lowercase()}"),
              )
            }
          }
          Text(
            text = if (dataset.timelineNodes.isEmpty()) {
              "Record transactions or load Starter Vault to populate 3D telemetry"
            } else {
              "Orbit or pinch-zoom 3D graph • Tap categories, transactions, or payout beacons"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    // Interactive Node Telemetry Inspector Card
    AnimatedVisibility(
      visible = selectedNode != null,
      enter = fadeIn() + expandVertically(),
      exit = fadeOut() + shrinkVertically(),
    ) {
      selectedNode?.let { node ->
        SelectedNodeInspectorCard(
          node = node,
          defaultCurrency = defaultCurrency,
          onInspectTransaction = onSelectTransaction,
          onClearSelection = {
            selectedNode = null
            onSelectCategoryFilter?.invoke(null)
          },
        )
      }
    }
  }
}

@Composable
private fun SelectedNodeInspectorCard(
  node: SelectedChartNode,
  defaultCurrency: CurrencyCode,
  onInspectTransaction: ((BankTransaction) -> Unit)?,
  onClearSelection: () -> Unit,
) {
  val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

  val (badge, title, detail, accent) = when (node) {
    is SelectedChartNode.Category -> QuadInfo(
      badge = "SPENDING CATEGORY",
      title = node.metric.name,
      detail = "${formatCents(node.metric.totalCents, defaultCurrency)} • ${node.metric.txCount} tx (${(node.metric.shareFraction * 100).toInt()}% share)",
      accent = node.metric.color,
    )
    is SelectedChartNode.Transaction -> {
      val dateText = dateFormatter.format(node.node.tx.createdAt?.toDate() ?: Date())
      val destSuffix = node.node.tx.destinationLabel?.let { " → $it" }.orEmpty()
      QuadInfo(
        badge = "${node.node.tx.txTypeEnum.label.uppercase()} • ${node.node.tx.statusEnum.label.uppercase()}",
        title = "${node.node.tx.title} (${formatCents(node.node.tx.amountCents, node.node.tx.currencyEnum)})",
        detail = "${node.node.categoryName}$destSuffix • $dateText",
        accent = if (node.node.tx.statusEnum == TransactionStatus.PENDING) VaultGold else ElectricCyan,
      )
    }
    is SelectedChartNode.Destination -> QuadInfo(
      badge = "PAYOUT DESTINATION (${node.metric.railLabel})",
      title = "${node.metric.label} •••• ${node.metric.accountLast4}",
      detail = "${node.metric.institutionName} • ${formatCents(node.metric.routedCents, defaultCurrency)} across ${node.metric.txCount} payouts",
      accent = if (node.metric.isPrimary) VaultGold else EmeraldYield,
    )
  }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier.fillMaxWidth().testTag("selected_chart_node_card"),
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
        Text(text = badge, style = MaterialTheme.typography.labelSmall, color = accent)
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = detail,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (node is SelectedChartNode.Transaction && onInspectTransaction != null) {
        TextButton(onClick = { onInspectTransaction(node.node.tx) }) {
          Text("Details")
        }
      }
      IconButton(onClick = onClearSelection, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Rounded.Close, contentDescription = "Clear 3D selection")
      }
    }
  }
}

private data class QuadInfo(
  val badge: String,
  val title: String,
  val detail: String,
  val accent: Color,
)

private fun nodeKey(node: SelectedChartNode?): String? = when (node) {
  is SelectedChartNode.Category -> "cat:${node.metric.name}"
  is SelectedChartNode.Transaction -> "tx:${node.node.tx.id}"
  is SelectedChartNode.Destination -> "dst:${node.metric.id}"
  null -> null
}

private fun rotateChartVec3(v: ChartVec3, yaw: Float, pitch: Float): ChartVec3 {
  val cosY = cos(yaw)
  val sinY = sin(yaw)
  val x1 = v.x * cosY - v.z * sinY
  val z1 = v.x * sinY + v.z * cosY

  val cosP = cos(pitch)
  val sinP = sin(pitch)
  val y2 = v.y * cosP - z1 * sinP
  val z2 = v.y * sinP + z1 * cosP
  return ChartVec3(x1, y2, z2)
}

private fun projectChartVec3(
  v: ChartVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
): Offset {
  val r = rotateChartVec3(v, yaw, pitch)
  val cameraDist = 7.0f
  val perspective = cameraDist / max(1.6f, cameraDist + r.z)
  return Offset(
    x = cx + r.x * scale * perspective,
    y = cy + r.y * scale * perspective,
  )
}

private fun DrawScope.drawChartFloorPlane(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  gridColor: Color,
  axisColor: Color,
) {
  val floorY = 0.98f
  val extent = 3.6f
  val step = 0.9f
  var v = -extent
  while (v <= extent + 0.01f) {
    val p1 = projectChartVec3(ChartVec3(v, floorY, -extent), cx, cy, scale, yaw, pitch)
    val p2 = projectChartVec3(ChartVec3(v, floorY, extent), cx, cy, scale, yaw, pitch)
    drawLine(color = gridColor, start = p1, end = p2, strokeWidth = 1f)

    val p3 = projectChartVec3(ChartVec3(-extent, floorY, v), cx, cy, scale, yaw, pitch)
    val p4 = projectChartVec3(ChartVec3(extent, floorY, v), cx, cy, scale, yaw, pitch)
    drawLine(color = gridColor, start = p3, end = p4, strokeWidth = 1f)
    v += step
  }

  // Vertical Y-axis spine at origin
  val axisBottom = projectChartVec3(ChartVec3(-extent, floorY, -extent), cx, cy, scale, yaw, pitch)
  val axisTop = projectChartVec3(ChartVec3(-extent, -1.25f, -extent), cx, cy, scale, yaw, pitch)
  drawLine(color = axisColor, start = axisBottom, end = axisTop, strokeWidth = 1.8f, cap = StrokeCap.Round)
}

private fun DrawScope.drawEmpty3DAxisScaffold(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
) {
  val pts = listOf(
    ChartVec3(-1.4f, 0.5f, 0f),
    ChartVec3(-0.5f, -0.1f, -0.3f),
    ChartVec3(0.4f, -0.55f, 0.2f),
    ChartVec3(1.4f, 0.05f, 0.5f),
  ).map { projectChartVec3(it, cx, cy, scale, yaw, pitch) }
  for (i in 0 until pts.size - 1) {
    drawLine(
      color = color,
      start = pts[i],
      end = pts[i + 1],
      strokeWidth = 2.4f,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
    )
    drawCircle(color = color, radius = 6f, center = pts[i])
  }
  drawCircle(color = color, radius = 6f, center = pts.last())
}

private fun DrawScope.drawChartEdge3D(
  from3D: ChartVec3,
  to3D: ChartVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
  alphaMultiplier: Float,
  pulseProgress: Float,
  isPending: Boolean,
) {
  val start = projectChartVec3(from3D, cx, cy, scale, yaw, pitch)
  val end = projectChartVec3(to3D, cx, cy, scale, yaw, pitch)
  val ctrl3D = ChartVec3(
    x = (from3D.x + to3D.x) * 0.5f,
    y = min(from3D.y, to3D.y) - 0.55f,
    z = (from3D.z + to3D.z) * 0.5f,
  )
  val control = projectChartVec3(ctrl3D, cx, cy, scale, yaw, pitch)
  val path = Path().apply {
    moveTo(start.x, start.y)
    quadraticTo(control.x, control.y, end.x, end.y)
  }
  drawPath(
    path = path,
    color = color.copy(alpha = (if (isPending) 0.48f else 0.35f) * alphaMultiplier),
    style = Stroke(
      width = 1.6f * alphaMultiplier.coerceAtLeast(0.7f),
      cap = StrokeCap.Round,
      pathEffect = if (isPending) PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) else null,
    ),
  )

  if (alphaMultiplier > 0.5f) {
    val oneMinusT = 1f - pulseProgress
    val px = oneMinusT * oneMinusT * start.x + 2 * oneMinusT * pulseProgress * control.x + pulseProgress * pulseProgress * end.x
    val py = oneMinusT * oneMinusT * start.y + 2 * oneMinusT * pulseProgress * control.y + pulseProgress * pulseProgress * end.y
    drawCircle(color = color.copy(alpha = 0.85f), radius = 3.2f, center = Offset(px, py))
  }
}

private fun DrawScope.draw3DCategoryPrism(
  center3D: ChartVec3,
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
  label: String,
  valueLabel: String,
  textMeasurer: TextMeasurer,
  labelColor: Color,
): Offset {
  val corners = listOf(
    ChartVec3(center3D.x - halfW, center3D.y - halfH, center3D.z - halfD),
    ChartVec3(center3D.x + halfW, center3D.y - halfH, center3D.z - halfD),
    ChartVec3(center3D.x + halfW, center3D.y + halfH, center3D.z - halfD),
    ChartVec3(center3D.x - halfW, center3D.y + halfH, center3D.z - halfD),
    ChartVec3(center3D.x - halfW, center3D.y - halfH, center3D.z + halfD),
    ChartVec3(center3D.x + halfW, center3D.y - halfH, center3D.z + halfD),
    ChartVec3(center3D.x + halfW, center3D.y + halfH, center3D.z + halfD),
    ChartVec3(center3D.x - halfW, center3D.y + halfH, center3D.z + halfD),
  )
  val rotated = corners.map { rotateChartVec3(it, yaw, pitch) }
  val projected = corners.map { projectChartVec3(it, cx, cy, scale, yaw, pitch) }

  val faces = listOf(
    listOf(0, 1, 2, 3) to 0.58f,
    listOf(4, 5, 6, 7) to 0.36f,
    listOf(0, 4, 7, 3) to 0.48f,
    listOf(1, 5, 6, 2) to 0.44f,
    listOf(0, 1, 5, 4) to 0.90f,
    listOf(3, 2, 6, 7) to 0.25f,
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
      val fillAlpha = (if (isSelected) 0.58f else 0.36f) * shade
      drawPath(path = path, color = accentColor.copy(alpha = fillAlpha.coerceIn(0.12f, 0.78f)))
      drawPath(
        path = path,
        color = if (isSelected) Color.White else accentColor.copy(alpha = 0.85f),
        style = Stroke(width = if (isSelected) 2.6f else 1.4f),
      )
    }

  val topPt = projectChartVec3(ChartVec3(center3D.x, center3D.y - halfH - 0.2f, center3D.z), cx, cy, scale, yaw, pitch)
  val textToShow = if (isSelected) "$label $valueLabel" else valueLabel
  val measured = textMeasurer.measure(
    text = textToShow,
    style = TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 9.sp,
      color = if (isSelected) Color.White else labelColor.copy(alpha = 0.92f),
    ),
  )
  drawText(
    measured,
    topLeft = Offset(
      x = (topPt.x - measured.size.width / 2f).coerceIn(8f, size.width - measured.size.width - 8f),
      y = (topPt.y - measured.size.height / 2f).coerceIn(36f, size.height - measured.size.height - 54f),
    ),
  )

  return projectChartVec3(center3D, cx, cy, scale, yaw, pitch)
}

private fun DrawScope.draw3DTransactionBeacon(
  center3D: ChartVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
  radius: Float,
  isSelected: Boolean,
  label: String,
  textMeasurer: TextMeasurer,
  labelColor: Color,
  showLabel: Boolean,
): Offset {
  val center = projectChartVec3(center3D, cx, cy, scale, yaw, pitch)
  val floorDrop = projectChartVec3(ChartVec3(center3D.x, 0.98f, center3D.z), cx, cy, scale, yaw, pitch)

  drawLine(
    color = color.copy(alpha = if (isSelected) 0.6f else 0.22f),
    start = center,
    end = floorDrop,
    strokeWidth = 1.2f,
    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f),
  )
  drawCircle(color = color.copy(alpha = if (isSelected) 0.42f else 0.22f), radius = radius + 5f, center = center)
  drawCircle(
    color = if (isSelected) Color.White else color,
    radius = if (isSelected) radius + 1.5f else radius * 0.65f,
    center = center,
  )

  if (showLabel) {
    val measured = textMeasurer.measure(
      text = label,
      style = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 8.sp,
        color = if (isSelected) Color.White else labelColor.copy(alpha = 0.85f),
      ),
    )
    drawText(
      measured,
      topLeft = Offset(
        x = (center.x - measured.size.width / 2f).coerceIn(8f, size.width - measured.size.width - 8f),
        y = (center.y - radius - 14f).coerceIn(36f, size.height - measured.size.height - 54f),
      ),
    )
  }
  return center
}

private fun DrawScope.draw3DDestinationDiamond(
  center3D: ChartVec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
  isSelected: Boolean,
  label: String,
  textMeasurer: TextMeasurer,
  labelColor: Color,
): Offset {
  val r = if (isSelected) 0.34f else 0.25f
  val top = projectChartVec3(ChartVec3(center3D.x, center3D.y - r, center3D.z), cx, cy, scale, yaw, pitch)
  val bottom = projectChartVec3(ChartVec3(center3D.x, center3D.y + r, center3D.z), cx, cy, scale, yaw, pitch)
  val left = projectChartVec3(ChartVec3(center3D.x - r, center3D.y, center3D.z), cx, cy, scale, yaw, pitch)
  val right = projectChartVec3(ChartVec3(center3D.x + r, center3D.y, center3D.z), cx, cy, scale, yaw, pitch)

  val diamond = Path().apply {
    moveTo(top.x, top.y)
    lineTo(right.x, right.y)
    lineTo(bottom.x, bottom.y)
    lineTo(left.x, left.y)
    close()
  }
  drawPath(path = diamond, color = color.copy(alpha = if (isSelected) 0.55f else 0.30f))
  drawPath(
    path = diamond,
    color = if (isSelected) Color.White else color,
    style = Stroke(width = if (isSelected) 2.5f else 1.8f),
  )

  val screen = projectChartVec3(center3D, cx, cy, scale, yaw, pitch)
  val measured = textMeasurer.measure(
    text = label,
    style = TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 8.sp,
      color = if (isSelected) Color.White else labelColor.copy(alpha = 0.9f),
    ),
  )
  drawText(
    measured,
    topLeft = Offset(
      x = (screen.x - measured.size.width / 2f).coerceIn(8f, size.width - measured.size.width - 8f),
      y = (bottom.y + 4f).coerceIn(36f, size.height - measured.size.height - 54f),
    ),
  )
  return screen
}

private fun formatCompactAmount(cents: Long, currency: CurrencyCode): String {
  val absDollars = cents / 100.0
  return when {
    absDollars >= 1_000_000.0 -> "${currency.symbol}${"%.1f".format(Locale.US, absDollars / 1_000_000.0)}M"
    absDollars >= 1_000.0 -> "${currency.symbol}${"%.1f".format(Locale.US, absDollars / 1_000.0)}k"
    else -> "${currency.symbol}${"%.0f".format(Locale.US, absDollars)}"
  }
}
