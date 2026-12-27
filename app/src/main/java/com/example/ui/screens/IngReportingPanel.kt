package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.formatCents
import com.example.data.network.IngApiEndpoint
import com.example.data.network.IngOpenBankingSpec
import com.example.data.network.IngReconciliationMatcher
import com.example.data.network.IngStatementFormat
import com.example.data.network.IngTransaction
import com.example.data.network.IngTransactionStatus
import com.example.ui.state.IngReportingUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class IngFeedMode(val label: String) {
  RECONCILE("Match Review"),
  STANDARD("Standard v3"),
  EXTENDED("Extended v3"),
  CARDS("Cards v2"),
  STATEMENTS("CAMT"),
}

@Composable
fun IngReportingPanel(
  state: IngReportingUiState,
  defaultCurrency: CurrencyCode,
  onSyncAccounts: () -> Unit,
  onSelectAccount: (String) -> Unit,
  onLoadBalancesAndTx: (String) -> Unit,
  onLoadCardTransactions: (String) -> Unit,
  onLoadStatement: (IngStatementFormat, String, String) -> Unit,
  onImportTransactions: () -> Unit,
  onConnectOAuth: () -> Unit = {},
  onCompleteOAuthExchange: (code: String, state: String) -> Unit = { _, _ -> },
  onRefreshOAuth: () -> Unit = {},
  onDisconnectOAuth: () -> Unit = {},
  onReconcileAccount: (String) -> Unit = {},
  ledgerTransactions: List<BankTransaction> = emptyList(),
  onConfirmReconciliationMatch: (ingTxId: String, ledgerTxId: String) -> Unit = { _, _ -> },
  onUnlinkReconciliationMatch: (ledgerTxId: String) -> Unit = {},
  onImportSingleIngTransaction: (IngTransaction) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var feedMode by remember { mutableStateOf(IngFeedMode.RECONCILE) }
  var statementFormat by remember { mutableStateOf(IngStatementFormat.CAMT052) }
  var bookDateInput by remember {
    mutableStateOf(
      SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
      }.format(Date()),
    )
  }
  var showEndpointCatalog by remember { mutableStateOf(false) }
  var showOAuthExchangeDialog by remember { mutableStateOf(false) }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("ing_reporting_panel"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Spec & Connection Header Card
    Surface(
      shape = MaterialTheme.shapes.extraLarge,
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(
        width = 1.dp,
        color = if (state.isProxyConfigured && state.specStatus.configured) {
          MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        } else {
          MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        },
      ),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Rounded.Api,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Column {
              Text(
                text = "ING Account Reporting",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "OpenAPI ${state.specStatus.version} • ${state.specStatus.baseUrl}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Surface(
            shape = CircleShape,
            color = if (state.isProxyConfigured && state.specStatus.configured) {
              MaterialTheme.colorScheme.tertiaryContainer
            } else {
              MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier.testTag("ing_connection_status_badge"),
          ) {
            Text(
              text = when {
                state.isProxyConfigured && state.specStatus.configured -> "LIVE"
                state.isProxyConfigured -> "SERVER SETUP"
                else -> "SPEC FUSED"
              },
              style = MaterialTheme.typography.labelSmall,
              color = if (state.isProxyConfigured && state.specStatus.configured) {
                MaterialTheme.colorScheme.onTertiaryContainer
              } else {
                MaterialTheme.colorScheme.primary
              },
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }

        Text(
          text = "Scopes: ${state.specStatus.scopes.joinToString(" • ")}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onSyncAccounts,
            enabled = !state.isLoading,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("ing_sync_accounts_button"),
          ) {
            if (state.isLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
            } else {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text("Sync Accounts")
          }
          OutlinedButton(
            onClick = { showEndpointCatalog = !showEndpointCatalog },
            modifier = Modifier
              .height(48.dp)
              .testTag("ing_toggle_catalog_button"),
          ) {
            Icon(
              imageVector = if (showEndpointCatalog) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("API Spec")
          }
        }

        // OAuth2 Authorization Code & Token Refresh Row
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(
            width = 1.dp,
            color = if (state.oauthStatus.connected) {
              MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
            } else {
              MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            },
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("ing_oauth_card"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                  imageVector = if (state.oauthStatus.connected) Icons.Rounded.CheckCircle else Icons.Rounded.Link,
                  contentDescription = null,
                  tint = if (state.oauthStatus.connected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = if (state.oauthStatus.connected) "OAuth2 Connected" else "OAuth2 Authorization",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
              }
              state.oauthStatus.expiresInSeconds?.takeIf { state.oauthStatus.connected }?.let { sec ->
                Text(
                  text = "TTL ${sec / 60}m",
                  style = MaterialTheme.typography.labelSmall,
                  fontFamily = JetBrainsMonoFontFamily,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (!state.oauthStatus.connected) {
                FilledTonalButton(
                  onClick = onConnectOAuth,
                  enabled = !state.isLoading,
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("ing_oauth_connect_button"),
                ) {
                  Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Connect ING")
                }
                OutlinedButton(
                  onClick = { showOAuthExchangeDialog = true },
                  enabled = !state.isLoading,
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("ing_oauth_complete_button"),
                ) {
                  Text("Enter Code")
                }
              } else {
                FilledTonalButton(
                  onClick = onRefreshOAuth,
                  enabled = !state.isLoading,
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("ing_oauth_refresh_button"),
                ) {
                  Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Refresh Token")
                }
                OutlinedButton(
                  onClick = onDisconnectOAuth,
                  enabled = !state.isLoading,
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("ing_oauth_disconnect_button"),
                ) {
                  Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Disconnect")
                }
              }
            }
          }
        }

        if (!state.isProxyConfigured) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, VaultGold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.Top,
            ) {
              Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = VaultGold,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "Proxy not configured yet. Set OISTARS_BACKEND_URL in AI Studio Secrets and add ING_CLIENT_ID, ING_ACCESS_TOKEN, and ING_JWS_SIGNING_PRIVATE_KEY_PEM on the server to fetch live ING balances and transactions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (state.errorMessage != null) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
          }
        }
      }
    }

    // Expandable OpenAPI v8.1.1 Endpoint Catalog
    AnimatedVisibility(visible = showEndpointCatalog) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ing_endpoint_catalog"),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "${IngOpenBankingSpec.TITLE} v${IngOpenBankingSpec.VERSION}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Active Endpoints (${IngApiEndpoint.activeEndpoints.size})",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          IngApiEndpoint.activeEndpoints.forEach { ep ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "${ep.method} ${ep.pathTemplate}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "${ep.summary} • ${if (ep.usesJwsSignature) "X-JWS-Signature" else "Legacy Sig"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Deprecated legacy endpoints retained for reference: ${IngApiEndpoint.deprecatedEndpoints.joinToString(", ") { it.operationId }}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Granted ING Accounts Selector
    if (state.accounts.isNotEmpty()) {
      Text("Granted Accounts", style = MaterialTheme.typography.titleMedium)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        state.accounts.forEach { acct ->
          val isSelected = acct.resourceId == state.selectedAccountId
          FilterChip(
            selected = isSelected,
            onClick = { onSelectAccount(acct.resourceId) },
            leadingIcon = {
              Icon(Icons.Rounded.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("${acct.product} • ${acct.currency}") },
            modifier = Modifier
              .height(48.dp)
              .testTag("ing_account_chip_${acct.resourceId}"),
          )
        }
      }

      val selectedAccount = state.accounts.firstOrNull { it.resourceId == state.selectedAccountId }
      if (selectedAccount != null) {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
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
              Column(modifier = Modifier.weight(1f)) {
                Text(selectedAccount.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  text = "${selectedAccount.maskedIban()} • ${selectedAccount.product} • ${selectedAccount.currency}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  fontFamily = JetBrainsMonoFontFamily,
                )
              }
              FilledTonalButton(
                onClick = { onLoadBalancesAndTx(selectedAccount.resourceId) },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("ing_refresh_account_button"),
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Fetch")
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedButton(
                onClick = { onReconcileAccount(selectedAccount.resourceId) },
                enabled = !state.isReconciling,
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("ing_reconcile_button"),
              ) {
                if (state.isReconciling) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reconcile Now")
              }
            }
          }
        }

        // Live Reconciliation Summary Card
        state.lastReconciliation?.takeIf { it.accountId == selectedAccount.resourceId || it.accountId.isNotBlank() }?.let { rec ->
          val recCcy = runCatching { CurrencyCode.fromRaw(rec.currency) }.getOrDefault(defaultCurrency)
          val balanced = rec.discrepancyCents == 0L
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
              width = 1.dp,
              color = if (balanced) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f) else VaultGold.copy(alpha = 0.65f),
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("ing_reconciliation_summary_card"),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = if (balanced) "Ledger Reconciled • Balanced" else "Reconciliation Discrepancy",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = if (balanced) MaterialTheme.colorScheme.tertiary else VaultGold,
                )
                rec.bookedBalanceCents?.let { bal ->
                  Text(
                    text = formatCents(bal, recCcy),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
              Text(
                text = "Matched: ${rec.matchedCount}  •  Unmatched ING: ${rec.unmatchedIngCount}  •  Unmatched Ledger: ${rec.unmatchedLedgerCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = "Variance: ${formatCents(rec.discrepancyCents, recCcy)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = if (balanced) MaterialTheme.colorScheme.tertiary else VaultGold,
              )
            }
          }
        }

        // ISO 20022 Balances Strip
        if (state.balances.isNotEmpty()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            state.balances.forEach { bal ->
              val ccy = runCatching { CurrencyCode.fromRaw(bal.balanceAmount.currency) }.getOrDefault(defaultCurrency)
              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                modifier = Modifier.testTag("ing_balance_card_${bal.balanceType.wireName}"),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = bal.balanceType.displayLabel.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                  )
                  Text(
                    text = formatCents(bal.balanceAmount.toCents(), ccy),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            }
          }
        }

        // Feed Mode Switcher
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IngFeedMode.entries.forEach { mode ->
            FilterChip(
              selected = feedMode == mode,
              onClick = {
                feedMode = mode
                if (mode == IngFeedMode.CARDS && state.cardTransactions.isEmpty()) {
                  onLoadCardTransactions(selectedAccount.resourceId)
                }
              },
              leadingIcon = {
                Icon(
                  imageVector = when (mode) {
                    IngFeedMode.CARDS -> Icons.Rounded.CreditCard
                    IngFeedMode.STATEMENTS -> Icons.Rounded.Description
                    else -> Icons.Rounded.AccountBalance
                  },
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              },
              label = { Text(mode.label) },
              modifier = Modifier
                .height(48.dp)
                .testTag("ing_feed_mode_${mode.name.lowercase(Locale.US)}"),
            )
          }
        }

        when (feedMode) {
          IngFeedMode.RECONCILE -> {
            val plan = remember(state.standardTransactions, ledgerTransactions, selectedAccount.currency) {
              IngReconciliationMatcher.buildPlan(
                ingTransactions = state.standardTransactions,
                ledgerTransactions = ledgerTransactions,
                accountCurrency = selectedAccount.currency,
              )
            }
            IngReconciliationReviewSection(
              plan = plan,
              defaultCurrency = defaultCurrency,
              onConfirmMatch = onConfirmReconciliationMatch,
              onUnlinkMatch = onUnlinkReconciliationMatch,
              onImportUnmatched = onImportSingleIngTransaction,
            )
          }

          IngFeedMode.STANDARD -> {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${state.standardTransactions.size} standard transaction(s)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (state.standardTransactions.isNotEmpty()) {
                FilledTonalButton(
                  onClick = onImportTransactions,
                  contentPadding = PaddingValues(horizontal = 12.dp),
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("ing_import_transactions_button"),
                ) {
                  Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Import to Ledger")
                }
              }
            }
            if (state.standardTransactions.isEmpty()) {
              Text(
                text = "Tap Fetch to retrieve booked, pending, and info transactions from /v3/openbanking/accounts/{id}/transactions/standard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              state.standardTransactions.forEach { tx ->
                val ccy = runCatching { CurrencyCode.fromRaw(tx.transactionAmount.currency) }.getOrDefault(defaultCurrency)
                IngFeedRowCard(
                  title = tx.displayCounterparty(),
                  subtitle = "${tx.bucketStatus.label} • ${tx.transactionType ?: "Transfer"} • ${tx.bookingDate ?: tx.executionDateTime.take(10)}",
                  detail = tx.remittanceInformationUnstructured ?: tx.remittanceInformationStructured?.reference,
                  amountText = formatCents(tx.transactionAmount.toCents(), ccy),
                  isDebit = tx.transactionAmount.isDebit,
                  isPending = tx.bucketStatus == IngTransactionStatus.PDNG,
                )
              }
            }
          }

          IngFeedMode.EXTENDED -> {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${state.extendedTransactions.size} extended transaction(s)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (state.extendedTransactions.isNotEmpty()) {
                FilledTonalButton(
                  onClick = onImportTransactions,
                  contentPadding = PaddingValues(horizontal = 12.dp),
                  modifier = Modifier.height(48.dp),
                ) {
                  Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Import to Ledger")
                }
              }
            }
            state.extendedTransactions.forEach { tx ->
              val ccy = runCatching { CurrencyCode.fromRaw(tx.transactionAmount.currency) }.getOrDefault(defaultCurrency)
              val metaParts = buildList {
                tx.purposeCode?.let { add("Purpose $it") }
                tx.bankTransactionCode?.let { add("BTC $it") }
                tx.currencyExchange?.let { add("FX ${it.srcCcy} @ ${it.xchgRate.toPlainString()}") }
              }.joinToString(" • ").ifBlank { tx.remittanceInformationUnstructured }
              IngFeedRowCard(
                title = tx.displayCounterparty(),
                subtitle = "${tx.bucketStatus.label} • ${tx.transactionType ?: "Extended"} • ${tx.bookingDate ?: tx.executionDateTime.take(10)}",
                detail = metaParts,
                amountText = formatCents(tx.transactionAmount.toCents(), ccy),
                isDebit = tx.transactionAmount.isDebit,
                isPending = tx.bucketStatus == IngTransactionStatus.PDNG,
              )
            }
          }

          IngFeedMode.CARDS -> {
            if (state.cardTransactions.isEmpty()) {
              FilledTonalButton(
                onClick = { onLoadCardTransactions(selectedAccount.resourceId) },
                modifier = Modifier.height(48.dp),
              ) {
                Text("Load Card Transactions")
              }
            } else {
              state.cardTransactions.forEach { tx ->
                val ccy = runCatching { CurrencyCode.fromRaw(tx.transactionAmount.currency) }.getOrDefault(defaultCurrency)
                IngFeedRowCard(
                  title = tx.transactionDetails ?: "Card Purchase",
                  subtitle = "${tx.bucketStatus.label} • ${tx.maskedPan ?: "Card"} • ${tx.transactionDate ?: tx.bookingDate.orEmpty()}",
                  detail = null,
                  amountText = formatCents(tx.transactionAmount.toCents(), ccy),
                  isDebit = tx.transactionAmount.isDebit,
                  isPending = tx.bucketStatus == IngTransactionStatus.PDNG,
                )
              }
            }
          }

          IngFeedMode.STATEMENTS -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              IngStatementFormat.entries.forEach { fmt ->
                FilterChip(
                  selected = statementFormat == fmt,
                  onClick = { statementFormat = fmt },
                  label = { Text(fmt.label) },
                  modifier = Modifier.height(48.dp),
                )
              }
            }
            OutlinedTextField(
              value = bookDateInput,
              onValueChange = { bookDateInput = it },
              label = { Text("Book Date (YYYY-MM-DD)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Button(
              onClick = { onLoadStatement(statementFormat, bookDateInput, selectedAccount.resourceId) },
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("ing_load_statement_button"),
            ) {
              Text("Fetch ${statementFormat.label}")
            }
            state.lastStatement?.let { stmt ->
              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = "${stmt.format.label} • ${stmt.bookDate}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = if (stmt.noContent) "HTTP 204 — No statement messages for this date." else "Document received (${stmt.rawDocumentJson?.length ?: 0} bytes)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  stmt.meta.xNextBookdate?.let {
                    Text(
                      text = "Next bookDate: $it",
                      style = MaterialTheme.typography.labelSmall,
                      fontFamily = JetBrainsMonoFontFamily,
                    )
                  }
                }
              }
            }
          }
        }
      }
    } else if (!state.isLoading) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ing_empty_accounts_card"),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.AccountBalance,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
          )
          Text("No ING accounts synced yet", style = MaterialTheme.typography.titleMedium)
          Text(
            text = "All v8.1.1 endpoints, ISO 20022 balances, v3 transactions, card feeds, and CAMT.052/053 parsers are fused and ready. Connect your backend proxy to sync live ING wholesale accounts.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Response Security Headers Summary
    state.lastMeta?.let { meta ->
      if (meta.xRequestId != null || meta.xJwsSignature != null) {
        Text(
          text = buildString {
            meta.xRequestId?.let { append("X-Request-ID: $it") }
            if (meta.xJwsSignature != null) {
              if (isNotEmpty()) append("  •  ")
              append("X-JWS-Signature verified")
            }
          },
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    if (showOAuthExchangeDialog) {
      IngOAuthExchangeDialog(
        prefilledState = state.pendingOAuthAuthorize?.state.orEmpty(),
        onDismiss = { showOAuthExchangeDialog = false },
        onSubmit = { code, oauthState ->
          showOAuthExchangeDialog = false
          onCompleteOAuthExchange(code, oauthState)
        },
      )
    }
  }
}

@Composable
private fun IngOAuthExchangeDialog(
  prefilledState: String,
  onDismiss: () -> Unit,
  onSubmit: (code: String, state: String) -> Unit,
) {
  var codeInput by remember { mutableStateOf("") }
  var stateInput by remember(prefilledState) { mutableStateOf(prefilledState) }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Complete ING OAuth2") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Paste the authorization code and CSRF state returned by ING after consent.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = codeInput,
          onValueChange = { codeInput = it; errorText = null },
          label = { Text("Authorization Code") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("ing_oauth_code_input"),
        )
        OutlinedTextField(
          value = stateInput,
          onValueChange = { stateInput = it; errorText = null },
          label = { Text("CSRF State") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("ing_oauth_state_input"),
        )
        errorText?.let {
          Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (codeInput.isBlank() || stateInput.isBlank()) {
            errorText = "Enter both code and state."
            return@Button
          }
          onSubmit(codeInput.trim(), stateInput.trim())
        },
        modifier = Modifier
          .height(48.dp)
          .testTag("ing_oauth_exchange_submit_button"),
      ) {
        Text("Exchange Token")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
        Text("Cancel")
      }
    },
  )
}

@Composable
private fun IngFeedRowCard(
  title: String,
  subtitle: String,
  detail: String?,
  amountText: String,
  isDebit: Boolean,
  isPending: Boolean,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      width = 1.dp,
      color = if (isPending) VaultGold.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
    ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!detail.isNullOrBlank()) {
          Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = amountText,
        style = MaterialTheme.typography.titleSmall,
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Bold,
        color = if (isDebit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
      )
    }
  }
}
