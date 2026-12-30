package com.example.ui.xr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.audio.SpatialAudioSynthesizer
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockSpendingHealth
import com.example.data.model.BlockStatus
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SpendingCapStatus
import com.example.data.model.formatCents
import androidx.compose.ui.geometry.Size
import com.example.data.network.FxCurrencyNodeSummary
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.IngAccount
import com.example.data.network.IngBalance
import com.example.data.network.IngBalanceType
import com.example.data.network.StripeAnalyticsResponse
import com.example.data.network.buildCurrencyNodeSummaries
import com.example.data.network.currencyDisplaySymbol
import com.example.ui.components.FxTrendSparklineCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class CockpitLayer(val label: String) {
  BLOCKS_AND_RAILS("Blocks & Rails"),
  REVENUE_PAYOUT_FLOWS("Flow Nodes"),
  FX_CURRENCY_SPHERES("FX Spheres"),
  ING_LIVE_NODES("ING Live"),
  GROWTH_CURVE("Growth"),
  CASHFLOW_RUNWAY("90d Runway"),
  CASHFLOW_TRENDS("Cashflow"),
  ANALYTICS_NET("Network"),
  FLOOR_GRID("Grid"),
}

enum class CockpitCameraPreset(
  val label: String,
  val yaw: Float,
  val pitch: Float,
  val zoom: Float,
) {
  OVERVIEW("Overview", -0.44f, 0.38f, 1.0f),
  GROWTH("Growth", -0.14f, 0.24f, 1.12f),
  CASHFLOW("Cashflow", 0.50f, 0.30f, 1.06f),
  TOP_DOWN("Top-Down", 0.0f, 1.16f, 0.96f),
}

private enum class CockpitHitKind { BLOCK, DESTINATION, MILESTONE, CATEGORY, ING_NODE, APPROVAL_HALO, CURRENCY_SPHERE, FLOW_NODE }

private data class CockpitHitTarget(
  val kind: CockpitHitKind,
  val id: String,
  val index: Int,
  val center: Offset,
  val radiusPx: Float,
  val depth: Float,
)

