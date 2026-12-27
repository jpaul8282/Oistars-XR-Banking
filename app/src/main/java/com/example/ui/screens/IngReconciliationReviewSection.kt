package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.formatCents
import com.example.data.network.IngReconciliationCandidate
import com.example.data.network.IngReconciliationPlan
import com.example.data.network.IngTransaction
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold

@Composable
fun IngReconciliationReviewSection(
  plan: IngReconciliationPlan,
  defaultCurrency: CurrencyCode,
  onConfirmMatch: (ingTxId: String, ledgerTxId: String) -> Unit,
  onUnlinkMatch: (ledgerTxId: String) -> Unit,
  onImportUnmatched: (IngTransaction) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("ing_reconciliation_review_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Summary Counts Strip
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      ReviewCountPill(
        label = "Matched",
        count = plan.confirmedMatches.size,
        accent = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.weight(1f),
      )
      ReviewCountPill(
        label = "Suggested",
        count = plan.suggestedMatches.size,
        accent = VaultGold,
        modifier = Modifier.weight(1f),
      )
      ReviewCountPill(
        label = "New ING",
        count = plan.unmatchedIng.size,
        accent = MaterialTheme.colorScheme.primary,
        modifier = Modifier.weight(1f),
      )
      ReviewCountPill(
        label = "Ledger Only",
        count = plan.unmatchedLedger.size,
        accent = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.weight(1f),
      )
    }

    // Side-by-Side Suggested Matches
    if (plan.suggestedMatches.isNotEmpty()) {
      Text(
        text = "Suggested Matches (${plan.suggestedMatches.size})",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      plan.suggestedMatches.forEach { candidate ->
        SuggestedMatchReviewCard(
          candidate = candidate,
          defaultCurrency = defaultCurrency,
          onConfirm = {
            SpatialAudioFeedback.play(SpatialAudioCue.TX_APPROVE)
            onConfirmMatch(candidate.ingTx.transactionId, candidate.ledgerTx.id)
          },
        )
      }
    }

    // Unmatched ING Lines
    if (plan.unmatchedIng.isNotEmpty()) {
      Text(
        text = "Unmatched ING Feed Lines (${plan.unmatchedIng.size})",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      plan.unmatchedIng.forEach { ingTx ->
        val ccy = runCatching { CurrencyCode.fromRaw(ingTx.transactionAmount.currency) }
          .getOrDefault(defaultCurrency)
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("reconcile_unmatched_ing_${ingTx.transactionId}"),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = ingTx.displayCounterparty(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${formatCents(ingTx.transactionAmount.toCents(), ccy)} • ${ingTx.bookingDate ?: ingTx.executionDateTime.take(10)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            FilledTonalButton(
              onClick = {
                SpatialAudioFeedback.play(SpatialAudioCue.TX_CONFIRM)
                onImportUnmatched(ingTx)
              },
              contentPadding = PaddingValues(horizontal = 12.dp),
              modifier = Modifier
                .height(48.dp)
                .testTag("reconcile_import_${ingTx.transactionId}"),
            ) {
              Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Import")
            }
          }
        }
      }
    }

    // Confirmed Matches
    if (plan.confirmedMatches.isNotEmpty()) {
      Text(
        text = "Confirmed Matches (${plan.confirmedMatches.size})",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      plan.confirmedMatches.forEach { (ingTx, ledgerTx) ->
        ConfirmedMatchRow(
          ingTx = ingTx,
          ledgerTx = ledgerTx,
          onUnlink = {
            SpatialAudioFeedback.play(SpatialAudioCue.LAYER_TOGGLE)
            onUnlinkMatch(ledgerTx.id)
          },
        )
      }
    }

    if (plan.confirmedMatches.isEmpty() && plan.suggestedMatches.isEmpty() && plan.unmatchedIng.isEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "Fetch ING transactions above to review side-by-side matches with your vault ledger.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(14.dp),
        )
      }
    }
  }
}

@Composable
private fun ReviewCountPill(
  label: String,
  count: Int,
  accent: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = accent.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = count.toString(),
        style = MaterialTheme.typography.titleMedium,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Bold,
        color = accent,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SuggestedMatchReviewCard(
  candidate: IngReconciliationCandidate,
  defaultCurrency: CurrencyCode,
  onConfirm: () -> Unit,
) {
  val ingCcy = runCatching { CurrencyCode.fromRaw(candidate.ingTx.transactionAmount.currency) }
    .getOrDefault(defaultCurrency)

  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, VaultGold.copy(alpha = 0.55f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("reconcile_candidate_${candidate.ingTx.transactionId}"),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.CompareArrows,
            contentDescription = null,
            tint = VaultGold,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = candidate.kind.label,
            style = MaterialTheme.typography.labelMedium,
            color = VaultGold,
            fontWeight = FontWeight.Bold,
          )
        }
        Surface(
          shape = CircleShape,
          color = VaultGold.copy(alpha = 0.16f),
        ) {
          Text(
            text = "${candidate.confidencePercent}% MATCH",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = VaultGold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }

      // Side-by-side comparison columns
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        ComparisonSideCard(
          header = "ING FEED",
          title = candidate.ingTx.displayCounterparty(),
          amount = formatCents(candidate.ingTx.transactionAmount.toCents(), ingCcy),
          meta = candidate.ingTx.bookingDate ?: candidate.ingTx.executionDateTime.take(10),
          modifier = Modifier.weight(1f),
        )
        ComparisonSideCard(
          header = "VAULT LEDGER",
          title = candidate.ledgerTx.title,
          amount = formatCents(candidate.ledgerTx.amountCents, candidate.ledgerTx.currencyEnum),
          meta = candidate.ledgerTx.referenceCode,
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = candidate.reason,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Button(
          onClick = onConfirm,
          contentPadding = PaddingValues(horizontal = 14.dp),
          modifier = Modifier
            .height(48.dp)
            .testTag("reconcile_confirm_${candidate.ingTx.transactionId}"),
        ) {
          Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Confirm Match")
        }
      }
    }
  }
}

@Composable
private fun ComparisonSideCard(
  header: String,
  title: String,
  amount: String,
  meta: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = header,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = amount,
        style = MaterialTheme.typography.labelMedium,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = meta,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun ConfirmedMatchRow(
  ingTx: IngTransaction,
  ledgerTx: BankTransaction,
  onUnlink: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("reconcile_confirmed_${ledgerTx.id}"),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = "Matched",
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(18.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
          Text(
            text = "${ingTx.displayCounterparty()} ↔ ${ledgerTx.title}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${formatCents(ledgerTx.amountCents, ledgerTx.currencyEnum)} • ${ledgerTx.referenceCode}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      if (!ledgerTx.reconciledIngTxId.isNullOrBlank()) {
        OutlinedButton(
          onClick = onUnlink,
          contentPadding = PaddingValues(horizontal = 10.dp),
          modifier = Modifier
            .height(48.dp)
            .testTag("reconcile_unlink_${ledgerTx.id}"),
        ) {
          Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Unlink")
        }
      }
    }
  }
}
