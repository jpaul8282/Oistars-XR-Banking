package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockSpendingHealth
import com.example.data.model.BlockStatus
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SpendingCapStatus
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.computeBlockSpendingHealth
import com.example.data.model.formatCents
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.IngAccount
import com.example.data.network.IngBalance
import com.example.data.firebase.OistarsRepository
import com.example.notifications.TreasuryAlert
import com.example.security.AegisPosture
import com.example.security.AegisPostureLevel
import com.example.ui.components.StripeAnalyticsCockpitPanel
import com.example.ui.state.StripeAnalyticsUiState
import com.example.ui.state.UiState
import com.example.ui.theme.VaultGold
import com.example.ui.xr.SpatialCockpit3DView

@Composable
fun SpatialVaultScreen(
  profile: UserProfile?,
  blocksState: UiState<List<BankingBlock>>,
  destinations: List<PayoutDestination> = emptyList(),
  transactions: List<BankTransaction> = emptyList(),
  selectedBlockId: String?,
  selectedDestinationId: String? = null,
  isSpatialSessionActive: Boolean,
  aegisPosture: AegisPosture? = null,
  onSelectBlock: (String?) -> Unit,
  onSelectDestination: (String?) -> Unit = {},
  onOpenCreateBlock: () -> Unit,
  onOpenEditBlock: (BankingBlock) -> Unit,
  onDeleteBlock: (BankingBlock) -> Unit,
  onQuickTransaction: (TransactionType) -> Unit,
  onOpenPayoutRails: () -> Unit = {},
  onOpenScheduleDialog: () -> Unit = {},
  onInitializeStarterVault: () -> Unit,
  ingAccounts: List<IngAccount> = emptyList(),
  ingBalances: List<IngBalance> = emptyList(),
  selectedIngAccountId: String? = null,
  onOpenApprovals: () -> Unit = onOpenPayoutRails,
  onOpenIngReporting: () -> Unit = onOpenPayoutRails,
  fxRatesSnapshot: FxRatesSnapshot? = null,
  isLoadingFxRates: Boolean = false,
  fxErrorMessage: String? = null,
  onRefreshFxRates: () -> Unit = {},
  onOpenFxConverter: (fromCurrency: String, toCurrency: String) -> Unit = { _, _ -> },
  activeAlerts: List<TreasuryAlert> = emptyList(),
  notificationsEnabled: Boolean = true,
  onRequestNotificationPermission: () -> Unit = {},
  schedules: List<ScheduledTransfer> = emptyList(),
  fxHistory7d: FxHistoricalBundle? = null,
  fxHistory30d: FxHistoricalBundle? = null,
  isLoadingFxHistory: Boolean = false,
  stripeAnalyticsState: StripeAnalyticsUiState = StripeAnalyticsUiState(),
  isBackendConfigured: Boolean = false,
  onRefreshStripeAnalytics: () -> Unit = {},
  onOpenStripeSetup: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val currency = profile?.currencyEnum ?: CurrencyCode.USD
  val spatialGridEnabled = profile?.spatialGridEnabled ?: true

  LaunchedEffect(isBackendConfigured) {
    if (isBackendConfigured) {
      while (true) {
        delay(30_000L)
        onRefreshStripeAnalytics()
      }
    }
  }

  when (blocksState) {
    is UiState.Loading -> {
      Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    }

    is UiState.Error -> {
      Box(
        modifier = modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.errorContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = blocksState.message,
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(20.dp),
          )
        }
      }
    }

    is UiState.Success -> {
      val blocks = blocksState.data
      val totalBalanceCents = blocks.sumOf { it.balanceCents }
      val totalCapacityCents = blocks.sumOf { it.allocatedLimitCents }.coerceAtLeast(1L)
      val selectedBlock = blocks.firstOrNull { it.id == selectedBlockId }
      val selectedDestination = destinations.firstOrNull { it.id == selectedDestinationId }

      val inflowCents = transactions
        .filter { it.txTypeEnum == TransactionType.DEPOSIT && it.statusEnum != TransactionStatus.CANCELLED }
        .sumOf { it.amountCents }
      val outflowCents = transactions
        .filter {
          (it.txTypeEnum == TransactionType.PAYOUT || it.txTypeEnum == TransactionType.BILLING_SETTLEMENT) &&
            it.statusEnum != TransactionStatus.CANCELLED
        }
        .sumOf { it.amountCents }
      val pendingPayouts = transactions.filter {
        it.txTypeEnum == TransactionType.PAYOUT && it.statusEnum == TransactionStatus.PENDING
      }
      val pendingCount = transactions.count { it.statusEnum == TransactionStatus.PENDING }
      val pendingApprovalTotalCents = pendingPayouts.sumOf { it.amountCents }
      val blockSpendingHealthMap = blocks.associate { block ->
        block.id to computeBlockSpendingHealth(block, transactions)
      }
      val capAlertBlocks = blockSpendingHealthMap.values.filter {
        it.status == SpendingCapStatus.WARNING || it.status == SpendingCapStatus.EXCEEDED
      }

      LazyColumn(
        modifier = modifier
          .fillMaxSize()
          .testTag("spatial_vault_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // Hero Total Liquidity Card
        item {
          Card(
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Box(modifier = Modifier.fillMaxWidth()) {
              Image(
                painter = painterResource(id = R.drawable.img_xr_vault_hero_1796979180511),
                contentDescription = "Spatial vault background",
                contentScale = ContentScale.Crop,
                alpha = 0.28f,
                modifier = Modifier.matchParentSize(),
              )
              Box(
                modifier = Modifier
                  .matchParentSize()
                  .background(
                    Brush.horizontalGradient(
                      colors = listOf(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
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
                    text = profile?.businessEntity?.takeIf { it.isNotBlank() } ?: "Oistars Spatial Treasury",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    if (aegisPosture != null) {
                      val (pillBg, pillFg) = when (aegisPosture.level) {
                        AegisPostureLevel.FORTRESS ->
                          MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                        AegisPostureLevel.GUARDED ->
                          MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                        AegisPostureLevel.ELEVATED_RISK ->
                          MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                      }
                      Surface(
                        shape = CircleShape,
                        color = pillBg,
                        modifier = Modifier.testTag("aegis_vault_pill"),
                      ) {
                        Row(
                          modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                          Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "AEGIS posture score",
                            tint = pillFg,
                            modifier = Modifier.size(12.dp),
                          )
                          Text(
                            text = "AEGIS ${aegisPosture.score}/100",
                            style = MaterialTheme.typography.labelSmall,
                            color = pillFg,
                          )
                        }
                      }
                    }
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                      Text(
                        text = "${blocks.size} BLOCKS • ${destinations.size} RAILS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                      )
                    }
                  }
                }

                Text(
                  text = formatCents(totalBalanceCents, currency),
                  style = MaterialTheme.typography.displayLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.testTag("total_vault_balance"),
                )

                Text(
                  text = "Allocated Capacity: ${formatCents(if (blocks.isEmpty()) 0L else totalCapacityCents, currency)}",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  QuickActionButton(
                    icon = Icons.Rounded.ArrowDownward,
                    label = "Deposit",
                    onClick = { onQuickTransaction(TransactionType.DEPOSIT) },
                    modifier = Modifier.weight(1f).testTag("quick_deposit_button"),
                  )
                  QuickActionButton(
                    icon = Icons.Rounded.ArrowUpward,
                    label = "Payout",
                    onClick = { onQuickTransaction(TransactionType.PAYOUT) },
                    modifier = Modifier.weight(1f).testTag("quick_payout_button"),
                  )
                  QuickActionButton(
                    icon = Icons.Rounded.SwapHoriz,
                    label = "Transfer",
                    onClick = { onQuickTransaction(TransactionType.BLOCK_TRANSFER) },
                    modifier = Modifier.weight(1f).testTag("quick_transfer_button"),
                  )
                }
              }
            }
          }
        }

        // Spatial Cashflow & Payout Telemetry Strip
        item {
          Row(
            modifier = Modifier.fillMaxWidth().testTag("spatial_telemetry_strip"),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            SpatialMetricChip(
              title = "Inflows",
              value = formatCents(inflowCents, currency),
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
            )
            SpatialMetricChip(
              title = "Outflows",
              value = formatCents(outflowCents, currency),
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f),
            )
            SpatialMetricChip(
              title = "Pending",
              value = "$pendingCount / ${destinations.size} rails",
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f),
            )
          }
        }

        // Monthly Spending Cap Alerts Banner
        if (capAlertBlocks.isNotEmpty()) {
          item {
            val hasExceeded = capAlertBlocks.any { it.status == SpendingCapStatus.EXCEEDED }
            val bannerAccent = if (hasExceeded) MaterialTheme.colorScheme.error else VaultGold
            Surface(
              shape = MaterialTheme.shapes.large,
              color = if (hasExceeded) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
              border = BorderStroke(1.2.dp, bannerAccent.copy(alpha = 0.65f)),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("monthly_cap_alerts_banner"),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Rounded.WarningAmber,
                  contentDescription = "Monthly spending cap alert",
                  tint = bannerAccent,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = if (hasExceeded) {
                      "${capAlertBlocks.count { it.status == SpendingCapStatus.EXCEEDED }} block(s) exceeded monthly cap"
                    } else {
                      "${capAlertBlocks.size} block(s) approaching monthly cap"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasExceeded) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = capAlertBlocks.joinToString(" • ") {
                      "${it.blockName}: ${it.utilizationPercent}%"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasExceeded) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }

        // Unified Local Alerts Banner (Cap Warnings, Due Schedules, FX Target Hits)
        if (activeAlerts.isNotEmpty()) {
          item {
            val hasCritical = activeAlerts.any { it.isCritical }
            val alertAccent = if (hasCritical) MaterialTheme.colorScheme.error else VaultGold
            Surface(
              shape = MaterialTheme.shapes.large,
              color = if (hasCritical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
              border = BorderStroke(1.2.dp, alertAccent.copy(alpha = 0.65f)),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("treasury_alerts_banner"),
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
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = "${activeAlerts.size} active treasury alert(s)",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      color = if (hasCritical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = activeAlerts.take(3).joinToString(" • ") { it.title },
                      style = MaterialTheme.typography.bodySmall,
                      color = if (hasCritical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  if (!notificationsEnabled) {
                    OutlinedButton(
                      onClick = onRequestNotificationPermission,
                      modifier = Modifier
                        .height(48.dp)
                        .testTag("enable_alerts_permission_button"),
                    ) {
                      Text("Notify")
                    }
                  }
                }
              }
            }
          }
        }

        // Unified 3D Spatial Cockpit with interactive layer toggles & guided camera presets
        item {
          SpatialCockpit3DView(
            blocks = blocks,
            destinations = destinations,
            transactions = transactions,
            defaultCurrency = currency,
            selectedBlockId = selectedBlockId,
            selectedDestinationId = selectedDestinationId,
            spatialGridEnabled = spatialGridEnabled,
            isSpatialSessionActive = isSpatialSessionActive,
            onSelectBlock = onSelectBlock,
            onSelectDestination = onSelectDestination,
            onConfigureBlock = onOpenEditBlock,
            onCreateBlock = onOpenCreateBlock,
            onOpenPayoutForDestination = {
              onSelectDestination(it.id)
              onQuickTransaction(TransactionType.PAYOUT)
            },
            onOpenScheduleDialog = onOpenScheduleDialog,
            ingAccounts = ingAccounts,
            ingBalances = ingBalances,
            selectedIngAccountId = selectedIngAccountId,
            pendingApprovalCount = pendingPayouts.size,
            pendingApprovalTotalCents = pendingApprovalTotalCents,
            blockSpendingAlerts = blockSpendingHealthMap,
            onOpenApprovals = onOpenApprovals,
            onOpenIngReporting = onOpenIngReporting,
            fxRatesSnapshot = fxRatesSnapshot,
            isLoadingFxRates = isLoadingFxRates,
            fxErrorMessage = fxErrorMessage,
            onRefreshFxRates = onRefreshFxRates,
            onOpenFxConverter = onOpenFxConverter,
            schedules = schedules,
            fxHistory7d = fxHistory7d,
            fxHistory30d = fxHistory30d,
            isLoadingFxHistory = isLoadingFxHistory,
            stripeAnalytics = stripeAnalyticsState.analytics,
            onRefreshStripeAnalytics = onRefreshStripeAnalytics,
          )
        }

        // Stripe Revenue, Charges & Fee Analytics Cockpit Panel
        item {
          StripeAnalyticsCockpitPanel(
            state = stripeAnalyticsState,
            isBackendConfigured = isBackendConfigured,
            defaultCurrency = currency,
            companyName = OistarsRepository.DEFAULT_STRIPE_COMPANY_NAME,
            accountEmail = OistarsRepository.DEFAULT_STRIPE_EMAIL,
            onRefresh = onRefreshStripeAnalytics,
            onOpenStripeSetup = onOpenStripeSetup,
          )
        }

        // Selected 3D Block Inspector Banner
        item {
          AnimatedVisibility(visible = selectedBlock != null) {
            selectedBlock?.let { block ->
              Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.5.dp, block.accentEnum.color.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(16.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Text(
                      text = "INSPECTING • ${block.blockTypeEnum.label.uppercase()}",
                      style = MaterialTheme.typography.labelSmall,
                      color = block.accentEnum.color,
                    )
                    Text(
                      text = block.blockName,
                      style = MaterialTheme.typography.titleMedium,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "${formatCents(block.balanceCents, block.currencyEnum)} • Depth ${block.spatialDepthDp}dp",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  FilledTonalButton(
                    onClick = { onOpenEditBlock(block) },
                    modifier = Modifier.testTag("inspect_edit_block_button"),
                  ) {
                    Text("Configure")
                  }
                }
              }
            }
          }
        }

        // Selected 3D Orbital Payout Destination Inspector Banner
        item {
          AnimatedVisibility(visible = selectedDestination != null) {
            selectedDestination?.let { dest ->
              Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth().testTag("selected_destination_inspector"),
              ) {
                Row(
                  modifier = Modifier.padding(16.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Text(
                      text = "PAYOUT RAIL • ${dest.railEnum.label.uppercase()}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.tertiary,
                    )
                    Text(
                      text = dest.label,
                      style = MaterialTheme.typography.titleMedium,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "${dest.institutionName} •••• ${dest.accountLast4} • ${dest.railEnum.settlementEta}",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onOpenPayoutRails, modifier = Modifier.size(48.dp)) {
                      Icon(
                        imageVector = Icons.Rounded.AccountBalance,
                        contentDescription = "Manage payout rails",
                        tint = MaterialTheme.colorScheme.primary,
                      )
                    }
                    FilledTonalButton(
                      onClick = { onQuickTransaction(TransactionType.PAYOUT) },
                      modifier = Modifier.testTag("inspect_send_payout_button"),
                    ) {
                      Text("Payout")
                    }
                  }
                }
              }
            }
          }
        }

        // Section Header + Add Block
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Banking Blocks",
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            FilledTonalButton(
              onClick = onOpenCreateBlock,
              modifier = Modifier.testTag("add_banking_block_button"),
            ) {
              Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("New Block")
            }
          }
        }

        if (blocks.isEmpty()) {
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
                  imageVector = Icons.Rounded.Layers,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(44.dp),
                )
                Text(
                  text = stringResource(R.string.empty_blocks_title),
                  style = MaterialTheme.typography.titleLarge,
                )
                Text(
                  text = stringResource(R.string.empty_blocks_subtitle),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  Button(onClick = onOpenCreateBlock) {
                    Text("Create Block")
                  }
                  OutlinedButton(
                    onClick = onInitializeStarterVault,
                    modifier = Modifier.testTag("seed_starter_vault_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.AutoAwesome,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Starter Vault")
                  }
                }
              }
            }
          }
        } else {
          items(blocks, key = { it.id }) { block ->
            BankingBlockCard(
              block = block,
              spendingHealth = blockSpendingHealthMap[block.id],
              isSelected = block.id == selectedBlockId,
              onSelect = {
                SpatialAudioFeedback.play(SpatialAudioCue.CARD_SELECT)
                onSelectBlock(if (block.id == selectedBlockId) null else block.id)
              },
              onEdit = { onOpenEditBlock(block) },
              onDelete = { onDeleteBlock(block) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun QuickActionButton(
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  FilledTonalButton(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
    modifier = modifier.height(48.dp),
  ) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
    Spacer(modifier = Modifier.width(5.dp))
    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
private fun BankingBlockCard(
  block: BankingBlock,
  spendingHealth: BlockSpendingHealth? = null,
  isSelected: Boolean,
  onSelect: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  val accent = block.accentEnum.color
  val limit = block.allocatedLimitCents.coerceAtLeast(1L)
  val progress = (block.balanceCents.toFloat() / limit.toFloat()).coerceIn(0f, 1f)

  Surface(
    shape = MaterialTheme.shapes.large,
    color = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      width = if (isSelected) 1.6.dp else 1.dp,
      color = if (isSelected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
    ),
    modifier = Modifier
      .fillMaxWidth()
      .clip(MaterialTheme.shapes.large)
      .clickable(onClick = onSelect)
      .testTag("banking_block_card_${block.id}"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier = Modifier
              .size(14.dp)
              .clip(RoundedCornerShape(4.dp))
              .background(accent),
          )
          Column {
            Text(
              text = block.blockName,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${block.blockTypeEnum.label} • Z ${block.spatialDepthDp}dp",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          if (block.statusEnum == BlockStatus.LOCKED) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = "Block locked",
              tint = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.size(18.dp).padding(end = 4.dp),
            )
          }
          IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "Edit ${block.blockName}")
          }
          IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
              Icons.Rounded.DeleteOutline,
              contentDescription = "Delete ${block.blockName}",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Text(
          text = formatCents(block.balanceCents, block.currencyEnum),
          style = MaterialTheme.typography.headlineSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "Cap ${formatCents(block.allocatedLimitCents, block.currencyEnum)}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      LinearProgressIndicator(
        progress = { progress },
        color = accent,
        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
      )

      if (spendingHealth != null && spendingHealth.capCents != null) {
        val capColor = when (spendingHealth.status) {
          SpendingCapStatus.EXCEEDED -> MaterialTheme.colorScheme.error
          SpendingCapStatus.WARNING -> VaultGold
          else -> MaterialTheme.colorScheme.tertiary
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Monthly Spend: ${formatCents(spendingHealth.spentThisMonthCents, block.currencyEnum)} / ${formatCents(spendingHealth.capCents, block.currencyEnum)}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "${spendingHealth.status.label} (${spendingHealth.utilizationPercent}%)",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = capColor,
              modifier = Modifier.testTag("block_cap_status_${block.id}"),
            )
          }
          LinearProgressIndicator(
            progress = { spendingHealth.utilizationFraction },
            color = capColor,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
          )
        }
      }
    }
  }
}

@Composable
private fun SpatialMetricChip(
  title: String,
  value: String,
  accent: Color,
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
      Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = accent,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