@Composable
fun SpatialCockpit3DView(
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  transactions: List<BankTransaction>,
  defaultCurrency: CurrencyCode,
  selectedBlockId: String?,
  selectedDestinationId: String?,
  spatialGridEnabled: Boolean,
  isSpatialSessionActive: Boolean,
  onSelectBlock: (String?) -> Unit,
  onSelectDestination: (String?) -> Unit,
  onConfigureBlock: (BankingBlock) -> Unit = {},
  onCreateBlock: () -> Unit = {},
  onOpenPayoutForDestination: (PayoutDestination) -> Unit = {},
  onOpenScheduleDialog: () -> Unit = {},
  ingAccounts: List<IngAccount> = emptyList(),
  ingBalances: List<IngBalance> = emptyList(),
  selectedIngAccountId: String? = null,
  pendingApprovalCount: Int = 0,
  pendingApprovalTotalCents: Long = 0L,
  blockSpendingAlerts: Map<String, BlockSpendingHealth> = emptyMap(),
  onOpenApprovals: () -> Unit = {},
  onOpenIngReporting: () -> Unit = {},
  fxRatesSnapshot: FxRatesSnapshot? = null,
  isLoadingFxRates: Boolean = false,
  fxErrorMessage: String? = null,
  onRefreshFxRates: () -> Unit = {},
  onOpenFxConverter: (fromCurrency: String, toCurrency: String) -> Unit = { _, _ -> },
  schedules: List<ScheduledTransfer> = emptyList(),
  fxHistory7d: FxHistoricalBundle? = null,
  fxHistory30d: FxHistoricalBundle? = null,
  isLoadingFxHistory: Boolean = false,
  stripeAnalytics: StripeAnalyticsResponse? = null,
  onRefreshStripeAnalytics: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var activeLayers by remember(spatialGridEnabled, ingAccounts.isNotEmpty()) {
    mutableStateOf(
      buildSet {
        add(CockpitLayer.BLOCKS_AND_RAILS)
        add(CockpitLayer.REVENUE_PAYOUT_FLOWS)
        add(CockpitLayer.FX_CURRENCY_SPHERES)
        add(CockpitLayer.GROWTH_CURVE)
        add(CockpitLayer.CASHFLOW_RUNWAY)
        if (ingAccounts.isNotEmpty()) add(CockpitLayer.ING_LIVE_NODES)
        if (spatialGridEnabled) add(CockpitLayer.FLOOR_GRID)
      },
    )
  }
  var activePreset by remember { mutableStateOf(CockpitCameraPreset.OVERVIEW) }
  var activeTimeframe by remember { mutableStateOf(VaultGrowthTimeframe.DAYS_30) }
  var showForecast by remember { mutableStateOf(true) }
  var autoOrbit by remember { mutableStateOf(false) }

  var targetYaw by remember { mutableFloatStateOf(CockpitCameraPreset.OVERVIEW.yaw) }
  var targetPitch by remember { mutableFloatStateOf(CockpitCameraPreset.OVERVIEW.pitch) }
  var targetZoom by remember { mutableFloatStateOf(CockpitCameraPreset.OVERVIEW.zoom) }

  val animatedYaw by animateFloatAsState(
    targetValue = targetYaw,
    animationSpec = spring(stiffness = 220f, dampingRatio = 0.85f),
    label = "cockpit_yaw",
  )
  val animatedPitch by animateFloatAsState(
    targetValue = targetPitch,
    animationSpec = spring(stiffness = 220f, dampingRatio = 0.85f),
    label = "cockpit_pitch",
  )
  val animatedZoom by animateFloatAsState(
    targetValue = targetZoom,
    animationSpec = spring(stiffness = 260f, dampingRatio = 0.85f),
    label = "cockpit_zoom",
  )

  val trendWindow = remember(activeTimeframe) {
    when (activeTimeframe) {
      VaultGrowthTimeframe.DAYS_7 -> TrendTimeWindow.DAYS_7
      VaultGrowthTimeframe.DAYS_30 -> TrendTimeWindow.DAYS_30
      VaultGrowthTimeframe.DAYS_90,
      VaultGrowthTimeframe.YEAR_1,
      VaultGrowthTimeframe.ALL,
      -> TrendTimeWindow.ALL
    }
  }

  val growthDataset = remember(blocks, transactions, activeTimeframe) {
    buildVaultGrowthDataset(
      blocks = blocks,
      transactions = transactions,
      timeframe = activeTimeframe,
    )
  }
  val trendDataset = remember(transactions, trendWindow) {
    buildIncomeExpenseTrendDataset(
      transactions = transactions,
      window = trendWindow,
    )
  }
  val analyticsDataset = remember(transactions, destinations) {
    buildSpatialChartDataset(
      transactions = transactions,
      destinations = destinations,
    )
  }

  val growthSeries = remember(growthDataset, showForecast) {
    if (showForecast) growthDataset.points + growthDataset.projectedPoints else growthDataset.points
  }
  val runwayProjection = remember(blocks, transactions, schedules) {
    buildCashflowRunwayProjection(
      blocks = blocks,
      transactions = transactions,
      schedules = schedules,
      horizonDays = 90,
    )
  }

  val currencyNodes = remember(blocks, ingAccounts, ingBalances, selectedIngAccountId, defaultCurrency, fxRatesSnapshot) {
    buildCurrencyNodeSummaries(
      blocks = blocks,
      ingAccounts = ingAccounts,
      ingBalances = ingBalances,
      selectedIngAccountId = selectedIngAccountId,
      baseCurrency = defaultCurrency,
      fxSnapshot = fxRatesSnapshot,
    )
  }
  val hasMultiCurrency = currencyNodes.size > 1
  val fxConvertedLiquidityCents = remember(currencyNodes, fxRatesSnapshot) {
    if (fxRatesSnapshot != null && currencyNodes.all { it.convertedToBaseCents != null }) {
      currencyNodes.sumOf { it.convertedToBaseCents ?: 0L }
    } else {
      null
    }
  }

  val flowGraph = remember(blocks, destinations, transactions, defaultCurrency, stripeAnalytics) {
    buildFlowGraphModel(
      blocks = blocks,
      destinations = destinations,
      transactions = transactions,
      defaultCurrency = defaultCurrency.name,
      stripeAnalytics = stripeAnalytics,
    )
  }

  var scrubbedIndex by remember(activeTimeframe, showForecast, growthSeries.size) {
    mutableIntStateOf((growthDataset.points.size - 1).coerceAtLeast(0))
  }
  var selectedMilestoneIndex by remember(activeTimeframe) { mutableStateOf<Int?>(null) }
  var selectedCategoryName by remember { mutableStateOf<String?>(null) }
  var inspectedIngAccountId by remember { mutableStateOf<String?>(null) }
  var inspectedCurrencyCode by remember { mutableStateOf<String?>(null) }
  var inspectedFlowNodeId by remember { mutableStateOf<String?>(null) }
  var inspectingApprovalHalo by remember { mutableStateOf(false) }
  var hitTargets by remember { mutableStateOf<List<CockpitHitTarget>>(emptyList()) }

  val infiniteTransition = rememberInfiniteTransition(label = "cockpit_ambient")
  val orbitPhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 16000, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "cockpit_orbit_phase",
  )
  val pulsePhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 3600, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "cockpit_pulse_phase",
  )

  val effectiveYaw = if (autoOrbit) animatedYaw + orbitPhase else animatedYaw
  val activeGrowthPoint = growthSeries.getOrNull(scrubbedIndex.coerceIn(0, max(0, growthSeries.lastIndex)))
  val selectedBlockMetric = remember(growthDataset.blockMetrics, selectedBlockId) {
    growthDataset.blockMetrics.firstOrNull { it.block.id == selectedBlockId }
  }
  val selectedDestination = remember(destinations, selectedDestinationId) {
    destinations.firstOrNull { it.id == selectedDestinationId }
  }
  val selectedCategoryMetric = remember(analyticsDataset.categories, selectedCategoryName) {
    analyticsDataset.categories.firstOrNull { it.name == selectedCategoryName }
  }
  val inspectedMilestone = remember(growthSeries, selectedMilestoneIndex, scrubbedIndex) {
    val idx = selectedMilestoneIndex ?: scrubbedIndex
    growthSeries.getOrNull(idx)
  }
  val inspectedIngAccount = remember(ingAccounts, inspectedIngAccountId) {
    ingAccounts.firstOrNull { it.resourceId == inspectedIngAccountId }
  }
  val inspectedCurrencyNode = remember(currencyNodes, inspectedCurrencyCode) {
    currencyNodes.firstOrNull { it.currencyCode == inspectedCurrencyCode }
  }
  val inspectedFlowNode = remember(flowGraph, inspectedFlowNodeId) {
    flowGraph.nodes.firstOrNull { it.id == inspectedFlowNodeId }
  }

  val textMeasurer = rememberTextMeasurer()
  val bgColor = MaterialTheme.colorScheme.background
  val surfaceColor = MaterialTheme.colorScheme.surface
  val primaryColor = MaterialTheme.colorScheme.primary
  val secondaryColor = MaterialTheme.colorScheme.secondary
  val tertiaryColor = MaterialTheme.colorScheme.tertiary
  val errorColor = MaterialTheme.colorScheme.error
  val outlineColor = MaterialTheme.colorScheme.outline
  val onSurfaceColor = MaterialTheme.colorScheme.onSurface
  val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("spatial_cockpit_3d_view"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Unified Telemetry KPI Strip
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("cockpit_kpi_strip"),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val growthPositive = growthDataset.periodDeltaCents >= 0L
      val netPositive = trendDataset.netCashflowCents >= 0L
      val liquidityDisplayCents = if (hasMultiCurrency && fxConvertedLiquidityCents != null) {
        fxConvertedLiquidityCents
      } else {
        growthDataset.totalBalanceCents
      }
      CockpitKpiTile(
        label = if (hasMultiCurrency && fxConvertedLiquidityCents != null) "LIQUIDITY (FX)" else "LIQUIDITY",
        value = formatCompactBalance(liquidityDisplayCents, defaultCurrency.symbol),
        accent = primaryColor,
        modifier = Modifier.weight(1f),
      )
      CockpitKpiTile(
        label = "${activeTimeframe.label} GROWTH",
        value = "${if (growthPositive) "+" else ""}${"%.1f".format(Locale.US, growthDataset.periodGrowthPercent)}%",
        accent = if (growthPositive) tertiaryColor else errorColor,
        icon = if (growthPositive) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown,
        modifier = Modifier.weight(1f),
      )
      CockpitKpiTile(
        label = "NET FLOW",
        value = formatSignedCompactCurrency(trendDataset.netCashflowCents, defaultCurrency.symbol),
        accent = if (netPositive) EmeraldYield else CoralAlert,
        modifier = Modifier.weight(1f),
      )
      CockpitKpiTile(
        label = "CAPACITY",
        value = "${growthDataset.overallUtilizationPercent.roundToInt()}%",
        accent = secondaryColor,
        modifier = Modifier.weight(1f),
      )
    }

    // Layer Toggle Bar
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CockpitLayer.entries.forEach { layer ->
        val isOn = layer in activeLayers
        FilterChip(
          selected = isOn,
          onClick = {
            SpatialAudioFeedback.play(SpatialAudioCue.LAYER_TOGGLE)
            activeLayers = if (isOn && activeLayers.size > 1) {
              activeLayers - layer
            } else {
              activeLayers + layer
            }
          },
          leadingIcon = {
            Icon(
              imageVector = layerIcon(layer),
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          },
          label = { Text(layer.label) },
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_layer_${layer.name.lowercase()}"),
        )
      }
    }

    // Live FX Ticker Strip
    if (CockpitLayer.FX_CURRENCY_SPHERES in activeLayers) {
      CockpitFxTickerStrip(
        currencyNodes = currencyNodes,
        baseCurrency = defaultCurrency,
        fxSnapshot = fxRatesSnapshot,
        isLoading = isLoadingFxRates,
        errorMessage = fxErrorMessage,
        selectedCurrencyCode = inspectedCurrencyCode,
        onSelectCurrency = { code ->
          SpatialAudioFeedback.play(SpatialAudioCue.CARD_SELECT)
          onSelectBlock(null)
          onSelectDestination(null)
          selectedCategoryName = null
          selectedMilestoneIndex = null
          inspectedIngAccountId = null
          inspectingApprovalHalo = false
          inspectedCurrencyCode = if (inspectedCurrencyCode == code) null else code
        },
        onRefreshFxRates = onRefreshFxRates,
        onOpenFxConverter = { from ->
          val target = currencyNodes.firstOrNull { it.currencyCode != from }?.currencyCode
            ?: if (from == "EUR") "USD" else "EUR"
          onOpenFxConverter(from, target)
        },
      )
    }

    if (CockpitLayer.CASHFLOW_RUNWAY in activeLayers) {
      CockpitRunwaySummaryStrip(
        projection = runwayProjection,
        currency = defaultCurrency,
      )
    }

    // Guided Camera Presets + Timeframe + Forecast
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CockpitCameraPreset.entries.forEach { preset ->
        FilterChip(
          selected = activePreset == preset,
          onClick = {
            SpatialAudioFeedback.play(SpatialAudioCue.PANEL_FOCUS)
            activePreset = preset
            autoOrbit = false
            targetYaw = preset.yaw
            targetPitch = preset.pitch
            targetZoom = preset.zoom
            when (preset) {
              CockpitCameraPreset.GROWTH -> activeLayers = activeLayers + CockpitLayer.GROWTH_CURVE
              CockpitCameraPreset.CASHFLOW -> activeLayers = activeLayers + CockpitLayer.CASHFLOW_TRENDS
              CockpitCameraPreset.OVERVIEW -> activeLayers = activeLayers + CockpitLayer.BLOCKS_AND_RAILS
              CockpitCameraPreset.TOP_DOWN -> Unit
            }
          },
          label = { Text(preset.label, style = MaterialTheme.typography.labelMedium) },
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_preset_${preset.name.lowercase()}"),
        )
      }
      if (CockpitLayer.GROWTH_CURVE in activeLayers || CockpitLayer.CASHFLOW_TRENDS in activeLayers) {
        Spacer(modifier = Modifier.width(6.dp))
        VaultGrowthTimeframe.entries.forEach { tf ->
          FilterChip(
            selected = activeTimeframe == tf,
            onClick = { activeTimeframe = tf },
            label = { Text(tf.label, style = MaterialTheme.typography.labelMedium) },
            modifier = Modifier
              .height(48.dp)
              .testTag("cockpit_tf_${tf.name.lowercase()}"),
          )
        }
        FilterChip(
          selected = showForecast,
          onClick = { showForecast = !showForecast },
          label = { Text("Forecast", style = MaterialTheme.typography.labelMedium) },
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_forecast_toggle"),
        )
      }
    }

    // Unified 3D Spatial Viewport
    Surface(
      shape = MaterialTheme.shapes.extraLarge,
      color = surfaceColor,
      border = BorderStroke(
        width = 1.dp,
        color = if (isSpatialSessionActive) primaryColor.copy(alpha = 0.6f) else outlineColor.copy(alpha = 0.45f),
      ),
      modifier = Modifier
        .fillMaxWidth()
        .height(340.dp)
        .testTag("spatial_cockpit_3d_canvas"),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
              detectTransformGestures { _, pan, gestureZoom, _ ->
                if (autoOrbit) autoOrbit = false
                targetYaw = (targetYaw + pan.x * 0.0065f)
                targetPitch = (targetPitch - pan.y * 0.0055f).coerceIn(0.08f, 1.28f)
                targetZoom = (targetZoom * gestureZoom).coerceIn(0.62f, 1.85f)
              }
            }
            .pointerInput(hitTargets) {
              detectTapGestures { tapOffset ->
                val hit = hitTargets
                  .filter { target ->
                    val dx = tapOffset.x - target.center.x
                    val dy = tapOffset.y - target.center.y
                    (dx * dx + dy * dy) <= (target.radiusPx * target.radiusPx)
                  }
                  .minByOrNull { it.depth }

                if (hit != null) {
                  val pan = SpatialAudioSynthesizer.computeAzimuthFromScreenX(
                    screenX = hit.center.x,
                    viewportWidth = size.width.toFloat(),
                  )
                  SpatialAudioFeedback.play(SpatialAudioCue.CARD_SELECT, azimuthPan = pan)
                }

                when (hit?.kind) {
                  CockpitHitKind.BLOCK -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    onSelectDestination(null)
                    onSelectBlock(if (selectedBlockId == hit.id) null else hit.id)
                  }
                  CockpitHitKind.DESTINATION -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    onSelectBlock(null)
                    onSelectDestination(if (selectedDestinationId == hit.id) null else hit.id)
                  }
                  CockpitHitKind.CATEGORY -> {
                    selectedMilestoneIndex = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = if (selectedCategoryName == hit.id) null else hit.id
                  }
                  CockpitHitKind.MILESTONE -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    selectedMilestoneIndex = hit.index
                    scrubbedIndex = hit.index
                  }
                  CockpitHitKind.ING_NODE -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    selectedMilestoneIndex = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    inspectedIngAccountId = if (inspectedIngAccountId == hit.id) null else hit.id
                  }
                  CockpitHitKind.CURRENCY_SPHERE -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    selectedMilestoneIndex = null
                    inspectedIngAccountId = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                    inspectedCurrencyCode = if (inspectedCurrencyCode == hit.id) null else hit.id
                  }
                  CockpitHitKind.FLOW_NODE -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    selectedMilestoneIndex = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectingApprovalHalo = false
                    inspectedFlowNodeId = if (inspectedFlowNodeId == hit.id) null else hit.id
                  }
                  CockpitHitKind.APPROVAL_HALO -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    selectedMilestoneIndex = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = !inspectingApprovalHalo
                  }
                  null -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
                    inspectedIngAccountId = null
                    inspectedCurrencyCode = null
                    inspectedFlowNodeId = null
                    inspectingApprovalHalo = false
                  }
                }
              }
            },
        ) {
          val w = size.width
          val h = size.height
          val cx = w * 0.5f
          val cy = h * 0.54f
          val scale = (minOf(w, h) * 0.145f) * animatedZoom

          // Atmospheric deep radial vignette
          drawRect(
            brush = Brush.radialGradient(
              colors = listOf(
                primaryColor.copy(alpha = 0.14f),
                bgColor.copy(alpha = 0.92f),
                bgColor,
              ),
              center = Offset(cx, cy * 0.92f),
              radius = maxOf(w, h) * 0.72f,
            ),
          )

          val targets = mutableListOf<CockpitHitTarget>()

          // Layer 1: Spatial Reference Floor Grid & Concentric Chamber Rings
          if (CockpitLayer.FLOOR_GRID in activeLayers) {
            drawCockpitFloorGrid(
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              gridColor = primaryColor.copy(alpha = 0.22f),
              ringColor = secondaryColor.copy(alpha = 0.20f),
            )
          }

          // Layer 2: 3D Income & Expense Depth Columns
          if (CockpitLayer.CASHFLOW_TRENDS in activeLayers && trendDataset.buckets.isNotEmpty()) {
            drawCockpitCashflowBars(
              buckets = trendDataset.buckets,
              maxVal = max(1L, trendDataset.maxBarCents),
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              inflowColor = EmeraldYield,
              outflowColor = CoralAlert,
            )
          }

          // Layer 3: Sweeping 3D Growth Trajectory Ribbon + Forecast Nodes
          if (CockpitLayer.GROWTH_CURVE in activeLayers && growthSeries.size >= 2) {
            drawCockpitGrowthCurve(
              points = growthSeries,
              activeIndex = scrubbedIndex,
              maxBalance = max(1L, growthDataset.peakBalanceCents),
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              lineColor = primaryColor,
              forecastColor = VaultGold,
              labelColor = onSurfaceVariant,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          // Layer 3b: 90-Day Cashflow Runway & Forecast Curve
          if (CockpitLayer.CASHFLOW_RUNWAY in activeLayers && runwayProjection.points.size >= 2) {
            drawCockpitCashflowRunway(
              projection = runwayProjection,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              safeColor = EmeraldYield,
              warnColor = CoralAlert,
              goldColor = VaultGold,
              labelColor = onSurfaceColor,
              surfaceColor = surfaceColor,
              textMeasurer = textMeasurer,
            )
          }

          // Layer 4: Banking Block 3D Prisms, Orbital Payout Rails & Pending-Approval Halo
          if (CockpitLayer.BLOCKS_AND_RAILS in activeLayers) {
            drawCockpitBlocksAndRails(
              blockMetrics = growthDataset.blockMetrics,
              destinations = destinations,
              selectedBlockId = selectedBlockId,
              selectedDestinationId = selectedDestinationId,
              pendingApprovalCount = pendingApprovalCount,
              blockSpendingAlerts = blockSpendingAlerts,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              primaryColor = primaryColor,
              tertiaryColor = tertiaryColor,
              goldColor = VaultGold,
              alertColor = errorColor,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          // Layer 4b: Live ING Open Banking Balance Satellite Nodes
          if (CockpitLayer.ING_LIVE_NODES in activeLayers && ingAccounts.isNotEmpty()) {
            drawCockpitIngLiveNodes(
              ingAccounts = ingAccounts,
              ingBalances = ingBalances,
              selectedIngAccountId = selectedIngAccountId ?: inspectedIngAccountId,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              nodeColor = EmeraldYield,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          // Layer 4c: Multi-Currency 3D Node Spheres with Live FX Conversion Tethers
          if (CockpitLayer.FX_CURRENCY_SPHERES in activeLayers && currencyNodes.isNotEmpty()) {
            drawCockpitCurrencySpheres(
              currencyNodes = currencyNodes,
              baseCurrencyCode = defaultCurrency.name,
              selectedCurrencyCode = inspectedCurrencyCode,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              surfaceColor = surfaceColor,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          // Layer 4d: Interactive 3D Revenue, Payout & Fee Flow Nodes
          if (CockpitLayer.REVENUE_PAYOUT_FLOWS in activeLayers && flowGraph.nodes.isNotEmpty()) {
            drawCockpitFlowNodes(
              flowGraph = flowGraph,
              selectedNodeId = inspectedFlowNodeId,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              surfaceColor = surfaceColor,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          // Layer 5: Spatial Analytics Category Network Nodes
          if (CockpitLayer.ANALYTICS_NET in activeLayers && analyticsDataset.categories.isNotEmpty()) {
            drawCockpitAnalyticsNetwork(
              categories = analyticsDataset.categories.take(6),
              selectedCategory = selectedCategoryName,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              coreColor = VioletEscrow,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
              targets = targets,
            )
          }

          hitTargets = targets
        }

        // Top-Left Active Mode Status Badge
        Surface(
          shape = CircleShape,
          color = surfaceColor.copy(alpha = 0.85f),
          border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
          modifier = Modifier
            .align(Alignment.TopStart)
            .padding(12.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.ViewInAr,
              contentDescription = null,
              tint = primaryColor,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = if (isSpatialSessionActive) {
                "XR COCKPIT · ${activeLayers.size} LAYERS"
              } else {
                "3D COCKPIT · ${activeLayers.size} LAYERS"
              },
              style = MaterialTheme.typography.labelSmall,
              color = primaryColor,
              fontFamily = JetBrainsMonoFontFamily,
            )
          }
        }

        // Top-Right Live Pending Approval Halo Chip
        if (pendingApprovalCount > 0) {
          Surface(
            shape = CircleShape,
            color = VaultGold.copy(alpha = 0.22f),
            border = BorderStroke(1.dp, VaultGold.copy(alpha = 0.78f)),
            onClick = { inspectingApprovalHalo = !inspectingApprovalHalo },
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(12.dp)
              .testTag("cockpit_pending_approval_badge"),
          ) {
            Text(
              text = "$pendingApprovalCount PENDING",
              style = MaterialTheme.typography.labelSmall,
              color = VaultGold,
              fontFamily = JetBrainsMonoFontFamily,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }

        // Right-Edge Camera Control Stack (all 48.dp touch targets)
        Column(
          modifier = Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          CockpitCameraButton(
            icon = if (autoOrbit) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (autoOrbit) "Pause auto orbit" else "Start auto orbit",
            onClick = { autoOrbit = !autoOrbit },
            tag = "cockpit_auto_orbit_button",
            tint = if (autoOrbit) primaryColor else onSurfaceColor,
          )
          CockpitCameraButton(
            icon = Icons.Rounded.Remove,
            contentDescription = "Zoom out 3D cockpit",
            onClick = { targetZoom = (targetZoom - 0.16f).coerceIn(0.62f, 1.85f) },
            tag = "cockpit_zoom_out_button",
          )
          CockpitCameraButton(
            icon = Icons.Rounded.Add,
            contentDescription = "Zoom in 3D cockpit",
            onClick = { targetZoom = (targetZoom + 0.16f).coerceIn(0.62f, 1.85f) },
            tag = "cockpit_zoom_in_button",
          )
          CockpitCameraButton(
            icon = Icons.Rounded.CenterFocusStrong,
            contentDescription = "Reset 3D cockpit camera",
            onClick = {
              autoOrbit = false
              activePreset = CockpitCameraPreset.OVERVIEW
              targetYaw = CockpitCameraPreset.OVERVIEW.yaw
              targetPitch = CockpitCameraPreset.OVERVIEW.pitch
              targetZoom = CockpitCameraPreset.OVERVIEW.zoom
            },
            tag = "cockpit_reset_camera_button",
          )
        }

        // Empty Vault CTA Overlay
        if (blocks.isEmpty()) {
          Surface(
            shape = MaterialTheme.shapes.large,
            color = surfaceColor.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f)),
            modifier = Modifier
              .align(Alignment.Center)
              .padding(24.dp),
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Initialize Your 3D Cockpit",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Create your first banking block to populate 3D prisms, orbital rails, and growth curves.",
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
              )
              FilledTonalButton(
                onClick = onCreateBlock,
                modifier = Modifier
                  .height(48.dp)
                  .testTag("cockpit_empty_create_block"),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Create First Block")
              }
            }
          }
        }
      }
    }

    // Timeline Scrubber (shown when Growth or Cashflow layers are active)
    AnimatedVisibility(
      visible = (CockpitLayer.GROWTH_CURVE in activeLayers || CockpitLayer.CASHFLOW_TRENDS in activeLayers) && growthSeries.size > 1,
    ) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = activeGrowthPoint?.fullDateLabel ?: "Timeline",
              style = MaterialTheme.typography.labelMedium,
              color = if (activeGrowthPoint?.isProjected == true) VaultGold else onSurfaceVariant,
              modifier = Modifier.testTag("cockpit_scrubbed_date"),
            )
            Text(
              text = formatCents(activeGrowthPoint?.balanceCents ?: growthDataset.totalBalanceCents, defaultCurrency),
              style = MaterialTheme.typography.titleSmall,
              fontFamily = JetBrainsMonoFontFamily,
              fontWeight = FontWeight.Bold,
              color = primaryColor,
              modifier = Modifier.testTag("cockpit_scrubbed_balance"),
            )
          }
          Slider(
            value = scrubbedIndex.toFloat().coerceIn(0f, max(0, growthSeries.lastIndex).toFloat()),
            onValueChange = { v ->
              val idx = v.roundToInt().coerceIn(0, max(0, growthSeries.lastIndex))
              scrubbedIndex = idx
              selectedMilestoneIndex = idx
            },
            valueRange = 0f..max(1, growthSeries.lastIndex).toFloat(),
            colors = SliderDefaults.colors(
              thumbColor = primaryColor,
              activeTrackColor = primaryColor,
            ),
            modifier = Modifier.testTag("cockpit_timeline_slider"),
          )
        }
      }
    }

    // Elevated Contextual Inspector (uses XR SpatialElevation in Full Space)
    AnimatedVisibility(
      visible = selectedBlockMetric != null ||
        selectedDestination != null ||
        selectedCategoryMetric != null ||
        inspectedIngAccount != null ||
        inspectedCurrencyNode != null ||
        inspectedFlowNode != null ||
        (inspectingApprovalHalo && pendingApprovalCount > 0) ||
        (selectedMilestoneIndex != null && inspectedMilestone != null),
      enter = expandVertically() + fadeIn(),
      exit = shrinkVertically() + fadeOut(),
    ) {
      SpatialElevation(elevation = SpatialElevationLevel.Level2) {
        when {
          inspectingApprovalHalo && pendingApprovalCount > 0 -> CockpitApprovalHaloInspectorCard(
            pendingCount = pendingApprovalCount,
            pendingTotalCents = pendingApprovalTotalCents,
            currency = defaultCurrency,
            onDismiss = { inspectingApprovalHalo = false },
            onReviewApprovals = {
              inspectingApprovalHalo = false
              onOpenApprovals()
            },
          )
          inspectedFlowNode != null -> CockpitFlowNodeInspectorCard(
            node = inspectedFlowNode,
            flowGraph = flowGraph,
            onDismiss = { inspectedFlowNodeId = null },
            onRefreshStripe = onRefreshStripeAnalytics,
            onOpenDestination = { destId ->
              inspectedFlowNodeId = null
              onSelectDestination(destId)
              destinations.firstOrNull { it.id == destId }?.let(onOpenPayoutForDestination)
            },
          )
          inspectedCurrencyNode != null -> CockpitCurrencySphereInspectorCard(
            node = inspectedCurrencyNode,
            baseCurrency = defaultCurrency,
            fxSnapshot = fxRatesSnapshot,
            allNodes = currencyNodes,
            isLoadingFx = isLoadingFxRates,
            onRefreshFx = onRefreshFxRates,
            history7d = fxHistory7d,
            history30d = fxHistory30d,
            isLoadingHistory = isLoadingFxHistory,
            onOpenConverter = {
              val target = if (inspectedCurrencyNode.currencyCode == defaultCurrency.name) {
                currencyNodes.firstOrNull { it.currencyCode != defaultCurrency.name }?.currencyCode
                  ?: if (defaultCurrency.name == "EUR") "USD" else "EUR"
              } else {
                defaultCurrency.name
              }
              onOpenFxConverter(inspectedCurrencyNode.currencyCode, target)
            },
            onDismiss = { inspectedCurrencyCode = null },
          )
          inspectedIngAccount != null -> CockpitIngInspectorCard(
            account = inspectedIngAccount,
            balances = ingBalances,
            fallbackCurrency = defaultCurrency,
            onDismiss = { inspectedIngAccountId = null },
            onOpenIngReporting = {
              inspectedIngAccountId = null
              onOpenIngReporting()
            },
          )
          selectedBlockMetric != null -> CockpitBlockInspectorCard(
            metric = selectedBlockMetric,
            onDismiss = { onSelectBlock(null) },
            onConfigure = { onConfigureBlock(selectedBlockMetric.block) },
            onSchedule = onOpenScheduleDialog,
          )
          selectedDestination != null -> CockpitDestinationInspectorCard(
            destination = selectedDestination,
            onDismiss = { onSelectDestination(null) },
            onSendPayout = { onOpenPayoutForDestination(selectedDestination) },
            onSchedule = onOpenScheduleDialog,
          )
          selectedCategoryMetric != null -> CockpitCategoryInspectorCard(
            metric = selectedCategoryMetric,
            currency = defaultCurrency,
            onDismiss = { selectedCategoryName = null },
          )
          inspectedMilestone != null -> CockpitMilestoneInspectorCard(
            point = inspectedMilestone,
            currency = defaultCurrency,
            onDismiss = { selectedMilestoneIndex = null },
          )
        }
      }
    }
  }
}

