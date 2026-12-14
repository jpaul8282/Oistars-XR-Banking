package com.example.ui.xr

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.formatCents
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class SpatialLayerFilter(val label: String) {
  ALL("All 3D"),
  BLOCKS("Blocks"),
  CASHFLOW("Cashflow"),
  RAILS("Payout Rails"),
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private enum class HitTargetKind { BLOCK, DESTINATION }

private data class ProjectedHitTarget(
  val id: String,
  val kind: HitTargetKind,
  val center: Offset,
  val radiusPx: Float,
  val depthOrder: Float,
)

@Composable
fun SpatialBankingCanvas(
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination> = emptyList(),
  transactions: List<BankTransaction> = emptyList(),
  selectedBlockId: String?,
  selectedDestinationId: String? = null,
  spatialGridEnabled: Boolean,
  isSpatialSessionActive: Boolean,
  onSelectBlock: (String?) -> Unit,
  onSelectDestination: (String?) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var yawRad by remember { mutableFloatStateOf(-0.38f) }
  var pitchRad by remember { mutableFloatStateOf(0.38f) }
  var activeLayer by remember { mutableStateOf(SpatialLayerFilter.ALL) }
  var projectedTargets by remember { mutableStateOf<List<ProjectedHitTarget>>(emptyList()) }
  val textMeasurer = rememberTextMeasurer()

  val infiniteTransition = rememberInfiniteTransition(label = "xr_float")
  val floatPhase by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = (Math.PI * 2.0).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 5200, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "float_phase",
  )

  val surfaceColor = MaterialTheme.colorScheme.surface
  val backgroundColor = MaterialTheme.colorScheme.background
  val primaryColor = MaterialTheme.colorScheme.primary
  val outlineColor = MaterialTheme.colorScheme.outline
  val labelTextColor = MaterialTheme.colorScheme.onBackground

  Surface(
    shape = MaterialTheme.shapes.large,
    color = surfaceColor,
    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.28f)),
    modifier = modifier
      .fillMaxWidth()
      .height(332.dp)
      .testTag("spatial_banking_canvas"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      Canvas(
        modifier = Modifier
          .fillMaxSize()
          .pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
              change.consume()
              yawRad += dragAmount.x * 0.008f
              pitchRad = (pitchRad + dragAmount.y * 0.006f).coerceIn(-0.85f, 1.15f)
            }
          }
          .pointerInput(projectedTargets) {
            detectTapGestures { tapOffset ->
              val hit =
                projectedTargets
                  .sortedBy { it.depthOrder }
                  .firstOrNull { bound ->
                    val dx = tapOffset.x - bound.center.x
                    val dy = tapOffset.y - bound.center.y
                    (dx * dx + dy * dy) <= (bound.radiusPx * bound.radiusPx)
                  }
              when (hit?.kind) {
                HitTargetKind.BLOCK -> {
                  onSelectDestination(null)
                  onSelectBlock(hit.id)
                }
                HitTargetKind.DESTINATION -> {
                  onSelectBlock(null)
                  onSelectDestination(hit.id)
                }
                null -> {
                  onSelectBlock(null)
                  onSelectDestination(null)
                }
              }
            }
          },
      ) {
        drawRect(
          brush = Brush.radialGradient(
            colors = listOf(
              primaryColor.copy(alpha = 0.16f),
              backgroundColor,
            ),
            center = Offset(size.width * 0.5f, size.height * 0.45f),
            radius = max(size.width, size.height) * 0.78f,
          ),
        )

        val cx = size.width * 0.5f
        val cy = size.height * 0.56f
        val scale = min(size.width, size.height) * 0.21f

        if (spatialGridEnabled) {
          drawSpatialFloorGrid(
            cx = cx,
            cy = cy,
            scale = scale,
            yaw = yawRad,
            pitch = pitchRad,
            gridColor = outlineColor.copy(alpha = 0.45f),
          )
        }

        val activeBlocks = blocks.take(6)
        val activeDestinations = destinations.take(5)
        val blockPositions = mutableMapOf<String, Vec3>()
        val destPositions = mutableMapOf<String, Vec3>()
        val targetsCollector = mutableListOf<ProjectedHitTarget>()

        // Compute 3D positions for blocks (inner treasury plane)
        val spacing = 1.55f
        val startX = -((max(1, activeBlocks.size) - 1) * spacing) / 2f
        val maxBal = activeBlocks.maxOfOrNull { max(1L, it.balanceCents) }?.toFloat() ?: 1f

        val preparedBlocks = activeBlocks.mapIndexed { idx, block ->
          val xPos = startX + idx * spacing
          val zPos = ((block.spatialDepthDp - 80L) / 140f).coerceIn(-1.1f, 1.1f)
          val ratio = (block.balanceCents.toFloat() / maxBal).coerceIn(0.25f, 1f)
          val halfH = 0.34f + ratio * 0.62f
          val floatY = sin(floatPhase + idx * 1.1f) * 0.05f
          val center3D = Vec3(xPos, -halfH + 0.44f + floatY, zPos)
          blockPositions[block.id] = center3D
          val rotatedCenter = rotateVec3(center3D, yawRad, pitchRad)
          Triple(block, center3D, halfH to rotatedCenter.z)
        }

        // Compute 3D positions for payout destinations along an outer orbital arc
        val railArcRadius = 3.1f
        val preparedDestinations = activeDestinations.mapIndexed { idx, dest ->
          val angle = if (activeDestinations.size == 1) {
            0.0
          } else {
            (-0.42 * PI) + (idx.toDouble() / (activeDestinations.size - 1)) * (0.84 * PI)
          }
          val xPos = (sin(angle) * railArcRadius).toFloat()
          val zPos = (cos(angle) * 1.65f + 1.15f).toFloat()
          val floatY = cos(floatPhase + idx * 0.9f) * 0.06f - 0.32f
          val center3D = Vec3(xPos, floatY, zPos)
          destPositions[dest.id] = center3D
          val rotatedCenter = rotateVec3(center3D, yawRad, pitchRad)
          Triple(dest, center3D, rotatedCenter.z)
        }

        val showBlocks = activeLayer == SpatialLayerFilter.ALL || activeLayer == SpatialLayerFilter.BLOCKS
        val showRails = activeLayer == SpatialLayerFilter.ALL || activeLayer == SpatialLayerFilter.RAILS
        val showFlows = activeLayer == SpatialLayerFilter.ALL || activeLayer == SpatialLayerFilter.CASHFLOW

        // Draw orbital destination clearing ring when rails are visible
        if (showRails && activeDestinations.isNotEmpty()) {
          drawOrbitalRing(
            cx = cx,
            cy = cy,
            scale = scale,
            yaw = yawRad,
            pitch = pitchRad,
            ringColor = EmeraldYield.copy(alpha = 0.25f),
          )
        }

        // Draw animated 3D transaction telemetry beams connecting blocks and payout destinations
        if (showFlows && transactions.isNotEmpty()) {
          val fallbackBlockPos = blockPositions.values.firstOrNull() ?: Vec3(0f, 0f, 0f)
          val fallbackDestPos = destPositions.values.firstOrNull() ?: Vec3(0f, -0.45f, 2.2f)
          transactions.take(8).forEachIndexed { idx, tx ->
            val srcPos = tx.sourceBlockId?.let { blockPositions[it] } ?: fallbackBlockPos
            val dstPos = when (tx.txTypeEnum) {
              TransactionType.BLOCK_TRANSFER -> tx.destinationId?.let { blockPositions[it] } ?: fallbackBlockPos
              TransactionType.DEPOSIT -> Vec3(srcPos.x, srcPos.y - 1.35f, srcPos.z - 0.8f)
              TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT ->
                tx.destinationId?.let { destPositions[it] } ?: fallbackDestPos
            }
            val beamColor = when {
              tx.statusEnum == TransactionStatus.PENDING -> VaultGold
              tx.txTypeEnum == TransactionType.DEPOSIT -> ElectricCyan
              tx.txTypeEnum == TransactionType.BLOCK_TRANSFER -> VioletEscrow
              else -> EmeraldYield
            }
            val progressT = ((floatPhase / (2f * PI.toFloat())) + idx * 0.17f) % 1f
            drawSpatialFlowArc(
              from3D = srcPos,
              to3D = dstPos,
              cx = cx,
              cy = cy,
              scale = scale,
              yaw = yawRad,
              pitch = pitchRad,
              color = beamColor,
              pulseProgress = if (tx.txTypeEnum == TransactionType.DEPOSIT) 1f - progressT else progressT,
              isPending = tx.statusEnum == TransactionStatus.PENDING,
            )
          }
        }

        if (activeBlocks.isEmpty() && activeDestinations.isEmpty()) {
          drawWireframeCube(
            center3D = Vec3(0f, 0f, 0f),
            halfW = 0.7f,
            halfH = 0.5f,
            halfD = 0.7f,
            cx = cx,
            cy = cy,
            scale = scale,
            yaw = yawRad + sin(floatPhase) * 0.06f,
            pitch = pitchRad,
            color = primaryColor.copy(alpha = 0.55f),
          )
        } else {
          if (showBlocks) {
            preparedBlocks
              .sortedByDescending { it.third.second }
              .forEach { (block, center3D, meta) ->
                val halfH = meta.first
                val depthOrder = meta.second
                val isSelected = block.id == selectedBlockId
                val screenCenter =
                  drawSpatialBlockCube(
                    center3D = center3D,
                    halfW = 0.54f,
                    halfH = halfH,
                    halfD = 0.54f,
                    cx = cx,
                    cy = cy,
                    scale = scale,
                    yaw = yawRad,
                    pitch = pitchRad,
                    accentColor = block.accentEnum.color,
                    isSelected = isSelected,
                    isLocked = block.statusEnum == BlockStatus.LOCKED,
                    label = formatCents(block.balanceCents, block.currencyEnum),
                    textMeasurer = textMeasurer,
                    labelTextColor = labelTextColor,
                  )
                targetsCollector.add(
                  ProjectedHitTarget(
                    id = block.id,
                    kind = HitTargetKind.BLOCK,
                    center = screenCenter,
                    radiusPx = scale * 0.72f,
                    depthOrder = depthOrder,
                  ),
                )
              }
          }

          if (showRails) {
            preparedDestinations
              .sortedByDescending { it.third }
              .forEach { (dest, center3D, depthOrder) ->
                val isSelected = dest.id == selectedDestinationId
                val screenCenter =
                  drawPayoutRailNode(
                    center3D = center3D,
                    cx = cx,
                    cy = cy,
                    scale = scale,
                    yaw = yawRad,
                    pitch = pitchRad,
                    isPrimary = dest.primaryDefault,
                    isSelected = isSelected,
                    label = "${dest.railEnum.name} ••${dest.accountLast4}",
                    textMeasurer = textMeasurer,
                    labelTextColor = labelTextColor,
                  )
                targetsCollector.add(
                  ProjectedHitTarget(
                    id = dest.id,
                    kind = HitTargetKind.DESTINATION,
                    center = screenCenter,
                    radiusPx = scale * 0.58f,
                    depthOrder = depthOrder,
                  ),
                )
              }
          }
          projectedTargets = targetsCollector
        }
      }

      // Top HUD Overlay
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = CircleShape,
          color = backgroundColor.copy(alpha = 0.82f),
          border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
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
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = if (isSpatialSessionActive) "OPENXR FULL SPACE" else "3D SPATIAL DASHBOARD",
              style = MaterialTheme.typography.labelSmall,
              color = primaryColor,
            )
          }
        }

        IconButton(
          onClick = {
            yawRad = -0.38f
            pitchRad = 0.38f
          },
          modifier = Modifier
            .size(48.dp)
            .testTag("reset_xr_camera_button"),
        ) {
          Surface(
            shape = CircleShape,
            color = backgroundColor.copy(alpha = 0.82f),
            border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.5f)),
          ) {
            Icon(
              imageVector = Icons.Rounded.CenterFocusStrong,
              contentDescription = "Reset 3D camera",
              tint = labelTextColor,
              modifier = Modifier.padding(8.dp).size(18.dp),
            )
          }
        }
      }

      // Bottom Layer Switcher + Orbit Hint
      Column(
        modifier = Modifier
          .align(Alignment.BottomStart)
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SpatialLayerFilter.entries.forEach { layer ->
            FilterChip(
              selected = activeLayer == layer,
              onClick = { activeLayer = layer },
              label = { Text(layer.label, style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.testTag("xr_layer_${layer.name.lowercase()}"),
            )
          }
        }
        Text(
          text = "Drag to orbit 3D cockpit • Tap blocks or payout rails • Beams track live cashflow",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

private fun rotateVec3(v: Vec3, yaw: Float, pitch: Float): Vec3 {
  val cosY = cos(yaw)
  val sinY = sin(yaw)
  val x1 = v.x * cosY - v.z * sinY
  val z1 = v.x * sinY + v.z * cosY

  val cosP = cos(pitch)
  val sinP = sin(pitch)
  val y2 = v.y * cosP - z1 * sinP
  val z2 = v.y * sinP + z1 * cosP
  return Vec3(x1, y2, z2)
}

private fun projectVec3(v: Vec3, cx: Float, cy: Float, scale: Float, yaw: Float, pitch: Float): Offset {
  val r = rotateVec3(v, yaw, pitch)
  val cameraDist = 6.8f
  val perspective = cameraDist / max(1.5f, cameraDist + r.z)
  return Offset(
    x = cx + r.x * scale * perspective,
    y = cy + r.y * scale * perspective,
  )
}

private fun DrawScope.drawSpatialFloorGrid(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  gridColor: Color,
) {
  val floorY = 0.98f
  val extent = 4.2f
  val step = 0.84f
  var v = -extent
  while (v <= extent + 0.01f) {
    val p1 = projectVec3(Vec3(v, floorY, -extent), cx, cy, scale, yaw, pitch)
    val p2 = projectVec3(Vec3(v, floorY, extent), cx, cy, scale, yaw, pitch)
    drawLine(color = gridColor, start = p1, end = p2, strokeWidth = 1.2f)

    val p3 = projectVec3(Vec3(-extent, floorY, v), cx, cy, scale, yaw, pitch)
    val p4 = projectVec3(Vec3(extent, floorY, v), cx, cy, scale, yaw, pitch)
    drawLine(color = gridColor, start = p3, end = p4, strokeWidth = 1.2f)
    v += step
  }
}

private fun DrawScope.drawOrbitalRing(
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  ringColor: Color,
) {
  val segments = 32
  val points = (0..segments).map { step ->
    val t = (-0.52 * PI) + (step.toDouble() / segments) * (1.04 * PI)
    val x = (sin(t) * 3.1).toFloat()
    val z = (cos(t) * 1.65 + 1.15).toFloat()
    projectVec3(Vec3(x, -0.32f, z), cx, cy, scale, yaw, pitch)
  }
  for (i in 0 until points.size - 1) {
    drawLine(
      color = ringColor,
      start = points[i],
      end = points[i + 1],
      strokeWidth = 2f,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f),
    )
  }
}

private fun DrawScope.drawSpatialFlowArc(
  from3D: Vec3,
  to3D: Vec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
  pulseProgress: Float,
  isPending: Boolean,
) {
  val start = projectVec3(from3D, cx, cy, scale, yaw, pitch)
  val end = projectVec3(to3D, cx, cy, scale, yaw, pitch)
  val mid3D = Vec3(
    x = (from3D.x + to3D.x) * 0.5f,
    y = min(from3D.y, to3D.y) - 0.95f,
    z = (from3D.z + to3D.z) * 0.5f,
  )
  val control = projectVec3(mid3D, cx, cy, scale, yaw, pitch)

  val path = Path().apply {
    moveTo(start.x, start.y)
    quadraticTo(control.x, control.y, end.x, end.y)
  }
  drawPath(
    path = path,
    color = color.copy(alpha = if (isPending) 0.48f else 0.34f),
    style = Stroke(
      width = if (isPending) 2.2f else 1.8f,
      cap = StrokeCap.Round,
      pathEffect = if (isPending) PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) else null,
    ),
  )

  val oneMinusT = 1f - pulseProgress
  val pulseX = oneMinusT * oneMinusT * start.x + 2 * oneMinusT * pulseProgress * control.x + pulseProgress * pulseProgress * end.x
  val pulseY = oneMinusT * oneMinusT * start.y + 2 * oneMinusT * pulseProgress * control.y + pulseProgress * pulseProgress * end.y
  drawCircle(color = color.copy(alpha = 0.32f), radius = 9f, center = Offset(pulseX, pulseY))
  drawCircle(color = color, radius = 4.2f, center = Offset(pulseX, pulseY))
}

private fun DrawScope.drawPayoutRailNode(
  center3D: Vec3,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  isPrimary: Boolean,
  isSelected: Boolean,
  label: String,
  textMeasurer: TextMeasurer,
  labelTextColor: Color,
): Offset {
  val screen = projectVec3(center3D, cx, cy, scale, yaw, pitch)
  val nodeColor = if (isPrimary) VaultGold else EmeraldYield
  val outerRadius = if (isSelected) 20f else if (isPrimary) 16f else 13f

  drawCircle(
    color = nodeColor.copy(alpha = if (isSelected) 0.38f else 0.2f),
    radius = outerRadius + 6f,
    center = screen,
  )
  drawCircle(
    color = nodeColor.copy(alpha = 0.85f),
    radius = outerRadius,
    center = screen,
    style = Stroke(width = if (isSelected) 3f else 2f),
  )
  drawCircle(
    color = if (isSelected) Color.White else nodeColor,
    radius = outerRadius * 0.45f,
    center = screen,
  )

  val measured = textMeasurer.measure(
    text = label,
    style = TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 9.sp,
      color = if (isSelected) Color.White else labelTextColor.copy(alpha = 0.9f),
    ),
  )
  val textTopLeft = Offset(
    x = (screen.x - measured.size.width / 2f).coerceIn(8f, size.width - measured.size.width - 8f),
    y = (screen.y + outerRadius + 6f).coerceIn(38f, size.height - measured.size.height - 54f),
  )
  drawText(measured, topLeft = textTopLeft)
  return screen
}

