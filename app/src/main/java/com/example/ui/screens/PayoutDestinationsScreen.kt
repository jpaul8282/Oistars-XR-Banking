package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BankTransaction
import com.example.data.model.Beneficiary
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.VerificationStatus
import com.example.data.network.IngStatementFormat
import com.example.data.network.IngTransaction
import com.example.ui.state.IngReportingUiState
import com.example.ui.state.UiState

enum class PayoutWorkspaceTab(val label: String) {
  RAILS("Rails"),
  BENEFICIARIES("Beneficiaries"),
  APPROVALS("Approvals"),
  SCHEDULES("Schedules"),
  ING_REPORTING("ING API"),
}

data class StripeOnboardingProfile(
  val businessType: String = "company",
  val companyName: String = "Oistars Webshopbrands Inc.",
  val accountEmail: String = "joeyaleskantelt1@gmail.com",
  val legalAccountHolderName: String = "Oistars Webshopbrands Inc.",
  val bankName: String = "ING Bank, Netherlands",
  val accountLast4: String = "2146",
  val bicSwift: String = "BIC INGBLA2XXX",
  val country: String = "NL",
  val currency: String = "EUR",
)

@Composable
fun PayoutDestinationsScreen(
  destinationsState: UiState<List<PayoutDestination>>,
  isBackendConfigured: Boolean = false,
  isStripeRedirectConfigured: Boolean = isBackendConfigured,
  defaultStripeEmail: String = "joeyaleskantelt1@gmail.com",
  onboardingProfile: StripeOnboardingProfile = StripeOnboardingProfile(),
  ibanDetailsByDestId: Map<String, IbanDetails> = emptyMap(),
  defaultCurrency: CurrencyCode = CurrencyCode.EUR,
  beneficiaries: List<Beneficiary> = emptyList(),
  pendingPayouts: List<BankTransaction> = emptyList(),
  schedules: List<ScheduledTransfer> = emptyList(),
  onAddDestination: () -> Unit,
  onAddIbanDestination: () -> Unit = onAddDestination,
  onLinkStripeDestination: () -> Unit = onAddDestination,
  onSyncStripeDestinations: () -> Unit = {},
  onOpenStripeAccount: (String?) -> Unit = {},
  onOpenStripeAccountWithReplace: ((email: String?, replaceExistingAccount: Boolean) -> Unit)? = null,
  onRemoveStripeAccount: (() -> Unit)? = null,
  onEditDestination: (PayoutDestination) -> Unit,
  onSetPrimary: (PayoutDestination) -> Unit,
  onDeleteDestination: (PayoutDestination) -> Unit,
  onInitiatePayout: () -> Unit,
  onAddBeneficiary: () -> Unit = {},
  onToggleBeneficiaryTrusted: (Beneficiary) -> Unit = {},
  onDeleteBeneficiary: (Beneficiary) -> Unit = {},
  onPayBeneficiary: (Beneficiary) -> Unit = { onInitiatePayout() },
  onScheduleBeneficiary: (Beneficiary) -> Unit = {},
  onApproveQueuedPayout: (BankTransaction) -> Unit = {},
  onRejectQueuedPayout: (BankTransaction) -> Unit = {},
  onApproveAllQueuedPayouts: (List<BankTransaction>) -> Unit = {},
  onInspectQueuedPayout: (BankTransaction) -> Unit = {},
  onCreateSchedule: () -> Unit = {},
  onToggleScheduleStatus: (ScheduledTransfer) -> Unit = {},
  onRunScheduleNow: (ScheduledTransfer) -> Unit = {},
  onDeleteSchedule: (ScheduledTransfer) -> Unit = {},
  onEditSchedule: (ScheduledTransfer) -> Unit = {},
  onSkipScheduleNext: (ScheduledTransfer) -> Unit = {},
  ingReportingState: IngReportingUiState = IngReportingUiState(),
  onSyncIngAccounts: () -> Unit = {},
  onSelectIngAccount: (String) -> Unit = {},
  onLoadIngBalancesAndTx: (String) -> Unit = {},
  onLoadIngCardTransactions: (String) -> Unit = {},
  onLoadIngStatement: (IngStatementFormat, String, String) -> Unit = { _, _, _ -> },
  onImportIngTransactions: () -> Unit = {},
  onConnectIngOAuth: () -> Unit = {},
  onCompleteIngOAuthExchange: (code: String, state: String) -> Unit = { _, _ -> },
  onRefreshIngOAuth: () -> Unit = {},
  onDisconnectIngOAuth: () -> Unit = {},
  onReconcileIngAccount: (String) -> Unit = {},
  ledgerTransactions: List<BankTransaction> = emptyList(),
  onConfirmReconciliationMatch: (ingTxId: String, ledgerTxId: String) -> Unit = { _, _ -> },
  onUnlinkReconciliationMatch: (ledgerTxId: String) -> Unit = {},
  onImportSingleIngTransaction: (IngTransaction) -> Unit = {},
  externalTab: PayoutWorkspaceTab? = null,
  onTabSelected: (PayoutWorkspaceTab) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  when (destinationsState) {
    is UiState.Loading -> {
      Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    }

    is UiState.Error -> {
      Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
          text = destinationsState.message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodyLarge,
        )
      }
    }

    is UiState.Success -> {
      val destinations = destinationsState.data
      val primary = destinations.firstOrNull { it.primaryDefault } ?: destinations.firstOrNull()
      var activeTab by rememberSaveable { mutableStateOf(externalTab ?: PayoutWorkspaceTab.RAILS) }
      LaunchedEffect(externalTab) {
        if (externalTab != null && externalTab != activeTab) {
          activeTab = externalTab
        }
      }

      LazyColumn(
        modifier = modifier.fillMaxSize().testTag("destinations_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // Segmented Workflow Switcher: Rails | Beneficiaries | Approvals | Schedules | ING API
        item {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            PayoutWorkspaceTab.entries.forEach { tab ->
              val count = when (tab) {
                PayoutWorkspaceTab.RAILS -> destinations.size
                PayoutWorkspaceTab.BENEFICIARIES -> beneficiaries.size
                PayoutWorkspaceTab.APPROVALS -> pendingPayouts.size
                PayoutWorkspaceTab.SCHEDULES -> schedules.size
                PayoutWorkspaceTab.ING_REPORTING -> ingReportingState.accounts.size
              }
              val label = if (count > 0) "${tab.label} ($count)" else tab.label
              FilterChip(
                selected = activeTab == tab,
                onClick = {
                  activeTab = tab
                  onTabSelected(tab)
                },
                label = { Text(label) },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("payout_tab_${tab.name.lowercase()}"),
              )
            }
          }
        }

        if (activeTab == PayoutWorkspaceTab.BENEFICIARIES) {
          item {
            BeneficiariesCardList(
              beneficiaries = beneficiaries,
              onAddBeneficiary = onAddBeneficiary,
              onToggleTrusted = onToggleBeneficiaryTrusted,
              onDeleteBeneficiary = onDeleteBeneficiary,
              onPayBeneficiary = onPayBeneficiary,
              onScheduleBeneficiary = onScheduleBeneficiary,
            )
          }
          return@LazyColumn
        }

        if (activeTab == PayoutWorkspaceTab.APPROVALS) {
          item {
            PayoutApprovalQueueSection(
              pendingPayouts = pendingPayouts,
              defaultCurrency = defaultCurrency,
              onApprove = onApproveQueuedPayout,
              onReject = onRejectQueuedPayout,
              onApproveAll = onApproveAllQueuedPayouts,
              onInspect = onInspectQueuedPayout,
            )
          }
          return@LazyColumn
        }

        if (activeTab == PayoutWorkspaceTab.SCHEDULES) {
          item {
            ScheduledTransfersSection(
              schedules = schedules,
              onCreateSchedule = onCreateSchedule,
              onToggleStatus = onToggleScheduleStatus,
              onRunNow = onRunScheduleNow,
              onDelete = onDeleteSchedule,
              onEdit = onEditSchedule,
              onSkipNext = onSkipScheduleNext,
            )
          }
          return@LazyColumn
        }

        if (activeTab == PayoutWorkspaceTab.ING_REPORTING) {
          item {
            IngReportingPanel(
              state = ingReportingState,
              defaultCurrency = defaultCurrency,
              onSyncAccounts = onSyncIngAccounts,
              onSelectAccount = onSelectIngAccount,
              onLoadBalancesAndTx = onLoadIngBalancesAndTx,
              onLoadCardTransactions = onLoadIngCardTransactions,
              onLoadStatement = onLoadIngStatement,
              onImportTransactions = onImportIngTransactions,
              onConnectOAuth = onConnectIngOAuth,
              onCompleteOAuthExchange = onCompleteIngOAuthExchange,
              onRefreshOAuth = onRefreshIngOAuth,
              onDisconnectOAuth = onDisconnectIngOAuth,
              onReconcileAccount = onReconcileIngAccount,
              ledgerTransactions = ledgerTransactions,
              onConfirmReconciliationMatch = onConfirmReconciliationMatch,
              onUnlinkReconciliationMatch = onUnlinkReconciliationMatch,
              onImportSingleIngTransaction = onImportSingleIngTransaction,
            )
          }
          return@LazyColumn
        }

        // Featured Primary Payout Rail Card
        item {
          Card(
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Box(modifier = Modifier.fillMaxWidth()) {
              Image(
                painter = painterResource(id = R.drawable.img_spatial_card_bg_1796979182608),
                contentDescription = "Payout destination metallic texture",
                contentScale = ContentScale.Crop,
                alpha = 0.35f,
                modifier = Modifier.matchParentSize(),
              )
              Box(
                modifier = Modifier
                  .matchParentSize()
                  .background(
                    Brush.verticalGradient(
                      colors = listOf(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                      ),
                    ),
                  ),
              )
              Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "PRIMARY PAYOUT DESTINATION",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                  )
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                  ) {
                    Text(
                      text = "${destinations.size} LINKED",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.tertiary,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                  }
                }

                if (primary != null) {
                  val primaryIban = ibanDetailsByDestId[primary.id]
                  var revealPrimaryIban by remember(primary.id) { mutableStateOf(false) }
                  Text(
                    text = primary.label,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "${primary.institutionName} • ${primary.railEnum.label} •••• ${primary.accountLast4}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (primaryIban != null) {
                    Surface(
                      shape = MaterialTheme.shapes.medium,
                      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                      modifier = Modifier.fillMaxWidth().testTag("primary_iban_summary_card"),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Column(
                          modifier = Modifier.weight(1f),
                          verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                          Text(
                            text = if (revealPrimaryIban) {
                              "IBAN: ${IbanValidator.formatIban(primaryIban.iban)}"
                            } else {
                              "IBAN: ${IbanValidator.maskIban(primaryIban.iban)}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("primary_iban_value_text"),
                          )
                          Text(
                            text = buildString {
                              append("Holder: ${primaryIban.accountHolderName}")
                              primaryIban.bic?.let { append(" · BIC $it") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                        IconButton(
                          onClick = { revealPrimaryIban = !revealPrimaryIban },
                          modifier = Modifier.size(48.dp).testTag("toggle_primary_iban_visibility"),
                        ) {
                          Icon(
                            imageVector = if (revealPrimaryIban) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (revealPrimaryIban) "Hide full IBAN" else "Show full IBAN",
                            tint = MaterialTheme.colorScheme.primary,
                          )
                        }
                      }
                    }
                  } else {
                    primary.routingHint?.let { hint ->
                      Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  Text(
                    text = "Settlement ETA: ${primary.railEnum.settlementEta}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                } else {
                  Text(
                    text = "No Primary Rail Selected",
                    style = MaterialTheme.typography.headlineSmall,
                  )
                  Text(
                    text = "Link an IBAN bank account, external account, or XR clearing rail to enable one-tap payouts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  Button(
                    onClick = onInitiatePayout,
                    enabled = destinations.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("send_payout_button"),
                  ) {
                    Icon(Icons.Rounded.ArrowOutward, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Payout")
                  }
                  FilledTonalButton(
                    onClick = onAddIbanDestination,
                    modifier = Modifier.height(48.dp).testTag("add_iban_destination_button"),
                  ) {
                    Icon(Icons.Rounded.AccountBalance, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Use IBAN")
                  }
                  OutlinedButton(
                    onClick = onAddDestination,
                    modifier = Modifier.height(48.dp).testTag("add_destination_button"),
                  ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Rail")
                  }
                }
              }
            }
          }
        }

        // Stripe Connect Payout Rail Banner
        item {
          val stripeLinkedCount = destinations.count { it.isStripeLinked }
          var stripeAccountEmail by rememberSaveable { mutableStateOf(defaultStripeEmail) }
          var hasEditedEmail by rememberSaveable { mutableStateOf(false) }
          var stripeEmailError by rememberSaveable { mutableStateOf<String?>(null) }
          var replaceOldAccount by rememberSaveable { mutableStateOf(true) }
          var showRemoveStripeConfirm by remember { mutableStateOf(false) }

          LaunchedEffect(defaultStripeEmail) {
            if (!hasEditedEmail && stripeAccountEmail.isBlank() && defaultStripeEmail.isNotBlank()) {
              stripeAccountEmail = defaultStripeEmail
            }
          }

          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("stripe_payout_rail_banner"),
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
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Stripe Connect Payout Rail",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = if (isBackendConfigured) {
                      "Live Stripe Gateway connected · $stripeLinkedCount linked account(s)"
                    } else if (isStripeRedirectConfigured) {
                      "STRIPE_BACKED_URL configured · Ready to redirect to Stripe Connect"
                    } else {
                      "Ledger Sync Mode · Link a Stripe ba_*/card_* account or configure STRIPE_BACKED_URL"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Surface(
                  shape = CircleShape,
                  color = if (isBackendConfigured || isStripeRedirectConfigured) {
                    MaterialTheme.colorScheme.tertiaryContainer
                  } else {
                    MaterialTheme.colorScheme.secondaryContainer
                  },
                ) {
                  Text(
                    text = if (isBackendConfigured) {
                      "STRIPE LIVE"
                    } else if (isStripeRedirectConfigured) {
                      "STRIPE REDIRECT"
                    } else {
                      "STRIPE READY"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isBackendConfigured || isStripeRedirectConfigured) {
                      MaterialTheme.colorScheme.tertiary
                    } else {
                      MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                  )
                }
              }

              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth().testTag("stripe_onboarding_profile_card"),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = if (onboardingProfile.businessType.equals("company", ignoreCase = true)) {
                        "Company Onboarding Profile"
                      } else {
                        "Individual Onboarding Profile"
                      },
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.SemiBold,
                    )
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                      Text(
                        text = "${onboardingProfile.businessType.uppercase()} · ${onboardingProfile.country} · ${onboardingProfile.currency}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                      )
                    }
                  }
                  Text(
                    text = if (onboardingProfile.businessType.equals("company", ignoreCase = true)) {
                      "Company: ${onboardingProfile.companyName}"
                    } else {
                      "Legal Holder: ${onboardingProfile.legalAccountHolderName}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "Account Email: ${onboardingProfile.accountEmail}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = "${onboardingProfile.bankName} •••• ${onboardingProfile.accountLast4} · ${onboardingProfile.bicSwift}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    text = "Full IBAN is entered only inside Stripe hosted onboarding and is never stored on device.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              OutlinedTextField(
                value = stripeAccountEmail,
                onValueChange = {
                  hasEditedEmail = true
                  stripeAccountEmail = it.take(120)
                  stripeEmailError = null
                },
                label = { Text("Stripe Account Email (for redirect)") },
                placeholder = { Text("account@example.com") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                isError = stripeEmailError != null,
                supportingText = stripeEmailError?.let { err -> { Text(err) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("stripe_redirect_email_input"),
              )

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                  onClick = onLinkStripeDestination,
                  modifier = Modifier.weight(1f).height(48.dp).testTag("link_stripe_destination_button"),
                ) {
                  Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Link Stripe Account")
                }
                if (isBackendConfigured) {
                  OutlinedButton(
                    onClick = onSyncStripeDestinations,
                    modifier = Modifier.height(48.dp).testTag("sync_stripe_destinations_button"),
                  ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync")
                  }
                }
              }

              if (onOpenStripeAccountWithReplace != null) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Replace Old Connected Account",
                      style = MaterialTheme.typography.bodySmall,
                      fontWeight = FontWeight.Medium,
                    )
                    Text(
                      text = "Unlink previous account & clear old Stripe rails when connecting",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Switch(
                    checked = replaceOldAccount,
                    onCheckedChange = { replaceOldAccount = it },
                    modifier = Modifier.testTag("replace_old_stripe_account_switch"),
                  )
                }
              }

              Button(
                onClick = {
                  val clean = stripeAccountEmail.trim().takeIf { it.isNotEmpty() }
                  if (clean != null && (!STRIPE_EMAIL_PATTERN.matches(clean) || SensitiveInputValidator.containsDisallowedSensitiveData(clean))) {
                    stripeEmailError = "Enter a valid Stripe account email address."
                  } else if (onOpenStripeAccountWithReplace != null) {
                    onOpenStripeAccountWithReplace(clean, replaceOldAccount)
                  } else {
                    onOpenStripeAccount(clean)
                  }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_stripe_redirect_button"),
              ) {
                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  if (replaceOldAccount && onOpenStripeAccountWithReplace != null) {
                    "Connect Company Stripe & Replace Old"
                  } else {
                    "Open Stripe Account"
                  },
                )
              }

              if (onRemoveStripeAccount != null) {
                OutlinedButton(
                  onClick = { showRemoveStripeConfirm = true },
                  colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                  ),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                  modifier = Modifier.fillMaxWidth().height(48.dp).testTag("remove_stripe_account_button"),
                ) {
                  Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Remove Old Stripe Account")
                }
              }

              if (showRemoveStripeConfirm && onRemoveStripeAccount != null) {
                AlertDialog(
                  onDismissRequest = { showRemoveStripeConfirm = false },
                  title = { Text("Remove Old Stripe Account?") },
                  text = {
                    Text(
                      "This disconnects the previous Stripe Connect account and removes its linked Stripe payout destinations. Your ING/SEPA and ACH payout rails remain untouched.",
                    )
                  },
                  confirmButton = {
                    Button(
                      onClick = {
                        showRemoveStripeConfirm = false
                        onRemoveStripeAccount()
                      },
                      colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                      ),
                      modifier = Modifier.testTag("confirm_remove_stripe_account_button"),
                    ) {
                      Text("Remove Account")
                    }
                  },
                  dismissButton = {
                    TextButton(onClick = { showRemoveStripeConfirm = false }) {
                      Text("Cancel")
                    }
                  },
                )
              }
            }
          }
        }

        item {
          Text(
            text = "Managed Destinations",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
          )
        }

        if (destinations.isEmpty()) {
          item {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.AccountBalance,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.size(44.dp),
                )
                Text(
                  text = stringResource(R.string.empty_payouts_title),
                  style = MaterialTheme.typography.titleLarge,
                )
                Text(
                  text = stringResource(R.string.empty_payouts_subtitle),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onAddDestination) {
                  Text("Add Payout Destination")
                }
              }
            }
          }
        } else {
          items(destinations, key = { it.id }) { destination ->
            PayoutDestinationCard(
              destination = destination,
              ibanDetails = ibanDetailsByDestId[destination.id],
              onSetPrimary = { onSetPrimary(destination) },
              onEdit = { onEditDestination(destination) },
              onDelete = { onDeleteDestination(destination) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PayoutDestinationCard(
  destination: PayoutDestination,
  ibanDetails: IbanDetails? = null,
  onSetPrimary: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  var revealIban by remember(destination.id) { mutableStateOf(false) }
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      width = if (destination.primaryDefault) 1.5.dp else 1.dp,
      color = if (destination.primaryDefault) {
        MaterialTheme.colorScheme.secondary
      } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
      },
    ),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("destination_card_${destination.id}"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.AccountBalance,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
            )
          }
          Column {
            Text(
              text = destination.label,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "${destination.institutionName} •••• ${destination.accountLast4}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onSetPrimary, modifier = Modifier.size(48.dp)) {
            Icon(
              imageVector = if (destination.primaryDefault) Icons.Rounded.Star else Icons.Rounded.StarOutline,
              contentDescription = "Set ${destination.label} as primary",
              tint = if (destination.primaryDefault) {
                MaterialTheme.colorScheme.secondary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            )
          }
          IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "Edit ${destination.label}")
          }
          IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
              Icons.Rounded.DeleteOutline,
              contentDescription = "Remove ${destination.label}",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = "${destination.railEnum.name} • ${destination.currencyEnum.name}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
        destination.stripeExternalAccountId?.takeIf { it.isNotBlank() }?.let { extId ->
          val maskedExt = if (extId.length > 8) "${extId.take(4)}••${extId.takeLast(4)}" else extId
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiaryContainer,
          ) {
            Text(
              text = maskedExt,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
        if (destination.verificationEnum == VerificationStatus.VERIFIED) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = "Verified",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
        destination.routingHint?.let { hint ->
          Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (ibanDetails != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (revealIban) {
                "IBAN: ${IbanValidator.formatIban(ibanDetails.iban)}"
              } else {
                "IBAN: ${IbanValidator.maskIban(ibanDetails.iban)}"
              },
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = buildString {
                append(ibanDetails.accountHolderName)
                ibanDetails.bic?.let { append(" · BIC $it") }
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(
            onClick = { revealIban = !revealIban },
            modifier = Modifier.size(48.dp).testTag("toggle_iban_visibility_${destination.id}"),
          ) {
            Icon(
              imageVector = if (revealIban) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
              contentDescription = if (revealIban) "Hide IBAN for ${destination.label}" else "Show IBAN for ${destination.label}",
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }
}

private val STRIPE_EMAIL_PATTERN = Regex("^[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+$")
