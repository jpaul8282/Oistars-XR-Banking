package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRateSeries
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@Composable
fun FxTrendSparklineCard(
  fromCurrency: String,
  toCurrency: String,
  history7d: FxHistoricalBundle?,
  history30d: FxHistoricalBundle?,
  isLoading: Boolean = false,
  accentColor: Color = MaterialTheme.colorScheme.primary,
  modifier: Modifier = Modifier,
) {
  var selectedDays by remember { mutableIntStateOf(7) }
  val activeSeries: FxRateSeries? = remember(fromCurrency, toCurrency, history7d, history30d, selectedDays) {
    val bundle = if (selectedDays == 7) history7d else history30d
    bundle?.buildPairSeries(fromCurrency, toCurrency)
  }
  val delta = activeSeries?.deltaPercent
  val trendColor = when {
    delta == null -> accentColor
    delta >= 0.0 -> EmeraldYield
    else -> CoralAlert
  }
  val rateFmt = if (toCurrency.equals("JPY", ignoreCase = true)) "%.2f" else "%.4f"

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, trendColor.copy(alpha = 0.35f)),
    modifier = modifier
      .fillMaxWidth()
      .testTag("fx_sparkline_card"),
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${fromCurrency.uppercase(Locale.US)}/${toCurrency.uppercase(Locale.US)} Trend",
            style = MaterialTheme.typography.labelLarge,
            fontFamily = JetBrainsMonoFontFamily,
          )
          if (delta != null) {
            val sign = if (delta >= 0.0) "+" else ""
            Text(
              text = "$sign${"%.2f".format(Locale.US, delta)}% (${selectedDays}d)",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFontFamily,
              fontWeight = FontWeight.Bold,
              color = trendColor,
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(
            selected = selectedDays == 7,
            onClick = { selectedDays = 7 },
            label = { Text("7D") },
            modifier = Modifier
              .height(48.dp)
              .testTag("fx_sparkline_7d"),
          )
          FilterChip(
            selected = selectedDays == 30,
            onClick = { selectedDays = 30 },
            label = { Text("30D") },
            modifier = Modifier
              .height(48.dp)
              .testTag("fx_sparkline_30d"),
          )
        }
      }

      if (activeSeries != null && activeSeries.points.size >= 2) {
        Canvas(
          modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("fx_sparkline_canvas"),
        ) {
          val pts = activeSeries.points
          val minR = activeSeries.minRate ?: return@Canvas
          val maxR = activeSeries.maxRate ?: return@Canvas
          val span = (maxR - minR).takeIf { it > 1e-9 } ?: 1.0
          val padX = 4f
          val padY = 6f
          val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
          val usableH = (size.height - padY * 2f).coerceAtLeast(1f)

          fun pointOffset(index: Int, rate: Double): Offset {
            val x = padX + (index.toFloat() / (pts.size - 1).toFloat()) * usableW
            val normY = ((rate - minR) / span).toFloat().coerceIn(0f, 1f)
            val y = padY + (1f - normY) * usableH
            return Offset(x, y)
          }

          val startOff = pointOffset(0, pts.first().rate)
          drawLine(
            color = trendColor.copy(alpha = 0.28f),
            start = Offset(padX, startOff.y),
            end = Offset(size.width - padX, startOff.y),
            strokeWidth = 1.2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
          )

          val linePath = Path()
          val fillPath = Path()
          pts.forEachIndexed { idx, p ->
            val off = pointOffset(idx, p.rate)
            if (idx == 0) {
              linePath.moveTo(off.x, off.y)
              fillPath.moveTo(off.x, size.height)
              fillPath.lineTo(off.x, off.y)
            } else {
              linePath.lineTo(off.x, off.y)
              fillPath.lineTo(off.x, off.y)
            }
          }
          fillPath.lineTo(size.width - padX, size.height)
          fillPath.close()

          drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
              colors = listOf(trendColor.copy(alpha = 0.26f), Color.Transparent),
            ),
          )
          drawPath(
            path = linePath,
            color = trendColor,
            style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
          val lastOff = pointOffset(pts.lastIndex, pts.last().rate)
          drawCircle(color = trendColor, radius = 4.5f, center = lastOff)
          drawCircle(color = Color.White, radius = 2f, center = lastOff)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Low ${rateFmt.format(Locale.US, activeSeries.minRate ?: 0.0)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "High ${rateFmt.format(Locale.US, activeSeries.maxRate ?: 0.0)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        Text(
          text = if (isLoading) {
            "Loading historical ECB FX rates..."
          } else {
            "Historical ${selectedDays}d FX series unavailable."
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
