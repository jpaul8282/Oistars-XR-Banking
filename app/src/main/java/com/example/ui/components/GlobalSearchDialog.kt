package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.ScheduledTransfer
import com.example.data.model.formatCents
import com.example.data.network.StripeChargeItem
import com.example.data.network.currencyDisplaySymbol
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import java.util.Locale

enum class GlobalSearchCategory(val label: String) {
  ALL("All"),
  LEDGER("Ledger"),
  BLOCKS("Blocks"),
  PAYOUTS("Payouts"),
  SCHEDULES("Schedules"),
  STRIPE("Stripe"),
}

sealed interface GlobalSearchTarget {
  data class TransactionTarget(val transaction: BankTransaction) : GlobalSearchTarget
  data class BlockTarget(val block: BankingBlock) : GlobalSearchTarget
  data class DestinationTarget(val destination: PayoutDestination) : GlobalSearchTarget
  data class ScheduleTarget(val schedule: ScheduledTransfer) : GlobalSearchTarget
  data class BeneficiaryTarget(val beneficiary: Beneficiary) : GlobalSearchTarget
  data class StripeChargeTarget(val charge: StripeChargeItem) : GlobalSearchTarget
}

data class GlobalSearchResult(
  val id: String,
  val category: GlobalSearchCategory,
  val title: String,
  val subtitle: String,
  val badge: String,
  val target: GlobalSearchTarget,
)

/**
 * Pure Kotlin global search index spanning ledger transactions, banking blocks,
 * payout destinations, beneficiaries, recurring schedules, and live Stripe charges.
 */
fun buildGlobalSearchResults(
  query: String,
  categoryFilter: GlobalSearchCategory = GlobalSearchCategory.ALL,
  blocks: List<BankingBlock>,
  transactions: List<BankTransaction>,
  destinations: List<PayoutDestination>,
  schedules: List<ScheduledTransfer>,
  beneficiaries: List<Beneficiary>,
  stripeCharges: List<StripeChargeItem>,
  defaultCurrency: CurrencyCode = CurrencyCode.EUR,
  limit: Int = 50,
): List<GlobalSearchResult> {
  val q = query.trim().lowercase(Locale.US)
  val results = mutableListOf<GlobalSearchResult>()

  fun matches(vararg fields: String?): Boolean {
    if (q.isEmpty()) return true
    return fields.any { it?.lowercase(Locale.US)?.contains(q) == true }
  }

  if (categoryFilter == GlobalSearchCategory.ALL || categoryFilter == GlobalSearchCategory.BLOCKS) {
    blocks.forEach { block ->
      if (matches(block.blockName, block.blockTypeEnum.label, block.currency, block.statusEnum.name)) {
        results += GlobalSearchResult(
          id = "block_${block.id}",
          category = GlobalSearchCategory.BLOCKS,
          title = block.blockName,
          subtitle = "${block.blockTypeEnum.label} • ${block.currency}",
          badge = formatCents(block.balanceCents, block.currencyEnum),
          target = GlobalSearchTarget.BlockTarget(block),
        )
      }
    }
  }

  if (categoryFilter == GlobalSearchCategory.ALL || categoryFilter == GlobalSearchCategory.LEDGER) {
    transactions.forEach { tx ->
      if (
        matches(
          tx.title,
          tx.referenceCode,
          tx.category,
          tx.destinationLabel,
          tx.sourceBlockName,
          tx.note,
          tx.currency,
          tx.vatCategoryOverride,
        )
      ) {
        results += GlobalSearchResult(
          id = "tx_${tx.id}",
          category = GlobalSearchCategory.LEDGER,
          title = tx.title,
          subtitle = "${tx.referenceCode} • ${tx.category} • ${tx.statusEnum.label}",
          badge = formatCents(tx.amountCents, tx.currencyEnum),
          target = GlobalSearchTarget.TransactionTarget(tx),
        )
      }
    }
  }

  if (categoryFilter == GlobalSearchCategory.ALL || categoryFilter == GlobalSearchCategory.PAYOUTS) {
    destinations.forEach { dest ->
      val targetLabel = dest.routingHint?.takeIf { it.isNotBlank() } ?: "•••• ${dest.accountLast4}"
      if (matches(dest.label, dest.railEnum.label, dest.institutionName, dest.accountLast4, dest.routingHint, dest.currency)) {
        results += GlobalSearchResult(
          id = "dest_${dest.id}",
          category = GlobalSearchCategory.PAYOUTS,
          title = dest.label,
          subtitle = "${dest.railEnum.label} • $targetLabel",
          badge = dest.currency.ifBlank { defaultCurrency.name },
          target = GlobalSearchTarget.DestinationTarget(dest),
        )
      }
    }
    beneficiaries.forEach { ben ->
      if (matches(ben.name, ben.bankName, ben.relationshipEnum.label, ben.accountLast4, ben.routingHint, ben.notes)) {
        results += GlobalSearchResult(
          id = "ben_${ben.id}",
          category = GlobalSearchCategory.PAYOUTS,
          title = ben.name,
          subtitle = "${ben.relationshipEnum.label} • ${ben.bankName.ifBlank { "•••• ${ben.accountLast4}" }}",
          badge = "Beneficiary",
          target = GlobalSearchTarget.BeneficiaryTarget(ben),
        )
      }
    }
  }

  if (categoryFilter == GlobalSearchCategory.ALL || categoryFilter == GlobalSearchCategory.SCHEDULES) {
    schedules.forEach { sch ->
      if (matches(sch.title, sch.frequencyEnum.label, sch.destinationLabel, sch.sourceBlockName, sch.currency)) {
        results += GlobalSearchResult(
          id = "sch_${sch.id}",
          category = GlobalSearchCategory.SCHEDULES,
          title = sch.title,
          subtitle = "${sch.frequencyEnum.label} • ${sch.statusEnum.name}",
          badge = formatCents(sch.amountCents, sch.currencyEnum),
          target = GlobalSearchTarget.ScheduleTarget(sch),
        )
      }
    }
  }

  if (categoryFilter == GlobalSearchCategory.ALL || categoryFilter == GlobalSearchCategory.STRIPE) {
    stripeCharges.forEach { charge ->
      if (matches(charge.description, charge.paymentMethodType, charge.status, charge.id, charge.currency)) {
        val sym = currencyDisplaySymbol(charge.currency)
        results += GlobalSearchResult(
          id = "stripe_${charge.id}",
          category = GlobalSearchCategory.STRIPE,
          title = charge.description.ifBlank { charge.id },
          subtitle = "Stripe ${charge.status.uppercase(Locale.US)} • ${charge.paymentMethodType.ifBlank { "card" }} • Fee $sym${"%.2f".format(Locale.US, charge.feeCents / 100.0)}",
          badge = "$sym${"%.2f".format(Locale.US, charge.amountCents / 100.0)}",
          target = GlobalSearchTarget.StripeChargeTarget(charge),
        )
      }
    }
  }

  return results.take(limit)
}