private fun layerIcon(layer: CockpitLayer): ImageVector = when (layer) {
  CockpitLayer.BLOCKS_AND_RAILS -> Icons.Rounded.Layers
  CockpitLayer.REVENUE_PAYOUT_FLOWS -> Icons.Rounded.Hub
  CockpitLayer.FX_CURRENCY_SPHERES -> Icons.Rounded.CurrencyExchange
  CockpitLayer.ING_LIVE_NODES -> Icons.Rounded.AccountBalance
  CockpitLayer.GROWTH_CURVE -> Icons.AutoMirrored.Rounded.ShowChart
  CockpitLayer.CASHFLOW_RUNWAY -> Icons.AutoMirrored.Rounded.TrendingUp
  CockpitLayer.CASHFLOW_TRENDS -> Icons.Rounded.BarChart
  CockpitLayer.ANALYTICS_NET -> Icons.Rounded.Hub
  CockpitLayer.FLOOR_GRID -> Icons.Rounded.Grid4x4
}

@Composable
private fun CockpitKpiTile(
  label: String,
  value: String,
  accent: Color,
  icon: ImageVector? = null,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
        color = accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = value,
          style = MaterialTheme.typography.labelLarge,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (icon != null) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(12.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun CockpitCameraButton(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
  tag: String,
  tint: Color = MaterialTheme.colorScheme.onSurface,
) {
  Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
  ) {
    IconButton(
      onClick = onClick,
      modifier = Modifier
        .size(48.dp)
        .testTag(tag),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tint,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun CockpitBlockInspectorCard(
  metric: VaultBlockMetric,
  onDismiss: () -> Unit,
  onConfigure: () -> Unit,
  onSchedule: () -> Unit,
) {
  val block = metric.block
  val accent = block.accentEnum.color
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_block_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "BLOCK • ${block.blockTypeEnum.label.uppercase()} • ${"%.0f".format(Locale.US, metric.sharePercent)}% SHARE",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
          )
          Text(
            text = block.blockName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close block inspector")
        }
      }
      Text(
        text = "${formatCents(block.balanceCents, block.currencyEnum)} of ${formatCents(block.allocatedLimitCents, block.currencyEnum)}",
        style = MaterialTheme.typography.titleSmall,
        fontFamily = JetBrainsMonoFontFamily,
      )
      LinearProgressIndicator(
        progress = { (metric.utilizationPercent / 100f).coerceIn(0f, 1f) },
        color = accent,
        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
        modifier = Modifier
          .fillMaxWidth()
          .height(6.dp)
          .clip(CircleShape),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
          onClick = onConfigure,
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_configure_block_button"),
        ) {
          Text("Configure")
        }
        FilledTonalButton(
          onClick = onSchedule,
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_schedule_from_block_button"),
        ) {
          Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Schedule")
        }
      }
    }
  }
}

