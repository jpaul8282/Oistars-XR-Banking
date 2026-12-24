package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.currencyAccentColor
import com.example.data.network.currencyDisplaySymbol
import com.example.notifications.FxAlertDirection
import com.example.notifications.FxRateAlert
import com.example.ui.components.FxTrendSparklineCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private val CONVERTER_CURRENCIES = listOf("EUR", "USD", "GBP", "CHF", "JPY", "CAD", "AUD")

@Composable
fun FxConverterDialog(
  initialFromCurrency: String = "EUR",
  initialToCurrency: String = "USD",
  fxSnapshot: FxRatesSnapshot?,
  fxAlerts: List<FxRateAlert> = emptyList(),
  canTransferBetweenBlocks: Boolean = false,
  onSaveAlert: (base: String, quote: String, direction: FxAlertDirection, targetRate: Double) -> Unit = { _, _, _, _ -> },
  onDeleteAlert: (alertId: String) -> Unit = {},
  onOpenBlockTransfer: () -> Unit = {},
  onRefreshFx: () -> Unit = {},
  history7d: FxHistoricalBundle? = null,
  history30d: FxHistoricalBundle? = null,
  isLoadingHistory: Boolean = false,
  onDismiss: () -> Unit,
) {
  var fromCurrency by remember { mutableStateOf(initialFromCurrency.uppercase(Locale.US)) }
  var toCurrency by remember {
    mutableStateOf(
      if (initialToCurrency.equals(initialFromCurrency, ignoreCase = true)) {
        if (fromCurrency == "EUR") "USD" else "EUR"
      } else {
        initialToCurrency.uppercase(Locale.US)
      },
    )
  }
  var amountInput by remember { mutableStateOf("1000") }
  var targetRateInput by remember { mutableStateOf("") }
  var alertDirection by remember { mutableStateOf(FxAlertDirection.AT_OR_ABOVE) }
  var alertError by remember { mutableStateOf<String?>(null) }

  val amountCents = remember(amountInput) {
    val clean = amountInput.trim().replace(",", ".")
    runCatching {
      val bd = BigDecimal(clean)
      if (bd.signum() > 0) bd.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact() else null
    }.getOrNull()
  }
  val crossRate = remember(fxSnapshot, fromCurrency, toCurrency) {
    fxSnapshot?.crossRate(fromCurrency, toCurrency)
  }
  val inverseRate = remember(fxSnapshot, fromCurrency, toCurrency) {
    fxSnapshot?.crossRate(toCurrency, fromCurrency)
  }
  val convertedCents = remember(fxSnapshot, amountCents, fromCurrency, toCurrency) {
    if (amountCents != null && fxSnapshot != null) {
      fxSnapshot.convertBetweenCents(amountCents, fromCurrency, toCurrency)
    } else {
      null
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.CurrencyExchange, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("Live FX Converter", style = MaterialTheme.typography.headlineSmall)
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("From Currency", style = MaterialTheme.typography.labelMedium)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CONVERTER_CURRENCIES.forEach { code ->
            FilterChip(
              selected = fromCurrency == code,
              onClick = {
                if (code == toCurrency) toCurrency = fromCurrency
                fromCurrency = code
              },
              label = { Text(code) },
              modifier = Modifier
                .height(48.dp)
                .testTag("fx_from_${code.lowercase(Locale.US)}"),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = amountInput,
            onValueChange = { amountInput = it.take(14) },
            label = { Text("Amount ($fromCurrency)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("fx_converter_amount_input"),
          )
          IconButton(
            onClick = {
              val tmp = fromCurrency
              fromCurrency = toCurrency
              toCurrency = tmp
            },
            modifier = Modifier
              .size(48.dp)
              .testTag("fx_converter_swap_button"),
          ) {
            Icon(Icons.Rounded.SwapVert, contentDescription = "Swap currencies", tint = MaterialTheme.colorScheme.primary)
          }
        }

        Text("To Currency", style = MaterialTheme.typography.labelMedium)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CONVERTER_CURRENCIES.filter { it != fromCurrency }.forEach { code ->
            FilterChip(
              selected = toCurrency == code,
              onClick = { toCurrency = code },
              label = { Text(code) },
              modifier = Modifier
                .height(48.dp)
                .testTag("fx_to_${code.lowercase(Locale.US)}"),
            )
          }
        }

        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(
            width = 1.dp,
            color = if (convertedCents != null) currencyAccentColor(toCurrency).copy(alpha = 0.6f) else CoralAlert.copy(alpha = 0.5f),
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("fx_converter_result_card"),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (convertedCents != null && crossRate != null && inverseRate != null && fxSnapshot != null) {
              Text(
                text = "${formatConverterCents(convertedCents, currencyDisplaySymbol(toCurrency))} $toCurrency",
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = EmeraldYield,
              )
              val fmtTo = if (toCurrency == "JPY") "%.2f" else "%.4f"
              val fmtFrom = if (fromCurrency == "JPY") "%.2f" else "%.4f"
              Text(
                text = "1 $fromCurrency = ${fmtTo.format(Locale.US, crossRate)} $toCurrency  •  1 $toCurrency = ${fmtFrom.format(Locale.US, inverseRate)} $fromCurrency",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = "ECB reference · ${fxSnapshot.asOfDate}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Text(
                text = "Live FX rate unavailable for $fromCurrency/$toCurrency",
                style = MaterialTheme.typography.bodyMedium,
                color = CoralAlert,
              )
              TextButton(onClick = onRefreshFx) {
                Text("Retry Live FX Fetch")
              }
            }
          }
        }

        FxTrendSparklineCard(
          fromCurrency = fromCurrency,
          toCurrency = toCurrency,
          history7d = history7d,
          history30d = history30d,
          isLoading = isLoadingHistory,
          accentColor = currencyAccentColor(toCurrency),
        )

        if (canTransferBetweenBlocks) {
          FilledTonalButton(
            onClick = {
              onDismiss()
              onOpenBlockTransfer()
            },
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("fx_converter_transfer_button"),
          ) {
            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Transfer Between Blocks")
          }
        }

        // Local Target FX Rate Alert creator
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, VaultGold.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("fx_rate_alert_section"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = VaultGold, modifier = Modifier.size(16.dp))
              Text(
                text = "Target Rate Alert ($fromCurrency/$toCurrency)",
                style = MaterialTheme.typography.labelLarge,
                color = VaultGold,
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FxAlertDirection.entries.forEach { dir ->
                FilterChip(
                  selected = alertDirection == dir,
                  onClick = { alertDirection = dir },
                  label = { Text(dir.label) },
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("fx_alert_dir_${dir.name.lowercase(Locale.US)}"),
                )
              }
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = targetRateInput,
                onValueChange = { targetRateInput = it.take(12); alertError = null },
                label = { Text("Target Rate") },
                placeholder = { Text(crossRate?.let { "%.4f".format(Locale.US, it) } ?: "1.1000") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                  .weight(1f)
                  .testTag("fx_alert_rate_input"),
              )
              OutlinedButton(
                onClick = {
                  val parsed = targetRateInput.trim().replace(",", ".").toDoubleOrNull()
                  if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                    alertError = "Enter a valid positive rate."
                    return@OutlinedButton
                  }
                  onSaveAlert(fromCurrency, toCurrency, alertDirection, parsed)
                  targetRateInput = ""
                  alertError = null
                },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("fx_alert_save_button"),
              ) {
                Text("Set")
              }
            }
            alertError?.let {
              Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            if (fxAlerts.isNotEmpty()) {
              fxAlerts.forEach { alert ->
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text = "${alert.pairLabel()} ${alert.direction.symbol} ${"%.4f".format(Locale.US, alert.targetRate)}",
                      style = MaterialTheme.typography.labelSmall,
                      fontFamily = JetBrainsMonoFontFamily,
                    )
                    IconButton(
                      onClick = { onDeleteAlert(alert.id) },
                      modifier = Modifier.size(48.dp),
                    ) {
                      Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete FX rate alert",
                        modifier = Modifier.size(16.dp),
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
        Text("Done")
      }
    },
  )
}

private fun formatConverterCents(cents: Long, symbol: String): String {
  val abs = kotlin.math.abs(cents)
  val sign = if (cents < 0L) "-" else ""
  val major = "%,d".format(Locale.US, abs / 100L)
  return "$sign$symbol$major.${"%02d".format(Locale.US, abs % 100L)}"
}