@Composable
fun GlobalSearchDialog(
  blocks: List<BankingBlock>,
  transactions: List<BankTransaction>,
  destinations: List<PayoutDestination>,
  schedules: List<ScheduledTransfer>,
  beneficiaries: List<Beneficiary>,
  stripeCharges: List<StripeChargeItem>,
  defaultCurrency: CurrencyCode,
  onSelectTarget: (GlobalSearchTarget) -> Unit,
  onDismiss: () -> Unit,
) {
  var query by remember { mutableStateOf("") }
  var selectedCategory by remember { mutableStateOf(GlobalSearchCategory.ALL) }

  val results = remember(
    query,
    selectedCategory,
    blocks,
    transactions,
    destinations,
    schedules,
    beneficiaries,
    stripeCharges,
    defaultCurrency,
  ) {
    buildGlobalSearchResults(
      query = query,
      categoryFilter = selectedCategory,
      blocks = blocks,
      transactions = transactions,
      destinations = destinations,
      schedules = schedules,
      beneficiaries = beneficiaries,
      stripeCharges = stripeCharges,
      defaultCurrency = defaultCurrency,
    )
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 24.dp)
        .testTag("global_search_dialog"),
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
          Text(
            text = "Global Treasury Search",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(48.dp).testTag("global_search_close_button"),
          ) {
            Icon(Icons.Rounded.Close, contentDescription = "Close global search")
          }
        }

        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          placeholder = { Text("Search blocks, ledger, payouts, Stripe...") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          trailingIcon = {
            if (query.isNotEmpty()) {
              IconButton(
                onClick = { query = "" },
                modifier = Modifier.size(48.dp).testTag("global_search_clear_button"),
              ) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("global_search_input"),
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          GlobalSearchCategory.entries.forEach { cat ->
            FilterChip(
              selected = selectedCategory == cat,
              onClick = { selectedCategory = cat },
              label = { Text(cat.label) },
              modifier = Modifier
                .height(48.dp)
                .testTag("global_search_chip_${cat.name.lowercase(Locale.US)}"),
            )
          }
        }

        if (results.isEmpty()) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (query.isBlank()) {
                "No matching items found in this category yet."
              } else {
                "No results match \"$query\"."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(20.dp),
            )
          }
        } else {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 380.dp)
              .testTag("global_search_results_list"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(results, key = { it.id }) { item ->
              GlobalSearchResultRow(
                item = item,
                onClick = {
                  onSelectTarget(item.target)
                  onDismiss()
                },
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "${results.size} result(s)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(
            onClick = onDismiss,
            modifier = Modifier.height(48.dp),
          ) {
            Text("Done")
          }
        }
      }
    }
  }
}

@Composable
private fun GlobalSearchResultRow(
  item: GlobalSearchResult,
  onClick: () -> Unit,
) {
  val (icon, tint) = categoryVisuals(item.category)
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 56.dp)
      .clip(MaterialTheme.shapes.medium)
      .clickable(onClick = onClick)
      .testTag("global_search_result_${item.id}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = 0.16f),
        modifier = Modifier.size(36.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = item.category.label,
          tint = tint,
          modifier = Modifier.padding(8.dp),
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = item.title,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = item.subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.size(4.dp))
      Text(
        text = item.badge,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = tint,
      )
    }
  }
}

private fun categoryVisuals(category: GlobalSearchCategory): Pair<ImageVector, Color> = when (category) {
  GlobalSearchCategory.ALL -> Icons.Rounded.Search to ElectricCyan
  GlobalSearchCategory.LEDGER -> Icons.AutoMirrored.Rounded.ReceiptLong to ElectricCyan
  GlobalSearchCategory.BLOCKS -> Icons.Rounded.Layers to EmeraldYield
  GlobalSearchCategory.PAYOUTS -> Icons.Rounded.AccountBalance to VaultGold
  GlobalSearchCategory.SCHEDULES -> Icons.Rounded.Schedule to VioletEscrow
  GlobalSearchCategory.STRIPE -> Icons.Rounded.CreditCard to EmeraldYield
}