@Composable
private fun CockpitDestinationInspectorCard(
  destination: PayoutDestination,
  onDismiss: () -> Unit,
  onSendPayout: () -> Unit,
  onSchedule: () -> Unit,
) {
  val accent = MaterialTheme.colorScheme.tertiary
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_destination_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "PAYOUT RAIL • ${destination.railEnum.label.uppercase()}",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
          )
          Text(
            text = destination.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "${destination.institutionName} •••• ${destination.accountLast4} • ${destination.railEnum.settlementEta}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close rail inspector")
        }
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
          onClick = onSendPayout,
          modifier = Modifier
            .height(48.dp)
            .testTag("cockpit_send_payout_button"),
        ) {
          Icon(Icons.Rounded.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Send Payout")
        }
        FilledTonalButton(
          onClick = onSchedule,
          modifier = Modifier.height(48.dp),
        ) {
          Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Recurring")
        }
      }
    }
  }
}

@Composable
private fun CockpitCategoryInspectorCard(
  metric: CategoryMetric3D,
  currency: CurrencyCode,
  onDismiss: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, VioletEscrow.copy(alpha = 0.65f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_category_inspector"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
          text = "CATEGORY NODE • ${metric.txCount} TRANSACTIONS",
          style = MaterialTheme.typography.labelSmall,
          color = VioletEscrow,
        )
        Text(
          text = metric.name,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
        )
        Text(
          text = "Volume: ${formatCents(metric.totalCents, currency)}  •  ${"%.0f".format(Locale.US, metric.shareFraction * 100f)}% share",
          style = MaterialTheme.typography.bodySmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Rounded.Close, contentDescription = "Close category inspector")
      }
    }
  }
}

@Composable
private fun CockpitMilestoneInspectorCard(
  point: VaultGrowthPoint,
  currency: CurrencyCode,
  onDismiss: () -> Unit,
) {
  val accent = if (point.isProjected) VaultGold else MaterialTheme.colorScheme.primary
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_milestone_inspector"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
          text = if (point.isProjected) "PROJECTED TRAJECTORY" else "HISTORICAL CHECKPOINT",
          style = MaterialTheme.typography.labelSmall,
          color = accent,
        )
        Text(
          text = "${point.fullDateLabel}  •  ${formatCents(point.balanceCents, currency)}",
          style = MaterialTheme.typography.titleSmall,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
        )
        val sign = if (point.growthPercentFromStart >= 0f) "+" else ""
        Text(
          text = "Delta ${formatSignedCompactCurrency(point.netDeltaCents, currency.symbol)}  •  $sign${"%.1f".format(Locale.US, point.growthPercentFromStart)}% from start",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Rounded.Close, contentDescription = "Close milestone inspector")
      }
    }
  }
}

@Composable
private fun CockpitIngInspectorCard(
  account: IngAccount,
  balances: List<IngBalance>,
  fallbackCurrency: CurrencyCode,
  onDismiss: () -> Unit,
  onOpenIngReporting: () -> Unit,
) {
  val primaryBal = balances.firstOrNull { it.balanceType == IngBalanceType.CLOSING_BOOKED }
    ?: balances.firstOrNull { it.balanceType == IngBalanceType.INTERIM_AVAILABLE }
    ?: balances.firstOrNull()
  val ccy = runCatching { CurrencyCode.fromRaw(primaryBal?.balanceAmount?.currency ?: account.currency) }
    .getOrDefault(fallbackCurrency)
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, EmeraldYield.copy(alpha = 0.7f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_ing_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "LIVE ING NODE • ${account.currency}",
            style = MaterialTheme.typography.labelSmall,
            color = EmeraldYield,
          )
          Text(
            text = account.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "${account.maskedIban()} • ${account.product}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close ING inspector")
        }
      }
      primaryBal?.let {
        Text(
          text = "${it.balanceType.displayLabel}: ${formatCents(it.balanceAmount.toCents(), ccy)}",
          style = MaterialTheme.typography.titleSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = EmeraldYield,
        )
      }
      FilledTonalButton(
        onClick = onOpenIngReporting,
        modifier = Modifier
          .height(48.dp)
          .testTag("cockpit_open_ing_reporting_button"),
      ) {
        Icon(Icons.Rounded.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Open ING Reporting")
      }
    }
  }
}

@Composable
private fun CockpitApprovalHaloInspectorCard(
  pendingCount: Int,
  pendingTotalCents: Long,
  currency: CurrencyCode,
  onDismiss: () -> Unit,
  onReviewApprovals: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, VaultGold.copy(alpha = 0.78f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_approval_halo_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "PENDING APPROVAL HALO",
            style = MaterialTheme.typography.labelSmall,
            color = VaultGold,
          )
          Text(
            text = "$pendingCount payout(s) awaiting review",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Queued total: ${formatCents(pendingTotalCents, currency)}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close approval halo inspector")
        }
      }
      FilledTonalButton(
        onClick = onReviewApprovals,
        modifier = Modifier
          .height(48.dp)
          .testTag("cockpit_review_approvals_button"),
      ) {
        Text("Review Approvals")
      }
    }
  }
}

@Composable
private fun CockpitFxTickerStrip(
  currencyNodes: List<FxCurrencyNodeSummary>,
  baseCurrency: CurrencyCode,
  fxSnapshot: FxRatesSnapshot?,
  isLoading: Boolean,
  errorMessage: String?,
  selectedCurrencyCode: String?,
  onSelectCurrency: (String) -> Unit,
  onRefreshFxRates: () -> Unit,
  onOpenFxConverter: (fromCurrency: String) -> Unit = {},
) {
  val primaryColor = MaterialTheme.colorScheme.primary
  val outlineColor = MaterialTheme.colorScheme.outline
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      width = 1.dp,
      color = when {
        fxSnapshot != null -> EmeraldYield.copy(alpha = 0.45f)
        errorMessage != null -> CoralAlert.copy(alpha = 0.45f)
        else -> outlineColor.copy(alpha = 0.35f)
      },
    ),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_fx_ticker_strip"),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier
          .weight(1f)
          .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = when {
            fxSnapshot != null -> EmeraldYield.copy(alpha = 0.16f)
            errorMessage != null -> CoralAlert.copy(alpha = 0.16f)
            else -> primaryColor.copy(alpha = 0.14f)
          },
        ) {
          Text(
            text = when {
              isLoading -> "FX SYNCING"
              fxSnapshot != null -> "LIVE FX · ${fxSnapshot.asOfDate}"
              errorMessage != null -> "FX OFFLINE"
              else -> "FX READY"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = when {
              fxSnapshot != null -> EmeraldYield
              errorMessage != null -> CoralAlert
              else -> primaryColor
            },
            modifier = Modifier
              .padding(horizontal = 8.dp, vertical = 5.dp)
              .testTag("cockpit_fx_status_badge"),
          )
        }

        // Clickable sphere chips for each active treasury currency
        currencyNodes.forEach { node ->
          val isSelected = selectedCurrencyCode == node.currencyCode
          val rateSnippet = when {
            node.isBaseCurrency -> "BASE"
            node.rateFromBase != null -> "1=${"%.3f".format(Locale.US, node.rateFromBase)}"
            else -> "NO FX"
          }
          Surface(
            shape = CircleShape,
            color = if (isSelected) node.accentColor.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
              width = if (isSelected) 1.4.dp else 1.dp,
              color = node.accentColor.copy(alpha = if (isSelected) 0.9f else 0.45f),
            ),
            onClick = { onSelectCurrency(node.currencyCode) },
            modifier = Modifier.testTag("cockpit_fx_chip_${node.currencyCode.lowercase(Locale.US)}"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = node.symbol,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = node.accentColor,
              )
              Text(
                text = "${node.currencyCode} $rateSnippet",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        // Reference live cross-rate chips for common peer currencies not yet in blocks
        if (fxSnapshot != null) {
          val activeCodes = currencyNodes.map { it.currencyCode }.toSet()
          listOf("EUR", "USD", "GBP", "CHF", "JPY")
            .filter { it !in activeCodes && it != baseCurrency.name }
            .take(3)
            .forEach { peer ->
              val rate = fxSnapshot.crossRate(baseCurrency.name, peer) ?: return@forEach
              val fmt = if (peer == "JPY") "%.2f" else "%.3f"
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, outlineColor.copy(alpha = 0.3f)),
              ) {
                Text(
                  text = "${baseCurrency.name}/$peer ${fmt.format(Locale.US, rate)}",
                  style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                  fontFamily = JetBrainsMonoFontFamily,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
              }
            }
        }
      }

      IconButton(
        onClick = { onOpenFxConverter(selectedCurrencyCode ?: baseCurrency.name) },
        modifier = Modifier
          .size(48.dp)
          .testTag("cockpit_open_fx_converter_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CurrencyExchange,
          contentDescription = "Open live FX converter",
          tint = primaryColor,
          modifier = Modifier.size(18.dp),
        )
      }

      IconButton(
        onClick = onRefreshFxRates,
        enabled = !isLoading,
        modifier = Modifier
          .size(48.dp)
          .testTag("cockpit_refresh_fx_button"),
      ) {
        if (isLoading) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = primaryColor,
          )
        } else {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = "Refresh live FX rates",
            tint = if (errorMessage != null) CoralAlert else primaryColor,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun CockpitCurrencySphereInspectorCard(
  node: FxCurrencyNodeSummary,
  baseCurrency: CurrencyCode,
  fxSnapshot: FxRatesSnapshot?,
  allNodes: List<FxCurrencyNodeSummary>,
  isLoadingFx: Boolean,
  onRefreshFx: () -> Unit,
  history7d: FxHistoricalBundle? = null,
  history30d: FxHistoricalBundle? = null,
  isLoadingHistory: Boolean = false,
  onOpenConverter: () -> Unit = {},
  onDismiss: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, node.accentColor.copy(alpha = 0.72f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_currency_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = buildString {
              append("FX NODE SPHERE · ${node.currencyCode}")
              if (node.isBaseCurrency) append(" · BASE")
            },
            style = MaterialTheme.typography.labelSmall,
            color = node.accentColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = formatExactCurrency(node.nativeTotalCents, node.symbol),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "${node.blockCount} block(s) • ${node.ingAccountCount} ING account(s) • ${(node.shareFraction * 100f).roundToInt()}% share",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close currency sphere inspector")
        }
      }

      if (!node.isBaseCurrency) {
        if (node.convertedToBaseCents != null && node.rateFromBase != null && node.rateToBase != null) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = node.accentColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, node.accentColor.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = "≈ ${formatExactCurrency(node.convertedToBaseCents, baseCurrency.symbol)} ${baseCurrency.name}",
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = node.accentColor,
              )
              Text(
                text = "1 ${baseCurrency.name} = ${formatFxRate(node.rateFromBase, node.currencyCode)} ${node.currencyCode}  •  1 ${node.currencyCode} = ${formatFxRate(node.rateToBase, baseCurrency.name)} ${baseCurrency.name}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        } else {
          Text(
            text = "Live FX rate unavailable for ${baseCurrency.name}/${node.currencyCode}. Tap Refresh FX to retry.",
            style = MaterialTheme.typography.bodySmall,
            color = CoralAlert,
          )
        }
      }

      // Live cross-currency conversions matrix
      if (fxSnapshot != null) {
        val targetCodes = (allNodes.map { it.currencyCode } + listOf("EUR", "USD", "GBP", "CHF"))
          .distinct()
          .filter { it != node.currencyCode }
          .take(4)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          targetCodes.forEach { target ->
            val cross = fxSnapshot.crossRate(node.currencyCode, target) ?: return@forEach
            val converted = fxSnapshot.convertBetweenCents(node.nativeTotalCents, node.currencyCode, target)
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            ) {
              Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                  text = "1 ${node.currencyCode} = ${formatFxRate(cross, target)} $target",
                  style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                  fontFamily = JetBrainsMonoFontFamily,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (converted != null && node.nativeTotalCents != 0L) {
                  Text(
                    text = formatExactCurrency(converted, currencyDisplaySymbol(target)),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
              }
            }
          }
        }
      }

      val sparkTarget = if (node.isBaseCurrency) {
        allNodes.firstOrNull { !it.isBaseCurrency }?.currencyCode
          ?: if (node.currencyCode == "EUR") "USD" else "EUR"
      } else {
        baseCurrency.name
      }
      val sparkFrom = if (node.isBaseCurrency) node.currencyCode else baseCurrency.name
      val sparkTo = if (node.isBaseCurrency) sparkTarget else node.currencyCode
      FxTrendSparklineCard(
        fromCurrency = sparkFrom,
        toCurrency = sparkTo,
        history7d = history7d,
        history30d = history30d,
        isLoading = isLoadingHistory,
        accentColor = node.accentColor,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = fxSnapshot?.let { "ECB reference · ${it.asOfDate}" } ?: "No live FX snapshot cached",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilledTonalButton(
            onClick = onOpenConverter,
            modifier = Modifier
              .height(48.dp)
              .testTag("cockpit_inspector_convert_button"),
          ) {
            Icon(Icons.Rounded.CurrencyExchange, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Convert")
          }
          FilledTonalButton(
            onClick = onRefreshFx,
            enabled = !isLoadingFx,
            modifier = Modifier
              .height(48.dp)
              .testTag("cockpit_inspector_refresh_fx_button"),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(if (isLoadingFx) "Syncing..." else "Refresh")
          }
        }
      }
    }
  }
}

