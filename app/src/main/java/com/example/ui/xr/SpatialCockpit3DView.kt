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
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ViewInAr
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
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.formatCents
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
  GROWTH_CURVE("Growth"),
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

private enum class CockpitHitKind { BLOCK, DESTINATION, MILESTONE, CATEGORY }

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
  modifier: Modifier = Modifier,
) {
  var activeLayers by remember(spatialGridEnabled) {
    mutableStateOf(
      buildSet {
        add(CockpitLayer.BLOCKS_AND_RAILS)
        add(CockpitLayer.GROWTH_CURVE)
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

  var scrubbedIndex by remember(activeTimeframe, showForecast, growthSeries.size) {
    mutableIntStateOf((growthDataset.points.size - 1).coerceAtLeast(0))
  }
  var selectedMilestoneIndex by remember(activeTimeframe) { mutableStateOf<Int?>(null) }
  var selectedCategoryName by remember { mutableStateOf<String?>(null) }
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
      CockpitKpiTile(
        label = "LIQUIDITY",
        value = formatCompactBalance(growthDataset.totalBalanceCents, defaultCurrency.symbol),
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

                when (hit?.kind) {
                  CockpitHitKind.BLOCK -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
                    onSelectDestination(null)
                    onSelectBlock(if (selectedBlockId == hit.id) null else hit.id)
                  }
                  CockpitHitKind.DESTINATION -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
                    onSelectBlock(null)
                    onSelectDestination(if (selectedDestinationId == hit.id) null else hit.id)
                  }
                  CockpitHitKind.CATEGORY -> {
                    selectedMilestoneIndex = null
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = if (selectedCategoryName == hit.id) null else hit.id
                  }
                  CockpitHitKind.MILESTONE -> {
                    onSelectBlock(null)
                    onSelectDestination(null)
                    selectedCategoryName = null
                    selectedMilestoneIndex = hit.index
                    scrubbedIndex = hit.index
                  }
                  null -> {
                    selectedMilestoneIndex = null
                    selectedCategoryName = null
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

          // Layer 4: Banking Block 3D Prisms & Orbital Payout Rails
          if (CockpitLayer.BLOCKS_AND_RAILS in activeLayers) {
            drawCockpitBlocksAndRails(
              blockMetrics = growthDataset.blockMetrics,
              destinations = destinations,
              selectedBlockId = selectedBlockId,
              selectedDestinationId = selectedDestinationId,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = effectiveYaw,
              pitch = animatedPitch,
              pulsePhase = pulsePhase,
              primaryColor = primaryColor,
              tertiaryColor = tertiaryColor,
              goldColor = VaultGold,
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
      visible = selectedBlockMetric != null || selectedDestination != null || selectedCategoryMetric != null || (selectedMilestoneIndex != null && inspectedMilestone != null),
      enter = expandVertically() + fadeIn(),
      exit = shrinkVertically() + fadeOut(),
    ) {
      SpatialElevation(elevation = SpatialElevationLevel.Level2) {
        when {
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
  CockpitLayer.GROWTH_CURVE -> Icons.AutoMirrored.Rounded.ShowChart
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
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  pulsePhase: Float,
  primaryColor: Color,
  tertiaryColor: Color,
  goldColor: Color,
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
