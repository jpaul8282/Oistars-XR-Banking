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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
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
import com.example.data.model.formatCents
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class VaultHitKind { BLOCK, MILESTONE }

private data class VaultHitTarget(
  val kind: VaultHitKind,
  val id: String,
  val index: Int,
  val center: Offset,
  val radiusPx: Float,
  val depthOrder: Float,
)

@Composable
fun SpatialVaultGrowth3DView(
  blocks: List<BankingBlock>,
  transactions: List<BankTransaction>,
  defaultCurrency: CurrencyCode,
  selectedBlockId: String?,
  spatialGridEnabled: Boolean,
  isSpatialSessionActive: Boolean,
  onSelectBlock: (String?) -> Unit,
  onConfigureBlock: (BankingBlock) -> Unit = {},
  onCreateBlock: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var activeMode by remember { mutableStateOf(VaultInspectionMode.HYBRID) }
  var activeTimeframe by remember { mutableStateOf(VaultGrowthTimeframe.DAYS_30) }
  var showForecast by remember { mutableStateOf(true) }
  var autoOrbit by remember { mutableStateOf(false) }

  var yawRad by remember { mutableFloatStateOf(-0.42f) }
  var pitchRad by remember { mutableFloatStateOf(0.40f) }
  var zoom by remember { mutableFloatStateOf(1.0f) }

  val animatedZoom by animateFloatAsState(
    targetValue = zoom,
    animationSpec = spring(stiffness = 380f),
    label = "vault_growth_zoom",
  )

  val dataset = remember(blocks, transactions, activeTimeframe) {
    buildVaultGrowthDataset(
      blocks = blocks,
      transactions = transactions,
      timeframe = activeTimeframe,
    )
  }

  val displayedSeries = remember(dataset, showForecast) {
    if (showForecast) dataset.points + dataset.projectedPoints else dataset.points
  }

  var scrubbedIndex by remember(activeTimeframe, showForecast, displayedSeries.size) {
    mutableIntStateOf((dataset.points.size - 1).coerceAtLeast(0))
  }
  var selectedMilestoneIndex by remember(activeTimeframe) { mutableStateOf<Int?>(null) }
  var hitTargets by remember { mutableStateOf<List<VaultHitTarget>>(emptyList()) }

  val infiniteTransition = rememberInfiniteTransition(label = "vault_growth_ambient")
  val ambientPhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 14000, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "vault_ambient_phase",
  )
  val pulsePhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 4200, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "vault_pulse_phase",
  )

  val effectiveYaw = if (autoOrbit) yawRad + ambientPhase else yawRad
  val activePoint = displayedSeries.getOrNull(scrubbedIndex.coerceIn(0, max(0, displayedSeries.lastIndex)))
  val historicalScaleRatio = remember(activePoint, dataset.totalBalanceCents) {
    val total = dataset.totalBalanceCents
    if (total > 0L && activePoint != null) {
      (activePoint.balanceCents.toFloat() / total.toFloat()).coerceIn(0.15f, 1.35f)
    } else {
      1f
    }
  }

  val selectedBlockMetric = remember(dataset.blockMetrics, selectedBlockId) {
    dataset.blockMetrics.firstOrNull { it.block.id == selectedBlockId }
  }
  val inspectedMilestone = remember(displayedSeries, selectedMilestoneIndex, scrubbedIndex) {
    val idx = selectedMilestoneIndex ?: scrubbedIndex
    displayedSeries.getOrNull(idx)
  }

  val textMeasurer = rememberTextMeasurer()
  val surfaceColor = MaterialTheme.colorScheme.surface
  val bgColor = MaterialTheme.colorScheme.background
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
      .testTag("spatial_vault_growth_3d_view"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // KPI Summary Header Strip
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("vault_growth_kpi_strip"),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val growthPositive = dataset.periodDeltaCents >= 0L
      val growthColor = if (growthPositive) tertiaryColor else errorColor
      VaultKpiCard(
        label = "VAULT LIQUIDITY",
        value = formatCompactBalance(dataset.totalBalanceCents, defaultCurrency.symbol),
        accent = primaryColor,
        modifier = Modifier.weight(1f),
      )
      VaultKpiCard(
        label = "${activeTimeframe.label} GROWTH",
        value = "${if (growthPositive) "+" else ""}${"%.1f".format(Locale.US, dataset.periodGrowthPercent)}%",
        accent = growthColor,
        trailingIcon = if (growthPositive) {
          Icons.AutoMirrored.Rounded.TrendingUp
        } else {
          Icons.AutoMirrored.Rounded.TrendingDown
        },
        modifier = Modifier.weight(1f),
      )
      VaultKpiCard(
        label = "CAPACITY USED",
        value = "${dataset.overallUtilizationPercent.roundToInt()}%",
        accent = secondaryColor,
        modifier = Modifier.weight(1f),
      )
    }

    // Mode + Timeframe Controls (Horizontally scrollable, 48.dp touch targets)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      VaultInspectionMode.entries.forEach { mode ->
        FilterChip(
          selected = activeMode == mode,
          onClick = { activeMode = mode },
          leadingIcon = {
            val icon = when (mode) {
              VaultInspectionMode.HYBRID -> Icons.Rounded.ViewInAr
              VaultInspectionMode.BALANCE_TOWERS -> Icons.Rounded.Layers
              VaultInspectionMode.GROWTH_TRAJECTORY -> Icons.AutoMirrored.Rounded.ShowChart
            }
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
          modifier = Modifier
            .height(48.dp)
            .testTag("vault_growth_mode_${mode.name.lowercase()}"),
        )
      }
      FilterChip(
        selected = showForecast,
        onClick = { showForecast = !showForecast },
        label = { Text("Forecast", style = MaterialTheme.typography.labelSmall) },
        modifier = Modifier
          .height(48.dp)
          .testTag("vault_growth_forecast_toggle"),
      )
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      VaultGrowthTimeframe.entries.forEach { tf ->
        FilterChip(
          selected = activeTimeframe == tf,
          onClick = {
            activeTimeframe = tf
            selectedMilestoneIndex = null
          },
          label = { Text(tf.label, style = MaterialTheme.typography.labelSmall) },
          modifier = Modifier
            .height(48.dp)
            .testTag("vault_growth_tf_${tf.name.lowercase()}"),
        )
      }
    }

    // Main 3D Interactive Vault Viewport
    Surface(
      shape = MaterialTheme.shapes.extraLarge,
      color = surfaceColor,
      border = BorderStroke(1.2.dp, primaryColor.copy(alpha = 0.38f)),
      modifier = Modifier
        .fillMaxWidth()
        .height(344.dp)
        .testTag("vault_growth_3d_canvas"),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
              detectTransformGestures { _, pan, gestureZoom, _ ->
                if (autoOrbit) autoOrbit = false
                yawRad += pan.x * 0.0085f
                pitchRad = (pitchRad + pan.y * 0.0065f).coerceIn(-0.45f, 1.15f)
                zoom = (zoom * gestureZoom).coerceIn(0.65f, 1.85f)
              }
            }
            .pointerInput(hitTargets) {
              detectTapGestures { offset ->
                val hit = hitTargets
                  .sortedBy { it.depthOrder }
                  .firstOrNull { t ->
                    val dx = offset.x - t.center.x
                    val dy = offset.y - t.center.y
                    (dx * dx + dy * dy) <= (t.radiusPx * t.radiusPx)
                  }
                when (hit?.kind) {
                  VaultHitKind.BLOCK -> {
                    selectedMilestoneIndex = null
                    onSelectBlock(if (selectedBlockId == hit.id) null else hit.id)
                  }
                  VaultHitKind.MILESTONE -> {
                    onSelectBlock(null)
                    selectedMilestoneIndex = hit.index
                    scrubbedIndex = hit.index
                  }
                  null -> {
                    selectedMilestoneIndex = null
                    onSelectBlock(null)
                  }
                }
              }
            },
        ) {
          // Volumetric obsidian chamber radial lighting
          drawRect(
            brush = Brush.radialGradient(
              colors = listOf(
                primaryColor.copy(alpha = 0.18f),
                tertiaryColor.copy(alpha = 0.06f),
                bgColor,
              ),
              center = Offset(size.width * 0.5f, size.height * 0.42f),
              radius = max(size.width, size.height) * 0.85f,
            ),
          )

          val cx = size.width * 0.5f
          val cy = size.height * 0.60f
          val baseScale = min(size.width, size.height) * 0.195f * animatedZoom

          // Concentric XR Vault Chamber Rings
          if (spatialGridEnabled) {
            drawVaultChamberFloor(
              cx = cx,
              cy = cy,
              scale = baseScale,
              yaw = effectiveYaw,
              pitch = pitchRad,
              primaryColor = primaryColor,
              outlineColor = outlineColor,
              pulsePhase = pulsePhase,
            )
          }

          val newTargets = mutableListOf<VaultHitTarget>()
          val showTowers = activeMode == VaultInspectionMode.HYBRID || activeMode == VaultInspectionMode.BALANCE_TOWERS
          val showGrowthRibbon = activeMode == VaultInspectionMode.HYBRID || activeMode == VaultInspectionMode.GROWTH_TRAJECTORY

          // 3D Account Growth Elevation Ribbon (sweeping behind vault towers in HYBRID mode, centered in GROWTH mode)
          if (showGrowthRibbon && displayedSeries.isNotEmpty()) {
            val zPlane = if (activeMode == VaultInspectionMode.HYBRID) -1.55f else 0f
            val ribbonTargets = drawGrowthRibbon3D(
              series = displayedSeries,
              activeIndex = selectedMilestoneIndex ?: scrubbedIndex,
              currencySymbol = defaultCurrency.symbol,
              cx = cx,
              cy = cy,
              scale = baseScale,
              yaw = effectiveYaw,
              pitch = pitchRad,
              zPlane = zPlane,
              pulsePhase = pulsePhase,
              positiveColor = tertiaryColor,
              accentColor = primaryColor,
              forecastColor = secondaryColor,
              negativeColor = errorColor,
              labelColor = onSurfaceColor,
              textMeasurer = textMeasurer,
            )
            newTargets.addAll(ribbonTargets)
          }

          // 3D Translucent Glass Balance Towers inside the Vault Chamber
          if (showTowers && dataset.blockMetrics.isNotEmpty()) {
            val metrics = dataset.blockMetrics.take(7)
            val count = metrics.size
            val ringRadius = when {
              count <= 1 -> 0f
              count <= 3 -> 1.55f
              else -> 1.95f
            }
            val zCenterShift = if (activeMode == VaultInspectionMode.HYBRID) 0.55f else 0f

            val prepared = metrics.mapIndexed { idx, metric ->
              val angle = if (count == 1) {
                0.0
              } else {
                (idx.toDouble() / count.toDouble()) * 2.0 * PI + 0.35
              }
              val px = (cos(angle) * ringRadius).toFloat()
              val pz = (sin(angle) * ringRadius * 0.72f + zCenterShift).toFloat()
              val floatBob = sin(pulsePhase + idx * 0.9f) * 0.045f
              val rot = rotateVaultVec3(VaultVec3(px, -0.4f + floatBob, pz), effectiveYaw, pitchRad)
              Triple(metric, VaultVec3(px, floatBob, pz), rot.z)
            }

            // Sort back-to-front by rotated depth
            prepared.sortedByDescending { it.third }.forEach { (metric, basePos, depthZ) ->
              val isSelected = metric.block.id == selectedBlockId
              val towerHeightCap = 1.65f
              val capH = (0.65f + (metric.block.allocatedLimitCents.toFloat() / max(1f, metrics.maxOf { it.block.allocatedLimitCents.toFloat() })) * towerHeightCap).coerceIn(0.65f, 2.35f)
              val fillFrac = (metric.utilizationPercent / 100f * historicalScaleRatio).coerceIn(0.08f, 1.0f)
              val fillH = capH * fillFrac
              val screenCenter = drawGlassVaultTower(
                baseCenter3D = basePos,
                halfW = 0.44f,
                halfD = 0.44f,
                capHeight = capH,
                fillHeight = fillH,
                accentColor = metric.block.accentEnum.color,
                isSelected = isSelected,
                isLocked = metric.block.statusEnum == BlockStatus.LOCKED,
                pulsePhase = pulsePhase,
                cx = cx,
                cy = cy,
                scale = baseScale,
                yaw = effectiveYaw,
                pitch = pitchRad,
                label = formatCompactBalance(
                  cents = (metric.block.balanceCents * historicalScaleRatio).toLong(),
                  symbol = metric.block.currencyEnum.symbol,
                ),
                labelColor = onSurfaceColor,
                textMeasurer = textMeasurer,
              )
              newTargets.add(
                VaultHitTarget(
                  kind = VaultHitKind.BLOCK,
                  id = metric.block.id,
                  index = -1,
                  center = screenCenter,
                  radiusPx = baseScale * 0.68f,
                  depthOrder = depthZ,
                ),
              )
            }
          } else if (dataset.blockMetrics.isEmpty() && !dataset.hasRealTransactions) {
            drawEmptyVaultHologram(
              cx = cx,
              cy = cy - 18f,
              scale = baseScale,
              yaw = effectiveYaw + sin(pulsePhase) * 0.08f,
              pitch = pitchRad,
              color = primaryColor.copy(alpha = 0.65f),
            )
          }

          hitTargets = newTargets
        }

        // Top-Left XR Status Pill
        Surface(
          shape = CircleShape,
          color = bgColor.copy(alpha = 0.84f),
          border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
          modifier = Modifier
            .align(Alignment.TopStart)
            .padding(12.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
              text = if (isSpatialSessionActive) "OPENXR VAULT CHAMBER" else "3D INTERACTIVE VAULT",
              style = MaterialTheme.typography.labelSmall,
              color = primaryColor,
            )
          }
        }

        // Empty State Guidance Overlay when no blocks or transactions exist yet
        if (!dataset.hasBlocks && !dataset.hasRealTransactions) {
          Surface(
            shape = MaterialTheme.shapes.large,
            color = bgColor.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.5f)),
            modifier = Modifier
              .align(Alignment.Center)
              .padding(horizontal = 24.dp),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Your 3D Vault is ready",
                style = MaterialTheme.typography.titleMedium,
                color = onSurfaceColor,
              )
              Text(
                text = "Add a banking block or record a deposit to sculpt live balance towers and growth curves.",
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
              )
              FilledTonalButton(
                onClick = onCreateBlock,
                modifier = Modifier
                  .height(48.dp)
                  .testTag("vault_growth_empty_create_block"),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Create First Block")
              }
            }
          }
        }

        // Top-Right Camera Control Cluster (48.dp targets)
        Row(
          modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = { autoOrbit = !autoOrbit },
            modifier = Modifier
              .size(48.dp)
              .testTag("vault_growth_auto_orbit_button"),
          ) {
            Icon(
              imageVector = if (autoOrbit) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (autoOrbit) "Pause 3D auto-orbit" else "Start 3D auto-orbit",
              tint = if (autoOrbit) tertiaryColor else onSurfaceColor,
              modifier = Modifier.size(20.dp),
            )
          }
          IconButton(
            onClick = { zoom = (zoom - 0.18f).coerceIn(0.65f, 1.85f) },
            modifier = Modifier
              .size(48.dp)
              .testTag("vault_growth_zoom_out_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Remove,
              contentDescription = "Zoom out 3D vault",
              tint = onSurfaceColor,
              modifier = Modifier.size(20.dp),
            )
          }
          IconButton(
            onClick = { zoom = (zoom + 0.18f).coerceIn(0.65f, 1.85f) },
            modifier = Modifier
              .size(48.dp)
              .testTag("vault_growth_zoom_in_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Add,
              contentDescription = "Zoom in 3D vault",
              tint = onSurfaceColor,
              modifier = Modifier.size(20.dp),
            )
          }
          IconButton(
            onClick = {
              autoOrbit = false
              yawRad = -0.42f
              pitchRad = 0.40f
              zoom = 1.0f
            },
            modifier = Modifier
              .size(48.dp)
              .testTag("vault_growth_reset_camera_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.CenterFocusStrong,
              contentDescription = "Reset 3D vault camera",
              tint = primaryColor,
              modifier = Modifier.size(20.dp),
            )
          }
        }

        // Bottom Gesture Hint
        Text(
          text = "Drag to orbit • Pinch to zoom • Tap towers or milestones to inspect",
          style = MaterialTheme.typography.labelSmall,
          color = onSurfaceVariant.copy(alpha = 0.85f),
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 10.dp, start = 12.dp, end = 12.dp),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    // Historical Timeline Scrubber
    if (displayedSeries.size > 1) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = activePoint?.fullDateLabel ?: "Timeline",
              style = MaterialTheme.typography.labelMedium,
              color = if (activePoint?.isProjected == true) secondaryColor else primaryColor,
              modifier = Modifier.testTag("vault_growth_scrubbed_date"),
            )
            Text(
              text = activePoint?.let {
                formatCents(it.balanceCents, defaultCurrency)
              } ?: formatCents(dataset.totalBalanceCents, defaultCurrency),
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = onSurfaceColor,
              modifier = Modifier.testTag("vault_growth_scrubbed_balance"),
            )
          }
          Slider(
            value = scrubbedIndex.toFloat().coerceIn(0f, displayedSeries.lastIndex.toFloat()),
            onValueChange = { v ->
              val next = v.roundToInt().coerceIn(0, displayedSeries.lastIndex)
              scrubbedIndex = next
              selectedMilestoneIndex = next
            },
            valueRange = 0f..displayedSeries.lastIndex.toFloat(),
            steps = (displayedSeries.size - 2).coerceAtLeast(0),
            colors = SliderDefaults.colors(
              thumbColor = if (activePoint?.isProjected == true) secondaryColor else primaryColor,
              activeTrackColor = if (activePoint?.isProjected == true) secondaryColor else primaryColor,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("vault_growth_timeline_slider"),
          )
        }
      }
    }

    // Elevated Inspector Card (SpatialElevation elevates in XR Full Space)
    AnimatedVisibility(
      visible = selectedBlockMetric != null || inspectedMilestone != null,
      enter = fadeIn() + expandVertically(),
      exit = fadeOut() + shrinkVertically(),
    ) {
      SpatialElevation(elevation = SpatialElevationLevel.Level2) {
        if (selectedBlockMetric != null) {
          val metric = selectedBlockMetric
          val block = metric.block
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.5.dp, block.accentEnum.color.copy(alpha = 0.72f)),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("vault_growth_block_inspector"),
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
                    text = "VAULT TOWER • ${block.blockTypeEnum.label.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = block.accentEnum.color,
                  )
                  Text(
                    text = block.blockName,
                    style = MaterialTheme.typography.titleMedium,
                    color = onSurfaceColor,
                  )
                }
                IconButton(
                  onClick = { onSelectBlock(null) },
                  modifier = Modifier.size(48.dp),
                ) {
                  Icon(Icons.Rounded.Close, contentDescription = "Close block inspector")
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = formatCents(block.balanceCents, block.currencyEnum),
                  style = MaterialTheme.typography.headlineSmall,
                  color = onSurfaceColor,
                )
                Text(
                  text = "${"%.1f".format(Locale.US, metric.sharePercent)}% of Vault",
                  style = MaterialTheme.typography.labelMedium,
                  color = block.accentEnum.color,
                )
              }
              LinearProgressIndicator(
                progress = { (metric.utilizationPercent / 100f).coerceIn(0f, 1f) },
                color = block.accentEnum.color,
                trackColor = outlineColor.copy(alpha = 0.25f),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(6.dp)
                  .clip(CircleShape),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${metric.utilizationPercent.roundToInt()}% of ${formatCents(block.allocatedLimitCents, block.currencyEnum)} cap • Z ${block.spatialDepthDp}dp",
                  style = MaterialTheme.typography.bodySmall,
                  color = onSurfaceVariant,
                  modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                  onClick = { onConfigureBlock(block) },
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("vault_growth_configure_block_button"),
                ) {
                  Text("Configure")
                }
              }
            }
          }
        } else if (inspectedMilestone != null) {
          val m = inspectedMilestone
          val positive = m.growthPercentFromStart >= 0f
          val badgeColor = when {
            m.isProjected -> secondaryColor
            positive -> tertiaryColor
            else -> errorColor
          }
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.2.dp, badgeColor.copy(alpha = 0.55f)),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("vault_growth_milestone_inspector"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
              ) {
                Text(
                  text = if (m.isProjected) {
                    "PROJECTED TRAJECTORY • ${m.fullDateLabel.uppercase()}"
                  } else {
                    "CHECKPOINT • ${m.fullDateLabel.uppercase()}"
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = badgeColor,
                )
                Text(
                  text = formatCents(m.balanceCents, defaultCurrency),
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.Bold,
                  color = onSurfaceColor,
                )
                Text(
                  text = if (m.isProjected) {
                    "Est. pace ${formatSignedCompactCurrency(m.netDeltaCents, defaultCurrency.symbol)}/period based on recent cashflow"
                  } else {
                    "In ${formatCompactBalance(m.inflowCents, defaultCurrency.symbol)} • Out ${formatCompactBalance(m.outflowCents, defaultCurrency.symbol)} • ${m.txCount} tx"
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = onSurfaceVariant,
                )
              }
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = badgeColor.copy(alpha = 0.16f),
              ) {
                Text(
                  text = "${if (positive) "+" else ""}${"%.1f".format(Locale.US, m.growthPercentFromStart)}%",
                  style = MaterialTheme.typography.labelLarge,
                  color = badgeColor,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun VaultKpiCard(
  label: String,
  value: String,
  accent: Color,
  trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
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
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = accent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        if (trailingIcon != null) {
          Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(13.dp),
          )
        }
      }
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun DrawScope.drawVaultChamberFloor(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  primaryColor: Color,
  outlineColor: Color,
  pulsePhase: Float,
) {
  val rings = listOf(1.25f, 2.35f, 3.25f)
  rings.forEachIndexed { i, r ->
    val path = Path()
    val steps = 48
    for (s in 0..steps) {
      val a = (s.toDouble() / steps.toDouble()) * 2.0 * PI
      val pt = projectVaultPoint(
        VaultVec3((cos(a) * r).toFloat(), 0.25f, (sin(a) * r * 0.78f).toFloat()),
        cx,
        cy,
        scale,
        yaw,
        pitch,
      )
      if (s == 0) path.moveTo(pt.first, pt.second) else path.lineTo(pt.first, pt.second)
    }
    val alpha = if (i == 0) 0.30f + 0.08f * sin(pulsePhase) else if (i == 1) 0.24f else 0.16f
    drawPath(
      path = path,
      color = if (i == 0) primaryColor.copy(alpha = alpha) else outlineColor.copy(alpha = alpha + 0.1f),
      style = Stroke(
        width = if (i == 0) 1.8f else 1.2f,
        pathEffect = if (i == 2) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null,
      ),
    )
  }

  // Radial spoke lines across the chamber floor
  for (k in 0 until 8) {
    val a = (k.toDouble() / 8.0) * 2.0 * PI
    val p0 = projectVaultPoint(VaultVec3(0f, 0.25f, 0f), cx, cy, scale, yaw, pitch)
    val p1 = projectVaultPoint(
      VaultVec3((cos(a) * 3.25f).toFloat(), 0.25f, (sin(a) * 3.25f * 0.78f).toFloat()),
      cx,
      cy,
      scale,
      yaw,
      pitch,
    )
    drawLine(
      color = outlineColor.copy(alpha = 0.2f),
      start = Offset(p0.first, p0.second),
      end = Offset(p1.first, p1.second),
      strokeWidth = 1f,
    )
  }
}

private fun DrawScope.drawGlassVaultTower(
  baseCenter3D: VaultVec3,
  halfW: Float,
  halfD: Float,
  capHeight: Float,
  fillHeight: Float,
  accentColor: Color,
  isSelected: Boolean,
  isLocked: Boolean,
  pulsePhase: Float,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  label: String,
  labelColor: Color,
  textMeasurer: TextMeasurer,
): Offset {
  val floorY = baseCenter3D.y + 0.25f
  val capTopY = floorY - capHeight
  val fillTopY = floorY - fillHeight

  fun corners(yTop: Float, yBottom: Float): List<Offset> {
    val pts = listOf(
      VaultVec3(baseCenter3D.x - halfW, yTop, baseCenter3D.z - halfD),
      VaultVec3(baseCenter3D.x + halfW, yTop, baseCenter3D.z - halfD),
      VaultVec3(baseCenter3D.x + halfW, yTop, baseCenter3D.z + halfD),
      VaultVec3(baseCenter3D.x - halfW, yTop, baseCenter3D.z + halfD),
      VaultVec3(baseCenter3D.x - halfW, yBottom, baseCenter3D.z - halfD),
      VaultVec3(baseCenter3D.x + halfW, yBottom, baseCenter3D.z - halfD),
      VaultVec3(baseCenter3D.x + halfW, yBottom, baseCenter3D.z + halfD),
      VaultVec3(baseCenter3D.x - halfW, yBottom, baseCenter3D.z + halfD),
    )
    return pts.map { p ->
      val (sx, sy) = projectVaultPoint(p, cx, cy, scale, yaw, pitch)
      Offset(sx, sy)
    }
  }

  val capCorners = corners(capTopY, floorY)
  val fillCorners = corners(fillTopY, floorY)

  // Translucent outer capacity wireframe prism
  val edges = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 0,
    4 to 5, 5 to 6, 6 to 7, 7 to 4,
    0 to 4, 1 to 5, 2 to 6, 3 to 7,
  )
  edges.forEach { (a, b) ->
    drawLine(
      color = accentColor.copy(alpha = if (isSelected) 0.65f else 0.26f),
      start = capCorners[a],
      end = capCorners[b],
      strokeWidth = if (isSelected) 2f else 1.2f,
      pathEffect = if (a < 4 && b >= 4) PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) else null,
    )
  }

  // Solid volumetric filled inner balance prism (painter's sorted side faces)
  val faces = listOf(
    intArrayOf(0, 1, 5, 4) to 0.72f,
    intArrayOf(1, 2, 6, 5) to 0.56f,
    intArrayOf(2, 3, 7, 6) to 0.85f,
    intArrayOf(3, 0, 4, 7) to 0.62f,
  )
  faces.forEach { (idx, shade) ->
    val path = Path().apply {
      moveTo(fillCorners[idx[0]].x, fillCorners[idx[0]].y)
      lineTo(fillCorners[idx[1]].x, fillCorners[idx[1]].y)
      lineTo(fillCorners[idx[2]].x, fillCorners[idx[2]].y)
      lineTo(fillCorners[idx[3]].x, fillCorners[idx[3]].y)
      close()
    }
    drawPath(
      path = path,
      brush = Brush.verticalGradient(
        colors = listOf(
          accentColor.copy(alpha = (0.72f * shade) + if (isSelected) 0.18f else 0f),
          accentColor.copy(alpha = (0.30f * shade) + if (isSelected) 0.12f else 0f),
        ),
      ),
    )
    drawPath(
      path = path,
      color = accentColor.copy(alpha = if (isSelected) 0.95f else 0.55f),
      style = Stroke(width = if (isSelected) 2.2f else 1.1f),
    )
  }

  // Luminous top liquid surface
  val topPath = Path().apply {
    moveTo(fillCorners[0].x, fillCorners[0].y)
    lineTo(fillCorners[1].x, fillCorners[1].y)
    lineTo(fillCorners[2].x, fillCorners[2].y)
    lineTo(fillCorners[3].x, fillCorners[3].y)
    close()
  }
  drawPath(
    path = topPath,
    color = accentColor.copy(alpha = if (isSelected) 0.95f else 0.78f),
  )

  // Gold orbital security halo around LOCKED blocks
  if (isLocked) {
    val haloPath = Path()
    val steps = 24
    val rHalo = max(halfW, halfD) * 1.38f
    val yHalo = fillTopY - 0.12f + sin(pulsePhase * 1.2f) * 0.04f
    for (s in 0..steps) {
      val a = (s.toDouble() / steps.toDouble()) * 2.0 * PI
      val pt = projectVaultPoint(
        VaultVec3(
          baseCenter3D.x + (cos(a) * rHalo).toFloat(),
          yHalo,
          baseCenter3D.z + (sin(a) * rHalo).toFloat(),
        ),
        cx,
        cy,
        scale,
        yaw,
        pitch,
      )
      if (s == 0) haloPath.moveTo(pt.first, pt.second) else haloPath.lineTo(pt.first, pt.second)
    }
    drawPath(
      path = haloPath,
      color = VaultGold.copy(alpha = 0.85f),
      style = Stroke(width = 2.2f),
    )
  }

  val centerTop = projectVaultPoint(
    VaultVec3(baseCenter3D.x, fillTopY - 0.22f, baseCenter3D.z),
    cx,
    cy,
    scale,
    yaw,
    pitch,
  )
  val hitCenter = projectVaultPoint(
    VaultVec3(baseCenter3D.x, (fillTopY + floorY) * 0.5f, baseCenter3D.z),
    cx,
    cy,
    scale,
    yaw,
    pitch,
  )

  val textResult = textMeasurer.measure(
    text = label,
    style = TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = if (isSelected) 11.sp else 9.5.sp,
      fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
      color = if (isSelected) accentColor else labelColor.copy(alpha = 0.92f),
    ),
  )
  drawText(
    textLayoutResult = textResult,
    topLeft = Offset(
      centerTop.first - textResult.size.width / 2f,
      centerTop.second - textResult.size.height,
    ),
  )

  return Offset(hitCenter.first, hitCenter.second)
}