private fun formatFxRate(rate: Double, targetCode: String): String =
  if (targetCode.equals("JPY", ignoreCase = true)) {
    "%.2f".format(Locale.US, rate)
  } else {
    "%.4f".format(Locale.US, rate)
  }

private fun formatExactCurrency(cents: Long, symbol: String): String {
  val neg = cents < 0L
  val abs = kotlin.math.abs(cents)
  val major = abs / 100L
  val minor = abs % 100L
  val majorStr = "%,d".format(Locale.US, major)
  val sign = if (neg) "-" else ""
  return "$sign$symbol$majorStr.${"%02d".format(Locale.US, minor)}"
}

// --- Pure 3D Drawing Layers ---

private fun DrawScope.drawCockpitFloorGrid(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  gridColor: Color,
  ringColor: Color,
) {
  val floorY = 1.65f
  val extent = 3.6f
  val steps = 6
  for (i in -steps..steps step 2) {
    val coord = (i / steps.toFloat()) * extent
    val p1 = projectVaultPoint(VaultVec3(-extent, floorY, coord), cx, cy, scale, yaw, pitch)
    val p2 = projectVaultPoint(VaultVec3(extent, floorY, coord), cx, cy, scale, yaw, pitch)
    drawLine(gridColor, Offset(p1.first, p1.second), Offset(p2.first, p2.second), strokeWidth = 1f)

    val p3 = projectVaultPoint(VaultVec3(coord, floorY, -extent), cx, cy, scale, yaw, pitch)
    val p4 = projectVaultPoint(VaultVec3(coord, floorY, extent), cx, cy, scale, yaw, pitch)
    drawLine(gridColor, Offset(p3.first, p3.second), Offset(p4.first, p4.second), strokeWidth = 1f)
  }

  listOf(1.6f, 2.7f, 3.65f).forEach { r ->
    val path = Path()
    val segs = 40
    for (s in 0..segs) {
      val a = (s.toFloat() / segs) * (2.0 * PI).toFloat()
      val pt = projectVaultPoint(VaultVec3(cos(a) * r, floorY, sin(a) * r), cx, cy, scale, yaw, pitch)
      if (s == 0) path.moveTo(pt.first, pt.second) else path.lineTo(pt.first, pt.second)
    }
    drawPath(path, color = ringColor, style = Stroke(width = 1.2f))
  }
}

private fun DrawScope.drawCockpitCashflowBars(
  buckets: List<TrendBucket3D>,
  maxVal: Long,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  inflowColor: Color,
  outflowColor: Color,
) {
  val floorY = 1.6f
  val spanX = 5.4f
  val count = buckets.size.coerceAtLeast(1)
  buckets.forEachIndexed { idx, bucket ->
    val t = if (count == 1) 0.5f else idx.toFloat() / (count - 1).toFloat()
    val x = -spanX * 0.5f + spanX * t
    val inH = ((bucket.incomeCents.toFloat() / maxVal.toFloat()) * 2.2f).coerceIn(0.06f, 2.4f)
    val outH = ((bucket.expenseCents.toFloat() / maxVal.toFloat()) * 2.2f).coerceIn(0.06f, 2.4f)

    // Income pillar slightly behind curve
    val inBase = projectVaultPoint(VaultVec3(x - 0.12f, floorY, -1.6f), cx, cy, scale, yaw, pitch)
    val inTop = projectVaultPoint(VaultVec3(x - 0.12f, floorY - inH, -1.6f), cx, cy, scale, yaw, pitch)
    drawLine(
      color = inflowColor.copy(alpha = 0.52f),
      start = Offset(inBase.first, inBase.second),
      end = Offset(inTop.first, inTop.second),
      strokeWidth = 10f,
      cap = StrokeCap.Round,
    )
    drawCircle(color = inflowColor.copy(alpha = 0.85f), radius = 3.5f, center = Offset(inTop.first, inTop.second))

    // Expense pillar beside it
    val outBase = projectVaultPoint(VaultVec3(x + 0.12f, floorY, -1.25f), cx, cy, scale, yaw, pitch)
    val outTop = projectVaultPoint(VaultVec3(x + 0.12f, floorY - outH, -1.25f), cx, cy, scale, yaw, pitch)
    drawLine(
      color = outflowColor.copy(alpha = 0.50f),
      start = Offset(outBase.first, outBase.second),
      end = Offset(outTop.first, outTop.second),
      strokeWidth = 10f,
      cap = StrokeCap.Round,
    )
    drawCircle(color = outflowColor.copy(alpha = 0.85f), radius = 3.5f, center = Offset(outTop.first, outTop.second))
  }
}

private fun DrawScope.drawCockpitGrowthCurve(
  points: List<VaultGrowthPoint>,
  activeIndex: Int,
  maxBalance: Long,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  lineColor: Color,
  forecastColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  val floorY = 1.6f
  val spanX = 5.6f
  val zCurve = -0.35f
  val projectedPts = points.mapIndexed { idx, pt ->
    val t = idx.toFloat() / max(1, points.lastIndex).toFloat()
    val x = -spanX * 0.5f + spanX * t
    val elev = ((pt.balanceCents.toFloat() / maxBalance.toFloat()) * 2.75f).coerceIn(0.18f, 2.9f)
    val vTop = VaultVec3(x, floorY - elev, zCurve)
    val vBase = VaultVec3(x, floorY, zCurve)
    val sTop = projectVaultPoint(vTop, cx, cy, scale, yaw, pitch)
    val sBase = projectVaultPoint(vBase, cx, cy, scale, yaw, pitch)
    val rotated = rotateVaultVec3(vTop, yaw, pitch)
    Triple(pt, Offset(sTop.first, sTop.second), Offset(sBase.first, sBase.second)) to rotated.z
  }

  // Translucent elevation ribbon under solid history
  val solidEntries = projectedPts.filter { !it.first.first.isProjected }
  if (solidEntries.size >= 2) {
    val ribbon = Path().apply {
      val firstTop = solidEntries.first().first.second
      moveTo(firstTop.x, firstTop.y)
      solidEntries.drop(1).forEach { lineTo(it.first.second.x, it.first.second.y) }
      solidEntries.reversed().forEach { lineTo(it.first.third.x, it.first.third.y) }
      close()
    }
    drawPath(
      path = ribbon,
      brush = Brush.verticalGradient(
        colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.03f)),
      ),
    )
  }

  // Connect segments (solid for history, dashed for forecast)
  for (i in 0 until projectedPts.lastIndex) {
    val cur = projectedPts[i].first
    val nxt = projectedPts[i + 1].first
    val isForecastSeg = nxt.first.isProjected
    drawLine(
      color = if (isForecastSeg) forecastColor else lineColor,
      start = cur.second,
      end = nxt.second,
      strokeWidth = if (isForecastSeg) 3f else 4.2f,
      cap = StrokeCap.Round,
      pathEffect = if (isForecastSeg) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null,
    )
  }

  // Milestone nodes & hit targets
  val pulse = 0.85f + 0.15f * sin(pulsePhase)
  projectedPts.forEachIndexed { idx, (entry, depth) ->
    val (pt, top, _) = entry
    val isActive = idx == activeIndex
    val nodeColor = if (pt.isProjected) forecastColor else lineColor
    if (isActive) {
      drawCircle(color = nodeColor.copy(alpha = 0.25f * pulse), radius = 16f, center = top)
    }
    drawCircle(color = nodeColor, radius = if (isActive) 7.5f else 5f, center = top)
    drawCircle(color = Color.White.copy(alpha = 0.9f), radius = if (isActive) 3f else 2f, center = top)

    targets += CockpitHitTarget(
      kind = CockpitHitKind.MILESTONE,
      id = "milestone_$idx",
      index = idx,
      center = top,
      radiusPx = 28f,
      depth = depth - 0.1f,
    )

    if (idx == 0 || idx == projectedPts.lastIndex || isActive) {
      val layout = textMeasurer.measure(
        text = pt.label,
        style = TextStyle(color = if (pt.isProjected) forecastColor else labelColor, fontSize = 9.sp, fontFamily = JetBrainsMonoFontFamily),
      )
      drawText(layout, topLeft = Offset(top.x - layout.size.width * 0.5f, top.y - 20f))
    }
  }
}