private fun DrawScope.drawWireframeCube(
  center3D: Vec3,
  halfW: Float,
  halfH: Float,
  halfD: Float,
  cx: Float,
  cy: Float,
  scale: Float,
  yaw: Float,
  pitch: Float,
  color: Color,
) {
  val corners = cubeCorners(center3D, halfW, halfH, halfD).map {
    projectVec3(it, cx, cy, scale, yaw, pitch)
  }
  val edges = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 0,
    4 to 5, 5 to 6, 6 to 7, 7 to 4,
    0 to 4, 1 to 5, 2 to 6, 3 to 7,
  )
  edges.forEach { (a, b) ->
    drawLine(color = color, start = corners[a], end = corners[b], strokeWidth = 2f, cap = StrokeCap.Round)
  }
}

private fun DrawScope.drawSpatialBlockCube(
  center3D: Vec3,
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
  isLocked: Boolean,
  label: String,
  textMeasurer: TextMeasurer,
  labelTextColor: Color,
): Offset {
  val worldCorners = cubeCorners(center3D, halfW, halfH, halfD)
  val rotated = worldCorners.map { rotateVec3(it, yaw, pitch) }
  val projected = worldCorners.map { projectVec3(it, cx, cy, scale, yaw, pitch) }

  val faces = listOf(
    listOf(0, 1, 2, 3) to 0.55f,
    listOf(4, 5, 6, 7) to 0.35f,
    listOf(0, 4, 7, 3) to 0.45f,
    listOf(1, 5, 6, 2) to 0.42f,
    listOf(0, 1, 5, 4) to 0.85f,
    listOf(3, 2, 6, 7) to 0.28f,
  )

  val sortedFaces =
    faces.sortedByDescending { (indices, _) ->
      indices.map { rotated[it].z }.average().toFloat()
    }

  sortedFaces.takeLast(4).forEach { (indices, shade) ->
    val path = Path().apply {
      moveTo(projected[indices[0]].x, projected[indices[0]].y)
      lineTo(projected[indices[1]].x, projected[indices[1]].y)
      lineTo(projected[indices[2]].x, projected[indices[2]].y)
      lineTo(projected[indices[3]].x, projected[indices[3]].y)
      close()
    }
    val baseAlpha = if (isSelected) 0.52f else if (isLocked) 0.22f else 0.34f
    drawPath(path = path, color = accentColor.copy(alpha = (baseAlpha * shade).coerceIn(0.12f, 0.72f)))
    drawPath(
      path = path,
      color = if (isSelected) Color.White.copy(alpha = 0.9f) else accentColor.copy(alpha = 0.85f),
      style = Stroke(width = if (isSelected) 3f else 1.6f),
    )
  }

  val topCenter = projectVec3(Vec3(center3D.x, center3D.y - halfH - 0.24f, center3D.z), cx, cy, scale, yaw, pitch)
  val measured = textMeasurer.measure(
    text = label,
    style = TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontWeight = FontWeight.Bold,
      fontSize = 10.sp,
      color = if (isSelected) Color.White else labelTextColor,
    ),
  )
  val textTopLeft = Offset(
    x = (topCenter.x - measured.size.width / 2f).coerceIn(8f, size.width - measured.size.width - 8f),
    y = (topCenter.y - measured.size.height / 2f).coerceIn(38f, size.height - measured.size.height - 54f),
  )
  drawText(measured, topLeft = textTopLeft)

  return projectVec3(center3D, cx, cy, scale, yaw, pitch)
}

private fun cubeCorners(c: Vec3, hw: Float, hh: Float, hd: Float): List<Vec3> = listOf(
  Vec3(c.x - hw, c.y - hh, c.z - hd),
  Vec3(c.x + hw, c.y - hh, c.z - hd),
  Vec3(c.x + hw, c.y + hh, c.z - hd),
  Vec3(c.x - hw, c.y + hh, c.z - hd),
  Vec3(c.x - hw, c.y - hh, c.z + hd),
  Vec3(c.x + hw, c.y - hh, c.z + hd),
  Vec3(c.x + hw, c.y + hh, c.z + hd),
  Vec3(c.x - hw, c.y + hh, c.z + hd),
)