private fun DrawScope.drawGrowthRibbon3D(
  series: List<VaultGrowthPoint>,
  activeIndex: Int,
  currencySymbol: String,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  zPlane: Float,
  pulsePhase: Float,
  positiveColor: Color,
  accentColor: Color,
  forecastColor: Color,
  negativeColor: Color,
  labelColor: Color,
  textMeasurer: TextMeasurer,
): List<VaultHitTarget> {
  val floorY = 0.25f
  val minBal = series.minOf { it.balanceCents }
  val maxBal = series.maxOf { it.balanceCents }
  val span = max(1L, maxBal - minBal)
  val totalWidth = 5.4f
  val stepX = if (series.size > 1) totalWidth / (series.size - 1) else 0f
  val startX = -totalWidth / 2f

  val projectedTop = mutableListOf<Offset>()
  val projectedBase = mutableListOf<Offset>()
  val depths = mutableListOf<Float>()

  series.forEachIndexed { idx, pt ->
    val norm = if (maxBal == minBal) 0.55f else ((pt.balanceCents - minBal).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    val yTop = floorY - (0.35f + norm * 1.95f)
    val x = startX + idx * stepX
    val top3D = VaultVec3(x, yTop, zPlane)
    val base3D = VaultVec3(x, floorY, zPlane)
    val (tx, ty) = projectVaultPoint(top3D, cx, cy, scale, yaw, pitch)
    val (bx, by) = projectVaultPoint(base3D, cx, cy, scale, yaw, pitch)
    projectedTop.add(Offset(tx, ty))
    projectedBase.add(Offset(bx, by))
    depths.add(rotateVaultVec3(top3D, yaw, pitch).z)
  }

  val isOverallPositive = series.last().balanceCents >= series.first().balanceCents
  val lineColor = if (isOverallPositive) positiveColor else negativeColor

  // Semi-transparent vertical curtain fill under actual historical curve
  val actualLastIdx = series.indexOfLast { !it.isProjected }.coerceAtLeast(0)
  if (actualLastIdx >= 1) {
    val curtainPath = Path().apply {
      moveTo(projectedBase[0].x, projectedBase[0].y)
      for (i in 0..actualLastIdx) {
        lineTo(projectedTop[i].x, projectedTop[i].y)
      }
      lineTo(projectedBase[actualLastIdx].x, projectedBase[actualLastIdx].y)
      close()
    }
    drawPath(
      path = curtainPath,
      brush = Brush.verticalGradient(
        colors = listOf(
          lineColor.copy(alpha = 0.34f),
          accentColor.copy(alpha = 0.04f),
        ),
      ),
    )

    val spinePath = Path().apply {
      moveTo(projectedTop[0].x, projectedTop[0].y)
      for (i in 1..actualLastIdx) {
        lineTo(projectedTop[i].x, projectedTop[i].y)
      }
    }
    drawPath(
      path = spinePath,
      color = lineColor,
      style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }

  // Dashed forecast trajectory segment
  if (actualLastIdx < series.lastIndex) {
    val forecastPath = Path().apply {
      moveTo(projectedTop[actualLastIdx].x, projectedTop[actualLastIdx].y)
      for (i in (actualLastIdx + 1)..series.lastIndex) {
        lineTo(projectedTop[i].x, projectedTop[i].y)
      }
    }
    drawPath(
      path = forecastPath,
      color = forecastColor.copy(alpha = 0.9f),
      style = Stroke(
        width = 2.6f,
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f)),
      ),
    )
  }

  val targets = mutableListOf<VaultHitTarget>()
  series.forEachIndexed { idx, pt ->
    val top = projectedTop[idx]
    val base = projectedBase[idx]
    val isActive = idx == activeIndex
    val dotColor = if (pt.isProjected) forecastColor else if (isActive) ElectricCyan else lineColor

    // Vertical drop stem for active or every milestone node
    drawLine(
      color = dotColor.copy(alpha = if (isActive) 0.72f else 0.18f),
      start = top,
      end = base,
      strokeWidth = if (isActive) 1.8f else 1f,
      pathEffect = if (isActive) null else PathEffect.dashPathEffect(floatArrayOf(4f, 5f)),
    )

    if (isActive) {
      val haloRadius = 11f + sin(pulsePhase * 2f) * 3f
      drawCircle(
        color = dotColor.copy(alpha = 0.28f),
        radius = haloRadius,
        center = top,
      )
    }
    drawCircle(
      color = dotColor,
      radius = if (isActive) 6.5f else 4.2f,
      center = top,
    )

    // Render concise milestone value above active node and start/end labels below
    if (isActive || idx == 0 || idx == series.lastIndex) {
      val lbl = if (isActive) {
        formatCompactBalance(pt.balanceCents, currencySymbol)
      } else {
        pt.label
      }
      val measured = textMeasurer.measure(
        text = lbl,
        style = TextStyle(
          fontFamily = JetBrainsMonoFontFamily,
          fontSize = if (isActive) 10.sp else 9.sp,
          fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
          color = if (isActive) dotColor else labelColor.copy(alpha = 0.75f),
        ),
      )
      val yOffset = if (isActive) top.y - measured.size.height - 8f else base.y + 4f
      drawText(
        textLayoutResult = measured,
        topLeft = Offset(top.x - measured.size.width / 2f, yOffset),
      )
    }

    targets.add(
      VaultHitTarget(
        kind = VaultHitKind.MILESTONE,
        id = "milestone_${pt.index}",
        index = idx,
        center = top,
        radiusPx = 28f,
        depthOrder = depths[idx],
      ),
    )
  }

  return targets
}

private fun DrawScope.drawEmptyVaultHologram(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
) {
  val r = 1.0f
  val pts = listOf(
    VaultVec3(-r, -r, -r), VaultVec3(r, -r, -r), VaultVec3(r, -r, r), VaultVec3(-r, -r, r),
    VaultVec3(-r, r, -r), VaultVec3(r, r, -r), VaultVec3(r, r, r), VaultVec3(-r, r, r),
  ).map { p ->
    val (sx, sy) = projectVaultPoint(p, cx, cy, scale, yaw, pitch)
    Offset(sx, sy)
  }
  val edges = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 0,
    4 to 5, 5 to 6, 6 to 7, 7 to 4,
    0 to 4, 1 to 5, 2 to 6, 3 to 7,
  )
  edges.forEach { (a, b) ->
    drawLine(color = color, start = pts[a], end = pts[b], strokeWidth = 1.8f)
  }
}