private fun DrawScope.drawCockpitBlocksAndRails(
  blockMetrics: List<VaultBlockMetric>,
  destinations: List<PayoutDestination>,
  selectedBlockId: String?,
  selectedDestinationId: String?,
  pendingApprovalCount: Int,
  blockSpendingAlerts: Map<String, BlockSpendingHealth>,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  primaryColor: Color,
  tertiaryColor: Color,
  goldColor: Color,
  alertColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  val floorY = 1.6f
  val coreScreen = projectVaultPoint(VaultVec3(0f, floorY - 0.85f, 0.75f), cx, cy, scale, yaw, pitch)
  val coreOffset = Offset(coreScreen.first, coreScreen.second)
  val pulse = 0.85f + 0.15f * sin(pulsePhase)

  // Glowing Treasury Core
  drawCircle(color = primaryColor.copy(alpha = 0.18f * pulse), radius = 26f, center = coreOffset)
  drawCircle(color = primaryColor.copy(alpha = 0.85f), radius = 9f, center = coreOffset)

  // Pulsing Pending-Approval Halo around the Treasury Core
  if (pendingApprovalCount > 0) {
    val haloRadius = 32f + 10f * ((sin(pulsePhase) + 1f) * 0.5f)
    drawCircle(
      color = goldColor.copy(alpha = 0.18f * pulse),
      radius = haloRadius + 6f,
      center = coreOffset,
    )
    drawCircle(
      color = goldColor.copy(alpha = 0.85f),
      radius = haloRadius,
      center = coreOffset,
      style = Stroke(width = 2.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))),
    )
    val badgeLbl = textMeasurer.measure(
      text = "$pendingApprovalCount!",
      style = TextStyle(color = goldColor, fontSize = 9.sp, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
    )
    drawText(badgeLbl, topLeft = Offset(coreOffset.x + haloRadius * 0.65f, coreOffset.y - haloRadius * 0.75f))
    targets += CockpitHitTarget(
      kind = CockpitHitKind.APPROVAL_HALO,
      id = "pending_approvals",
      index = 0,
      center = coreOffset,
      radiusPx = haloRadius + 10f,
      depth = rotateVaultVec3(VaultVec3(0f, floorY - 0.85f, 0.75f), yaw, pitch).z - 0.25f,
    )
  }

  // 3D Banking Block Prisms arranged in a front crescent
  val bCount = blockMetrics.size
  blockMetrics.forEachIndexed { idx, metric ->
    val angle = if (bCount == 1) 0f else ((idx.toFloat() / (bCount - 1).toFloat()) - 0.5f) * 2.15f
    val radius = 1.95f
    val x = sin(angle) * radius
    val z = 0.75f + cos(angle) * 0.95f
    val capH = 1.7f
    val fillH = (metric.heightRatio * capH).coerceIn(0.28f, capH)
    val accent = metric.block.accentEnum.color
    val isSelected = metric.block.id == selectedBlockId

    val halfW = 0.28f
    val cornersBase = listOf(
      projectVaultPoint(VaultVec3(x - halfW, floorY, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY, z + halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x - halfW, floorY, z + halfW), cx, cy, scale, yaw, pitch),
    ).map { Offset(it.first, it.second) }

    val cornersCap = listOf(
      projectVaultPoint(VaultVec3(x - halfW, floorY - capH, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY - capH, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY - capH, z + halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x - halfW, floorY - capH, z + halfW), cx, cy, scale, yaw, pitch),
    ).map { Offset(it.first, it.second) }

    val cornersFill = listOf(
      projectVaultPoint(VaultVec3(x - halfW, floorY - fillH, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY - fillH, z - halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x + halfW, floorY - fillH, z + halfW), cx, cy, scale, yaw, pitch),
      projectVaultPoint(VaultVec3(x - halfW, floorY - fillH, z + halfW), cx, cy, scale, yaw, pitch),
    ).map { Offset(it.first, it.second) }

    // Wireframe capacity shell
    for (i in 0..3) {
      val next = (i + 1) % 4
      drawLine(accent.copy(alpha = 0.25f), cornersBase[i], cornersCap[i], strokeWidth = 1f)
      drawLine(accent.copy(alpha = 0.30f), cornersCap[i], cornersCap[next], strokeWidth = 1f)
    }

    // Translucent liquid fill faces
    for (i in 0..3) {
      val next = (i + 1) % 4
      val face = Path().apply {
        moveTo(cornersBase[i].x, cornersBase[i].y)
        lineTo(cornersBase[next].x, cornersBase[next].y)
        lineTo(cornersFill[next].x, cornersFill[next].y)
        lineTo(cornersFill[i].x, cornersFill[i].y)
        close()
      }
      drawPath(face, color = accent.copy(alpha = if (isSelected) 0.56f else 0.34f))
    }
    val topFace = Path().apply {
      moveTo(cornersFill[0].x, cornersFill[0].y)
      for (i in 1..3) lineTo(cornersFill[i].x, cornersFill[i].y)
      close()
    }
    drawPath(topFace, color = accent.copy(alpha = if (isSelected) 0.85f else 0.62f))
    drawPath(topFace, color = if (isSelected) Color.White else accent, style = Stroke(width = if (isSelected) 2f else 1.2f))

    val centerTop = Offset(
      cornersFill.map { it.x }.average().toFloat(),
      cornersFill.map { it.y }.average().toFloat(),
    )
    if (metric.block.statusEnum == BlockStatus.LOCKED) {
      drawCircle(color = goldColor, radius = 14f, center = centerTop, style = Stroke(width = 2f))
    }
    val capHealth = blockSpendingAlerts[metric.block.id]
    if (capHealth != null && (capHealth.status == SpendingCapStatus.WARNING || capHealth.status == SpendingCapStatus.EXCEEDED)) {
      val ringColor = if (capHealth.status == SpendingCapStatus.EXCEEDED) alertColor else goldColor
      drawCircle(
        color = ringColor.copy(alpha = 0.9f),
        radius = 19f + 4f * ((sin(pulsePhase) + 1f) * 0.5f),
        center = centerTop,
        style = Stroke(width = 2.4f),
      )
    }

    // Subtle energy beam from treasury core to block
    drawLine(
      color = accent.copy(alpha = if (isSelected) 0.6f else 0.22f),
      start = coreOffset,
      end = centerTop,
      strokeWidth = if (isSelected) 2.2f else 1.1f,
    )

    val depth = rotateVaultVec3(VaultVec3(x, floorY - fillH * 0.5f, z), yaw, pitch).z
    targets += CockpitHitTarget(
      kind = CockpitHitKind.BLOCK,
      id = metric.block.id,
      index = idx,
      center = centerTop,
      radiusPx = 36f,
      depth = depth,
    )

    val shortName = metric.block.blockName.split(" ").firstOrNull()?.take(8) ?: metric.block.blockName
    val label = textMeasurer.measure(
      text = shortName,
      style = TextStyle(color = labelColor, fontSize = 9.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
    )
    drawText(label, topLeft = Offset(centerTop.x - label.size.width * 0.5f, cornersCap.minOf { it.y } - 16f))
  }

  // Orbital Payout Destinations on outer ring
  val dCount = destinations.size
  destinations.forEachIndexed { idx, dest ->
    val angle = if (dCount == 1) PI.toFloat() * 0.25f else (idx.toFloat() / dCount.toFloat()) * (2.0 * PI).toFloat()
    val rx = cos(angle) * 3.15f
    val rz = sin(angle) * 2.55f
    val ry = 0.2f
    val sPt = projectVaultPoint(VaultVec3(rx, ry, rz), cx, cy, scale, yaw, pitch)
    val dOffset = Offset(sPt.first, sPt.second)
    val isSelected = dest.id == selectedDestinationId
    val nodeTint = if (dest.primaryDefault) goldColor else tertiaryColor

    drawLine(
      color = nodeTint.copy(alpha = if (isSelected) 0.65f else 0.25f),
      start = coreOffset,
      end = dOffset,
      strokeWidth = if (isSelected) 2.4f else 1.1f,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
    )
    drawCircle(color = nodeTint.copy(alpha = 0.22f), radius = if (isSelected) 18f else 13f, center = dOffset)
    drawCircle(color = nodeTint, radius = if (isSelected) 8.5f else 6f, center = dOffset)

    val depth = rotateVaultVec3(VaultVec3(rx, ry, rz), yaw, pitch).z
    targets += CockpitHitTarget(
      kind = CockpitHitKind.DESTINATION,
      id = dest.id,
      index = idx,
      center = dOffset,
      radiusPx = 30f,
      depth = depth,
    )

    val railLbl = textMeasurer.measure(
      text = "${dest.railEnum.name} ${dest.accountLast4}",
      style = TextStyle(color = nodeTint, fontSize = 8.5.sp, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.SemiBold),
    )
    drawText(railLbl, topLeft = Offset(dOffset.x - railLbl.size.width * 0.5f, dOffset.y + 10f))
  }
}

private fun DrawScope.drawCockpitIngLiveNodes(
  ingAccounts: List<IngAccount>,
  ingBalances: List<IngBalance>,
  selectedIngAccountId: String?,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  nodeColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  val floorY = 1.6f
  val coreScreen = projectVaultPoint(VaultVec3(0f, floorY - 0.85f, 0.75f), cx, cy, scale, yaw, pitch)
  val coreOffset = Offset(coreScreen.first, coreScreen.second)
  val pulse = 0.85f + 0.15f * sin(pulsePhase)
  val preferredBalCents = (ingBalances.firstOrNull { it.balanceType == IngBalanceType.CLOSING_BOOKED }
    ?: ingBalances.firstOrNull())?.balanceAmount?.toCents() ?: 0L

  val count = ingAccounts.size.coerceAtLeast(1)
  ingAccounts.forEachIndexed { idx, acct ->
    val angle = if (count == 1) -PI.toFloat() * 0.25f else (idx.toFloat() / count.toFloat()) * (2.0 * PI).toFloat() + 0.45f
    val rx = cos(angle) * 2.55f
    val rz = sin(angle) * 2.05f
    val ry = -0.35f - (idx % 2) * 0.28f
    val sPt = projectVaultPoint(VaultVec3(rx, ry, rz), cx, cy, scale, yaw, pitch)
    val nOffset = Offset(sPt.first, sPt.second)
    val isSelected = acct.resourceId == selectedIngAccountId
    val sizeBoost = if (isSelected && preferredBalCents > 0L) 3.5f else 0f
    val baseRadius = (8.5f + sizeBoost).coerceIn(8f, 15f)

    drawLine(
      color = nodeColor.copy(alpha = if (isSelected) 0.85f else 0.38f),
      start = coreOffset,
      end = nOffset,
      strokeWidth = if (isSelected) 2.5f else 1.5f,
    )
    drawCircle(
      color = nodeColor.copy(alpha = 0.22f * pulse),
      radius = baseRadius + 9f,
      center = nOffset,
    )
    drawCircle(
      color = nodeColor.copy(alpha = 0.92f),
      radius = baseRadius,
      center = nOffset,
    )
    drawCircle(
      color = Color.White.copy(alpha = 0.85f),
      radius = 3f,
      center = nOffset,
    )

    val depth = rotateVaultVec3(VaultVec3(rx, ry, rz), yaw, pitch).z
    targets += CockpitHitTarget(
      kind = CockpitHitKind.ING_NODE,
      id = acct.resourceId,
      index = idx,
      center = nOffset,
      radiusPx = 32f,
      depth = depth,
    )

    val balText = if (isSelected && preferredBalCents != 0L) {
      "ING ${acct.currency} • ${formatCompactBalance(preferredBalCents, acct.currency)}"
    } else {
      "ING ${acct.currency}"
    }
    val lbl = textMeasurer.measure(
      text = balText,
      style = TextStyle(color = if (isSelected) nodeColor else labelColor, fontSize = 8.5.sp, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.SemiBold),
    )
    drawText(lbl, topLeft = Offset(nOffset.x - lbl.size.width * 0.5f, nOffset.y - baseRadius - 14f))
  }
}

