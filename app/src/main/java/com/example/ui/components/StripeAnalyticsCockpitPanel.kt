package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CurrencyCode
import com.example.data.model.formatCents
import com.example.data.network.StripeChargeItem
import com.example.data.network.StripePayoutItem
import com.example.data.network.StripeWebhookEventItem
import com.example.ui.state.StripeAnalyticsUiState
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class StripeFeedTab(val label: String) {
  CHARGES("Charges"),
  PAYOUTS("Payouts"),
  LIVE_EVENTS("Live Events"),
}

@Composable
fun StripeAnalyticsCockpitPanel(
  state: StripeAnalyticsUiState,
  companyName: String,
  accountEmail: String,
  defaultCurrency: CurrencyCode,
  isBackendConfigured: Boolean,
  onRefresh: () -> Unit,
  onOpenStripeSetup: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var expanded by rememberSaveable { mutableStateOf(true) }
  var selectedTab by rememberSaveable { mutableStateOf(StripeFeedTab.CHARGES) }
  val data = state.analytics
  val currency = data?.currency?.let(CurrencyCode::fromRaw) ?: defaultCurrency

  Surface(
    shape = MaterialTheme.shapes.extraLarge,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
    modifier = modifier
      .fillMaxWidth()
      .testTag("stripe_analytics_cockpit_panel"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
          ) {
            Icon(
              imageVector = Icons.Rounded.Payments,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier
                .padding(8.dp)
                .size(20.dp),
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Stripe Revenue & Feed",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "$companyName · $accountEmail",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (isBackendConfigured) {
            IconButton(
              onClick = onRefresh,
              enabled = !state.isLoading,
              modifier = Modifier
                .size(48.dp)
                .testTag("stripe_analytics_refresh_button"),
            ) {
              if (state.isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              } else {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = "Refresh Stripe revenue and charges",
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
          IconButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
              .size(48.dp)
              .testTag("stripe_analytics_expand_button"),
          ) {
            Icon(
              imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = if (expanded) "Collapse Stripe panel" else "Expand Stripe panel",
            )
          }
        }
      }

      if (!isBackendConfigured) {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth(),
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
              Text(
                text = "Live Feed Awaiting Backend",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              Surface(
                shape = CircleShape,
                color = VaultGold.copy(alpha = 0.2f),
              ) {
                Text(
                  text = "COMPANY READY",
                  style = MaterialTheme.typography.labelSmall,
                  color = VaultGold,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }
            }
            Text(
              text = "Configure OISTARS_BACKEND_URL (or STRIPE_BACKED_URL) with server-side Stripe secrets to stream live balances, charges, refunds, and processing fees for $companyName.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
              onClick = onOpenStripeSetup,
              modifier = Modifier
                .height(48.dp)
                .testTag("stripe_analytics_open_setup_button"),
            ) {
              Icon(Icons.Rounded.ArrowOutward, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Open Stripe Setup")
            }
          }
        }
      } else {
        state.errorMessage?.let { err ->
          Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }

        val availableCents = data?.available?.firstOrNull { it.currency == currency.name }?.amountCents
          ?: data?.available?.firstOrNull()?.amountCents
          ?: 0L
        val pendingCents = data?.pending?.firstOrNull { it.currency == currency.name }?.amountCents
          ?: data?.pending?.firstOrNull()?.amountCents
          ?: 0L

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          StripeKpiMiniCard(
            label = "AVAILABLE",
            value = formatCents(availableCents, currency),
            accent = EmeraldYield,
            modifier = Modifier.weight(1f),
          )
          StripeKpiMiniCard(
            label = "PENDING",
            value = formatCents(pendingCents, currency),
            accent = VaultGold,
            modifier = Modifier.weight(1f),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          StripeKpiMiniCard(
            label = "GROSS REV",
            value = formatCents(data?.grossRevenueCents ?: 0L, currency),
            accent = ElectricCyan,
            modifier = Modifier.weight(1f),
          )
          StripeKpiMiniCard(
            label = "FEES (${String.format(Locale.US, "%.2f", data?.effectiveFeePercent ?: 0.0)}%)",
            value = formatCents(data?.totalFeesCents ?: 0L, currency),
            accent = CoralAlert,
            modifier = Modifier.weight(1f),
          )
          StripeKpiMiniCard(
            label = "NET REV",
            value = formatCents(data?.netRevenueCents ?: 0L, currency),
            accent = EmeraldYield,
            modifier = Modifier.weight(1f),
          )
        }

        AnimatedVisibility(visible = expanded) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              StripeFeedTab.entries.forEach { tab ->
                val count = when (tab) {
                  StripeFeedTab.CHARGES -> data?.charges?.size ?: 0
                  StripeFeedTab.PAYOUTS -> data?.payouts?.size ?: 0
                  StripeFeedTab.LIVE_EVENTS -> state.webhookEvents.size
                }
                FilterChip(
                  selected = selectedTab == tab,
                  onClick = { selectedTab = tab },
                  label = { Text("${tab.label} ($count)") },
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("stripe_feed_tab_${tab.name.lowercase()}"),
                )
              }
            }

            when (selectedTab) {
              StripeFeedTab.CHARGES -> {
                val charges = data?.charges.orEmpty()
                if (charges.isEmpty()) {
                  Text(
                    text = if (state.isLoading) "Loading Stripe charges…" else "No charges recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  charges.take(6).forEachIndexed { idx, ch ->
                    StripeChargeRow(charge = ch, fallbackCurrency = currency)
                    if (idx < charges.take(6).lastIndex) {
                      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }
                  }
                }
              }

              StripeFeedTab.PAYOUTS -> {
                val payouts = data?.payouts.orEmpty()
                if (payouts.isEmpty()) {
                  Text(
                    text = if (state.isLoading) "Loading Stripe payouts…" else "No payouts initiated yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  payouts.take(6).forEachIndexed { idx, p ->
                    StripePayoutRow(payout = p, fallbackCurrency = currency)
                    if (idx < payouts.take(6).lastIndex) {
                      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }
                  }
                }
              }

              StripeFeedTab.LIVE_EVENTS -> {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = if (state.webhookConfigured) {
                      "Webhook sync active (auto every 30s)"
                    } else {
                      "Set STRIPE_WEBHOOK_SECRET on server to enable live HMAC sync"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.webhookConfigured) EmeraldYield else VaultGold,
                    modifier = Modifier.weight(1f),
                  )
                  Surface(
                    shape = CircleShape,
                    color = (if (state.webhookConfigured) EmeraldYield else VaultGold).copy(alpha = 0.16f),
                  ) {
                    Text(
                      text = if (state.webhookConfigured) "LIVE" else "UNCONFIGURED",
                      style = MaterialTheme.typography.labelSmall,
                      color = if (state.webhookConfigured) EmeraldYield else VaultGold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                  }
                }
                val liveEvents = state.webhookEvents
                if (liveEvents.isEmpty()) {
                  Text(
                    text = "Point Stripe webhooks to /api/v1/webhooks/stripe (or /charges & /payouts) to stream charge and payout events into the cockpit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  liveEvents.take(8).forEachIndexed { idx, ev ->
                    StripeWebhookEventRow(event = ev, fallbackCurrency = currency)
                    if (idx < liveEvents.take(8).lastIndex) {
                      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StripeKpiMiniCard(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleSmall,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun StripeChargeRow(
  charge: StripeChargeItem,
  fallbackCurrency: CurrencyCode,
) {
  val cur = CurrencyCode.fromRaw(charge.currency) ?: fallbackCurrency
  val statusColor = when (charge.status.lowercase(Locale.US)) {
    "succeeded" -> EmeraldYield
    "failed" -> CoralAlert
    else -> VaultGold
  }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(
        text = charge.description,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "${charge.paymentMethodType.uppercase(Locale.US)} · ${formatEpochShort(charge.createdEpochSeconds)} · Fee ${formatCents(charge.feeCents, cur)}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(modifier = Modifier.width(8.dp))
    Column(horizontalAlignment = Alignment.End) {
      Text(
        text = formatCents(charge.netCents, cur),
        style = MaterialTheme.typography.labelLarge,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.SemiBold,
        color = statusColor,
      )
      Text(
        text = if (charge.amountRefundedCents > 0L) "REFUND ${formatCents(charge.amountRefundedCents, cur)}" else charge.status.uppercase(Locale.US),
        style = MaterialTheme.typography.labelSmall,
        color = statusColor,
      )
    }
  }
}

@Composable
private fun StripePayoutRow(
  payout: StripePayoutItem,
  fallbackCurrency: CurrencyCode,
) {
  val cur = CurrencyCode.fromRaw(payout.currency) ?: fallbackCurrency
  val statusColor = when (payout.status.lowercase(Locale.US)) {
    "paid" -> EmeraldYield
    "failed", "canceled" -> CoralAlert
    else -> VaultGold
  }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.AccountBalance,
        contentDescription = null,
        tint = statusColor,
        modifier = Modifier.size(18.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = payout.description,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "ETA ${formatEpochShort(payout.arrivalDateEpochSeconds.takeIf { it > 0L } ?: payout.createdEpochSeconds)}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Column(horizontalAlignment = Alignment.End) {
      Text(
        text = formatCents(payout.amountCents, cur),
        style = MaterialTheme.typography.labelLarge,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = payout.status.uppercase(Locale.US),
        style = MaterialTheme.typography.labelSmall,
        color = statusColor,
      )
    }
  }
}

@Composable
private fun StripeWebhookEventRow(
  event: StripeWebhookEventItem,
  fallbackCurrency: CurrencyCode,
) {
  val cur = CurrencyCode.fromRaw(event.currency) ?: fallbackCurrency
  val isPayout = event.resourceType.equals("payout", ignoreCase = true)
  val statusColor = when (event.status.lowercase(Locale.US)) {
    "succeeded", "paid" -> EmeraldYield
    "failed", "canceled", "refunded" -> CoralAlert
    else -> VaultGold
  }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp)
      .testTag("stripe_webhook_event_row_${event.id}"),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = if (isPayout) Icons.Rounded.AccountBalance else Icons.Rounded.Bolt,
        contentDescription = null,
        tint = statusColor,
        modifier = Modifier.size(18.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = event.eventType,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${event.description} · ${formatEpochShort(event.createdEpochSeconds)}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    Column(horizontalAlignment = Alignment.End) {
      Text(
        text = formatCents(event.netCents.takeIf { !isPayout } ?: event.amountCents, cur),
        style = MaterialTheme.typography.labelLarge,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.SemiBold,
        color = statusColor,
      )
      Text(
        text = event.status.uppercase(Locale.US),
        style = MaterialTheme.typography.labelSmall,
        color = statusColor,
      )
    }
  }
}

private fun formatEpochShort(epochSeconds: Long): String {
  if (epochSeconds <= 0L) return "Recent"
  val fmt = SimpleDateFormat("dd MMM", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
  }
  return fmt.format(Date(epochSeconds * 1000L))
}