private fun DrawScope.drawCockpitAnalyticsNetwork(
  categories: List<CategoryMetric3D>,
  selectedCategory: String?,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  coreColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  val hub = projectVaultPoint(VaultVec3(0f, -0.55f, 0f), cx, cy, scale, yaw, pitch)
  val hubOffset = Offset(hub.first, hub.second)
  val maxVol = categories.maxOfOrNull { max(1L, it.totalCents) }?.toFloat() ?: 1f

  drawCircle(color = coreColor.copy(alpha = 0.20f), radius = 20f, center = hubOffset)
  drawCircle(color = coreColor, radius = 6f, center = hubOffset)

  categories.forEachIndexed { idx, cat ->
    val angle = (idx.toFloat() / categories.size.toFloat()) * (2.0 * PI).toFloat() + pulsePhase * 0.08f
    val rx = cos(angle) * 2.4f
    val rz = sin(angle) * 1.9f
    val ry = -0.95f - (idx % 2) * 0.35f
    val sPt = projectVaultPoint(VaultVec3(rx, ry, rz), cx, cy, scale, yaw, pitch)
    val cOffset = Offset(sPt.first, sPt.second)
    val vol = cat.totalCents.toFloat()
    val rPx = (6f + (vol / maxVol) * 10f).coerceIn(6f, 16f)
    val isSelected = cat.name == selectedCategory
    val tint = cat.color

    drawLine(
      color = coreColor.copy(alpha = if (isSelected) 0.8f else 0.35f),
      start = hubOffset,
      end = cOffset,
      strokeWidth = if (isSelected) 2.6f else 1.4f,
    )
    drawCircle(color = tint.copy(alpha = 0.24f), radius = rPx + 6f, center = cOffset)
    drawCircle(color = tint.copy(alpha = 0.9f), radius = rPx, center = cOffset)

    val depth = rotateVaultVec3(VaultVec3(rx, ry, rz), yaw, pitch).z
    targets += CockpitHitTarget(
      kind = CockpitHitKind.CATEGORY,
      id = cat.name,
      index = idx,
      center = cOffset,
      radiusPx = max(24f, rPx + 14f),
      depth = depth,
    )

    val lbl = textMeasurer.measure(
      text = cat.name.take(10),
      style = TextStyle(color = labelColor, fontSize = 8.5.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
    )
    drawText(lbl, topLeft = Offset(cOffset.x - lbl.size.width * 0.5f, cOffset.y - rPx - 14f))
  }
}

private fun DrawScope.drawCockpitCurrencySpheres(
  currencyNodes: List<FxCurrencyNodeSummary>,
  baseCurrencyCode: String,
  selectedCurrencyCode: String?,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  surfaceColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  if (currencyNodes.isEmpty()) return
  val count = currencyNodes.size
  val bob = sin(pulsePhase) * 0.09f

  data class ProjectedSphere(
    val idx: Int,
    val node: FxCurrencyNodeSummary,
    val screen: Offset,
    val radiusPx: Float,
    val depth: Float,
  )

  val projected = currencyNodes.mapIndexed { idx, node ->
    val pos = if (count == 1) {
      VaultVec3(-2.15f, -0.95f + bob, 0.35f)
    } else if (node.isBaseCurrency) {
      VaultVec3(0f, -1.55f + bob * 0.6f, 0.25f)
    } else {
      val nonBaseIdx = currencyNodes.filter { !it.isBaseCurrency }.indexOf(node).coerceAtLeast(0)
      val nonBaseCount = (count - 1).coerceAtLeast(1)
      val angle = -PI.toFloat() * 0.32f + (nonBaseIdx.toFloat() / nonBaseCount.toFloat()) * (2.0 * PI).toFloat()
      val rx = cos(angle) * 2.75f
      val rz = sin(angle) * 2.05f
      val ry = -1.05f + sin(pulsePhase + idx * 1.4f) * 0.12f
      VaultVec3(rx, ry, rz)
    }
    val pt = projectVaultPoint(pos, cx, cy, scale, yaw, pitch)
    val depth = rotateVaultVec3(pos, yaw, pitch).z
    val sphereRadius = (15f + node.shareFraction * 13f).coerceIn(15f, 28f)
    ProjectedSphere(idx, node, Offset(pt.first, pt.second), sphereRadius, depth)
  }

  val baseSphere = projected.firstOrNull { it.node.isBaseCurrency }
    ?: projected.first()

  // Draw FX conversion tether arcs from base sphere to foreign currency spheres
  projected.forEach { item ->
    if (item.node.currencyCode != baseSphere.node.currencyCode) {
      val isHighlighted = selectedCurrencyCode == item.node.currencyCode
      val arcColor = item.node.accentColor
      drawLine(
        color = arcColor.copy(alpha = if (isHighlighted) 0.85f else 0.42f),
        start = baseSphere.screen,
        end = item.screen,
        strokeWidth = if (isHighlighted) 2.4f else 1.5f,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
      )
      val mid = Offset(
        (baseSphere.screen.x + item.screen.x) * 0.5f,
        (baseSphere.screen.y + item.screen.y) * 0.5f - 8f,
      )
      val rateText = item.node.rateFromBase?.let { r ->
        "1 $baseCurrencyCode = ${if (item.node.currencyCode == "JPY") "%.2f".format(Locale.US, r) else "%.3f".format(Locale.US, r)} ${item.node.currencyCode}"
      } ?: "FX --"
      val rateLayout = textMeasurer.measure(
        text = rateText,
        style = TextStyle(
          color = arcColor,
          fontSize = 8.sp,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.SemiBold,
        ),
      )
      drawRoundRect(
        color = surfaceColor.copy(alpha = 0.86f),
        topLeft = Offset(mid.x - rateLayout.size.width * 0.5f - 4f, mid.y - 2f),
        size = Size(rateLayout.size.width + 8f, rateLayout.size.height + 4f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f),
      )
      drawText(rateLayout, topLeft = Offset(mid.x - rateLayout.size.width * 0.5f, mid.y))
    }
  }

  // Painter's algorithm: draw farthest spheres first
  projected.sortedByDescending { it.depth }.forEach { item ->
    val center = item.screen
    val r = item.radiusPx
    val accent = item.node.accentColor
    val isSelected = selectedCurrencyCode == item.node.currencyCode
    val pulse = 0.86f + 0.14f * sin(pulsePhase + item.idx)

    // Outer atmospheric aura
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(
          accent.copy(alpha = (if (isSelected) 0.42f else 0.24f) * pulse),
          accent.copy(alpha = 0.0f),
        ),
        center = center,
        radius = r * 1.95f,
      ),
      radius = r * 1.95f,
      center = center,
    )

    // Saturn-style orbital ring for base currency or selected sphere
    if (item.node.isBaseCurrency || isSelected) {
      drawOval(
        color = accent.copy(alpha = if (isSelected) 0.9f else 0.55f),
        topLeft = Offset(center.x - r * 1.52f, center.y - r * 0.46f),
        size = Size(r * 3.04f, r * 0.92f),
        style = Stroke(width = if (isSelected) 2.2f else 1.4f),
      )
    }

    // 3D volumetric shaded sphere body
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(
          Color.White.copy(alpha = 0.92f),
          accent.copy(alpha = 0.92f),
          Color(
            red = accent.red * 0.28f,
            green = accent.green * 0.28f,
            blue = accent.blue * 0.34f,
            alpha = 0.96f,
          ),
        ),
        center = Offset(center.x - r * 0.34f, center.y - r * 0.34f),
        radius = r * 1.38f,
      ),
      radius = r,
      center = center,
    )

    // Specular rim & holographic meridian lines
    drawOval(
      color = Color.White.copy(alpha = 0.26f),
      topLeft = Offset(center.x - r * 0.52f, center.y - r),
      size = Size(r * 1.04f, r * 2f),
      style = Stroke(width = 0.9f),
    )
    drawOval(
      color = Color.White.copy(alpha = 0.22f),
      topLeft = Offset(center.x - r, center.y - r * 0.36f),
      size = Size(r * 2f, r * 0.72f),
      style = Stroke(width = 0.9f),
    )
    drawCircle(
      color = if (isSelected) Color.White else accent.copy(alpha = 0.8f),
      radius = r,
      center = center,
      style = Stroke(width = if (isSelected) 2.4f else 1.2f),
    )

    // Centered currency glyph
    val symLayout = textMeasurer.measure(
      text = item.node.symbol,
      style = TextStyle(
        color = Color.White,
        fontSize = (if (r > 22f) 13.sp else 11.sp),
        fontWeight = FontWeight.ExtraBold,
      ),
    )
    drawText(
      symLayout,
      topLeft = Offset(
        center.x - symLayout.size.width * 0.5f,
        center.y - symLayout.size.height * 0.5f,
      ),
    )

    // Floating currency code + native balance label
    val caption = "${item.node.currencyCode} · ${formatCompactBalance(item.node.nativeTotalCents, item.node.symbol)}"
    val capLayout = textMeasurer.measure(
      text = caption,
      style = TextStyle(
        color = if (isSelected) accent else labelColor,
        fontSize = 8.5.sp,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = if (isSelected || item.node.isBaseCurrency) FontWeight.Bold else FontWeight.SemiBold,
      ),
    )
    drawText(
      capLayout,
      topLeft = Offset(center.x - capLayout.size.width * 0.5f, center.y + r + 5f),
    )

    targets += CockpitHitTarget(
      kind = CockpitHitKind.CURRENCY_SPHERE,
      id = item.node.currencyCode,
      index = item.idx,
      center = center,
      radiusPx = max(30f, r + 10f),
      depth = item.depth - 0.15f,
    )
  }
}

@Composable
private fun CockpitRunwaySummaryStrip(
  projection: CashflowRunwayProjection,
  currency: CurrencyCode,
) {
  val accent = when {
    projection.runwayDaysUntilZero != null -> CoralAlert
    projection.isDepleting -> VaultGold
    else -> EmeraldYield
  }
  val runwayText = projection.runwayDaysUntilZero?.let { "Runway: ${it}d" } ?: "Runway: 90d+"
  val burnSign = if (projection.monthlyNetBurnCents >= 0L) "+" else ""

  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_runway_summary"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "90D CASHFLOW RUNWAY · $runwayText",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
          color = accent,
        )
        Text(
          text = "Net 30d: $burnSign${formatCents(projection.monthlyNetBurnCents, currency)}  •  Scheduled 90d: ${if (projection.scheduled90dNetCents >= 0L) "+" else ""}${formatCents(projection.scheduled90dNetCents, currency)}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = "Day 90",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = formatCents(projection.endingBalanceCents, currency),
          style = MaterialTheme.typography.labelMedium,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
          color = accent,
        )
      }
    }
  }
}

private fun DrawScope.drawCockpitCashflowRunway(
  projection: CashflowRunwayProjection,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  safeColor: Color,
  warnColor: Color,
  goldColor: Color,
  labelColor: Color,
  surfaceColor: Color,
  textMeasurer: TextMeasurer,
) {
  val pts = projection.points
  if (pts.size < 2) return
  val maxBal = projection.peakBalanceCents.toFloat().coerceAtLeast(1f)
  val minBal = projection.minBalanceCents.toFloat()
  val span = (maxBal - minBal).coerceAtLeast(1f)
  val curveColor = when {
    projection.runwayDaysUntilZero != null -> warnColor
    projection.isDepleting -> goldColor
    else -> safeColor
  }

  val screenPts = pts.map { p ->
    val t = p.dayOffset.toFloat() / projection.horizonDays.toFloat().coerceAtLeast(1f)
    val wx = -2.4f + t * 4.8f
    val normY = ((p.projectedBalanceCents.toFloat() - minBal) / span).coerceIn(0f, 1f)
    val wy = 0.65f - normY * 2.25f
    val wz = 1.65f + sin(t * PI.toFloat()) * 0.45f
    val projected = projectVaultPoint(VaultVec3(wx, wy, wz), cx, cy, scale, yaw, pitch)
    p to Offset(projected.first, projected.second)
  }

  // Soft vertical projection curtain under the runway arc
  val baseLinePts = pts.map { p ->
    val t = p.dayOffset.toFloat() / projection.horizonDays.toFloat().coerceAtLeast(1f)
    val wx = -2.4f + t * 4.8f
    val wz = 1.65f + sin(t * PI.toFloat()) * 0.45f
    val projected = projectVaultPoint(VaultVec3(wx, 0.72f, wz), cx, cy, scale, yaw, pitch)
    Offset(projected.first, projected.second)
  }

  val ribbon = Path().apply {
    moveTo(baseLinePts.first().x, baseLinePts.first().y)
    screenPts.forEach { lineTo(it.second.x, it.second.y) }
    for (i in baseLinePts.lastIndex downTo 0) {
      lineTo(baseLinePts[i].x, baseLinePts[i].y)
    }
    close()
  }
  drawPath(
    path = ribbon,
    brush = Brush.verticalGradient(
      colors = listOf(curveColor.copy(alpha = 0.22f), curveColor.copy(alpha = 0.02f)),
    ),
  )

  // Glowing dashed 90-day trajectory line
  val path = Path().apply {
    screenPts.forEachIndexed { idx, (_, off) ->
      if (idx == 0) moveTo(off.x, off.y) else lineTo(off.x, off.y)
    }
  }
  drawPath(
    path = path,
    color = curveColor.copy(alpha = 0.35f),
    style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
  drawPath(
    path = path,
    color = curveColor,
    style = Stroke(
      width = 2.8f,
      cap = StrokeCap.Round,
      join = StrokeJoin.Round,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 7f)),
    ),
  )

  // Milestone beacons at 30d, 60d, 90d
  val milestoneDays = setOf(30, 60, 90)
  val pulse = 0.85f + 0.15f * sin(pulsePhase * 1.4f)
  screenPts.forEach { (point, off) ->
    if (point.dayOffset in milestoneDays) {
      drawCircle(
        color = curveColor.copy(alpha = 0.26f * pulse),
        radius = 12f,
        center = off,
      )
      drawCircle(color = curveColor, radius = 5f, center = off)
      drawCircle(color = Color.White, radius = 2.2f, center = off)
      val tagText = "${point.dayOffset}d"
      val layout = textMeasurer.measure(
        text = tagText,
        style = TextStyle(
          color = labelColor,
          fontSize = 8.sp,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
        ),
      )
      drawRoundRect(
        color = surfaceColor.copy(alpha = 0.88f),
        topLeft = Offset(off.x - layout.size.width * 0.5f - 4f, off.y - layout.size.height - 9f),
        size = Size(layout.size.width + 8f, layout.size.height + 3f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
      )
      drawText(layout, topLeft = Offset(off.x - layout.size.width * 0.5f, off.y - layout.size.height - 7.5f))
    }
  }
}

@Composable
private fun CockpitFlowNodeInspectorCard(
  node: FlowNodeSummary,
  flowGraph: FlowGraphModel,
  onDismiss: () -> Unit,
  onRefreshStripe: () -> Unit,
  onOpenDestination: (String) -> Unit,
) {
  val accent = when (node.kind) {
    FlowNodeKind.REVENUE_SOURCE -> EmeraldYield
    FlowNodeKind.VAULT_CORE -> ElectricCyan
    FlowNodeKind.PAYOUT_RAIL -> VaultGold
    FlowNodeKind.FEE_SINK -> CoralAlert
  }
  val symbol = currencyDisplaySymbol(node.currency)
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("cockpit_flow_node_inspector"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${node.kind.label.uppercase()}${if (node.isLiveStripe) " • LIVE STRIPE" else ""}",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = node.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = node.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.size(48.dp).testTag("cockpit_flow_inspector_close"),
        ) {
          Icon(Icons.Rounded.Close, contentDescription = "Close flow node inspector")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        CockpitKpiTile(
          label = "Node Volume",
          value = formatExactCurrency(node.volumeCents, symbol),
          accent = accent,
          modifier = Modifier.weight(1f),
        )
        CockpitKpiTile(
          label = "Events",
          value = node.transactionCount.toString(),
          accent = ElectricCyan,
          modifier = Modifier.weight(1f),
        )
        CockpitKpiTile(
          label = if (node.feeCents > 0L) "Stripe Fees" else "Net Flow",
          value = formatExactCurrency(
            if (node.feeCents > 0L) node.feeCents else flowGraph.netFlowCents,
            symbol,
          ),
          accent = if (node.feeCents > 0L) CoralAlert else EmeraldYield,
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (node.destinationId != null) {
          Button(
            onClick = { onOpenDestination(node.destinationId) },
            modifier = Modifier
              .height(48.dp)
              .testTag("cockpit_flow_open_payout_button"),
          ) {
            Text("Send Payout")
          }
        }
        if (node.isLiveStripe) {
          FilledTonalButton(
            onClick = onRefreshStripe,
            modifier = Modifier
              .height(48.dp)
              .testTag("cockpit_flow_refresh_stripe_button"),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Refresh Stripe")
          }
        }
      }
    }
  }
}

private fun DrawScope.drawCockpitFlowNodes(
  flowGraph: FlowGraphModel,
  selectedNodeId: String?,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  surfaceColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
  targets: MutableList<CockpitHitTarget>,
) {
  val revenues = flowGraph.nodes.filter { it.kind == FlowNodeKind.REVENUE_SOURCE }
  val cores = flowGraph.nodes.filter { it.kind == FlowNodeKind.VAULT_CORE }
  val payouts = flowGraph.nodes.filter { it.kind == FlowNodeKind.PAYOUT_RAIL }
  val fees = flowGraph.nodes.filter { it.kind == FlowNodeKind.FEE_SINK }

  val pos3d = mutableMapOf<String, VaultVec3>()
  revenues.forEachIndexed { idx, node ->
    val offsetZ = (idx - (revenues.size - 1) * 0.5f) * 1.15f
    pos3d[node.id] = VaultVec3(-2.55f, -0.55f + idx * 0.25f, offsetZ)
  }
  cores.forEach { node ->
    pos3d[node.id] = VaultVec3(0f, -0.95f, 0f)
  }
  payouts.forEachIndexed { idx, node ->
    val offsetZ = (idx - (payouts.size - 1) * 0.5f) * 1.15f
    pos3d[node.id] = VaultVec3(2.55f, -0.45f + (idx % 2) * 0.2f, offsetZ)
  }
  fees.forEachIndexed { idx, node ->
    pos3d[node.id] = VaultVec3(-1.35f, -1.65f - idx * 0.2f, -1.25f)
  }

  val projected = pos3d.mapValues { (_, v) ->
    projectVaultPoint(v, cx, cy, scale, yaw, pitch)
  }

  // Animated flow arcs with traveling pulse packets
  val progress = ((pulsePhase / (2.0 * PI)).toFloat()) % 1f
  flowGraph.edges.forEachIndexed { idx, edge ->
    val from = projected[edge.fromNodeId] ?: return@forEachIndexed
    val to = projected[edge.toNodeId] ?: return@forEachIndexed
    val edgeColor = when {
      edge.isFee -> CoralAlert
      edge.isInflow -> EmeraldYield
      else -> VaultGold
    }
    val p0 = Offset(from.first, from.second)
    val p2 = Offset(to.first, to.second)
    val midX = (p0.x + p2.x) * 0.5f
    val midY = (p0.y + p2.y) * 0.5f - (if (edge.isFee) 28f else 38f)
    val p1 = Offset(midX, midY)

    val arcPath = Path().apply {
      moveTo(p0.x, p0.y)
      quadraticTo(p1.x, p1.y, p2.x, p2.y)
    }
    drawPath(
      path = arcPath,
      color = edgeColor.copy(alpha = 0.42f),
      style = Stroke(width = 2.6f, cap = StrokeCap.Round),
    )

    // Quadratic bezier pulse packet position
    val t = (progress + idx * 0.27f) % 1f
    val inv = 1f - t
    val px = inv * inv * p0.x + 2f * inv * t * p1.x + t * t * p2.x
    val py = inv * inv * p0.y + 2f * inv * t * p1.y + t * t * p2.y
    drawCircle(color = edgeColor.copy(alpha = 0.35f), radius = 9f, center = Offset(px, py))
    drawCircle(color = Color.White, radius = 3.2f, center = Offset(px, py))
  }

  // Interactive 3D orbital nodes
  val breathe = 0.90f + 0.10f * sin(pulsePhase * 1.5f)
  flowGraph.nodes.forEachIndexed { idx, node ->
    val pt = projected[node.id] ?: return@forEachIndexed
    val center = Offset(pt.first, pt.second)
    val isSelected = selectedNodeId == node.id
    val nodeColor = when (node.kind) {
      FlowNodeKind.REVENUE_SOURCE -> EmeraldYield
      FlowNodeKind.VAULT_CORE -> ElectricCyan
      FlowNodeKind.PAYOUT_RAIL -> VaultGold
      FlowNodeKind.FEE_SINK -> CoralAlert
    }
    val baseRadius = when (node.kind) {
      FlowNodeKind.VAULT_CORE -> 17f
      FlowNodeKind.REVENUE_SOURCE -> 14f
      FlowNodeKind.PAYOUT_RAIL -> 13f
      FlowNodeKind.FEE_SINK -> 11f
    }
    val r = if (isSelected) baseRadius + 4f else baseRadius

    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(nodeColor.copy(alpha = 0.55f * breathe), Color.Transparent),
        center = center,
        radius = r * 2.2f,
      ),
      radius = r * 2.2f,
      center = center,
    )
    drawCircle(
      color = surfaceColor.copy(alpha = 0.92f),
      radius = r,
      center = center,
    )
    drawCircle(
      color = nodeColor,
      radius = r,
      center = center,
      style = Stroke(width = if (isSelected) 3.4f else 2.2f),
    )
    drawCircle(
      color = nodeColor.copy(alpha = 0.85f),
      radius = r * 0.42f,
      center = center,
    )

    val label = textMeasurer.measure(
      text = node.label,
      style = TextStyle(
        color = labelColor,
        fontSize = 8.sp,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.SemiBold,
      ),
    )
    drawRoundRect(
      color = surfaceColor.copy(alpha = 0.88f),
      topLeft = Offset(center.x - label.size.width * 0.5f - 4f, center.y + r + 3f),
      size = Size(label.size.width + 8f, label.size.height + 2f),
      cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
    )
    drawText(label, topLeft = Offset(center.x - label.size.width * 0.5f, center.y + r + 4f))

    targets += CockpitHitTarget(
      kind = CockpitHitKind.FLOW_NODE,
      id = node.id,
      index = idx,
      center = center,
      radiusPx = (r * 1.9f).coerceAtLeast(30f),
      depth = pos3d[node.id]?.z ?: 0f,
    )
  }
}
