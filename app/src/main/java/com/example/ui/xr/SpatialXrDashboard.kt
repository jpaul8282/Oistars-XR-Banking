package com.example.ui.xr

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.OrbiterPosition
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialColumn
import androidx.xr.compose.subspace.SpatialCurvedRow
import androidx.xr.compose.subspace.SpatialCurvedRowDefaults
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SpatialArrangement
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.resizable
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.unit.DpVolumeOffset
import androidx.xr.runtime.Session
import androidx.xr.scenecore.scene
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import com.example.R
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.auth.SensitiveAccessAuthGate
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.formatCents
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.IngAccount
import com.example.data.network.IngBalance
import com.example.ui.state.AppSection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class XrFloatingPanelFocus {
  BALANCES,
  GRAPHS,
  TRANSACTIONS,
  PAYOUTS,
}

enum class XrGraphLens(val label: String) {
  UNIFIED_COCKPIT("Unified Cockpit"),
  INCOME_EXPENSE("Income & Expense 3D"),
  FLOW_GRAPH("3D Cashflow Graph"),
  VAULT_BLOCKS("3D Vault Space"),
  VAULT_GROWTH("3D Vault Growth"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpatialXrDashboardSubspace(
  userId: String,
  userDisplayName: String,
  profile: UserProfile?,
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  transactions: List<BankTransaction>,
  ibanDetailsByDestId: Map<String, IbanDetails> = emptyMap(),
  selectedBlockId: String?,
  selectedDestinationId: String?,
  selectedSection: AppSection,
  isSensitiveAccessUnlocked: Boolean,
  xrSession: Session?,
  snackbarHostState: SnackbarHostState,
  sectionIconsProvider: (AppSection) -> Pair<ImageVector, ImageVector>,
  onSelectSection: (AppSection) -> Unit,
  onSelectBlock: (String?) -> Unit,
  onSelectDestination: (String?) -> Unit,
  onCreateBlock: () -> Unit,
  onOpenEditBlock: (BankingBlock) -> Unit = {},
  onQuickTransaction: (TransactionType) -> Unit,
  onInspectTransaction: (BankTransaction) -> Unit,
  onSensitiveVerified: () -> Unit,
  onLockSensitiveAccess: () -> Unit,
  fxRatesSnapshot: FxRatesSnapshot? = null,
  isLoadingFxRates: Boolean = false,
  fxErrorMessage: String? = null,
  onRefreshFxRates: () -> Unit = {},
  ingAccounts: List<IngAccount> = emptyList(),
  ingBalances: List<IngBalance> = emptyList(),
  selectedIngAccountId: String? = null,
  onOpenApprovals: () -> Unit = { onSelectSection(AppSection.PAYOUT_RAILS) },
  onOpenIngReporting: () -> Unit = { onSelectSection(AppSection.PAYOUT_RAILS) },
  onOpenFxConverter: (fromCurrency: String, toCurrency: String) -> Unit = { _, _ -> },
  schedules: List<ScheduledTransfer> = emptyList(),
  fxHistory7d: FxHistoricalBundle? = null,
  fxHistory30d: FxHistoricalBundle? = null,
  isLoadingFxHistory: Boolean = false,
  activeCenterContent: @Composable (Modifier) -> Unit,
) {
  val defaultCurrency = profile?.currencyEnum ?: CurrencyCode.USD
  var focusedPanel by remember { mutableStateOf<XrFloatingPanelFocus?>(XrFloatingPanelFocus.GRAPHS) }
  var activeGraphLens by remember { mutableStateOf(XrGraphLens.UNIFIED_COCKPIT) }
  var xrTrendWindow by remember { mutableStateOf(TrendTimeWindow.DAYS_7) }

  val balancesDepth by animateDpAsState(
    targetValue = if (focusedPanel == XrFloatingPanelFocus.BALANCES) 48.dp else 0.dp,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "xr_balances_depth",
  )
  val payoutsDepth by animateDpAsState(
    targetValue = if (focusedPanel == XrFloatingPanelFocus.PAYOUTS) 48.dp else 0.dp,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "xr_payouts_depth",
  )
  val centerDepth by animateDpAsState(
    targetValue = if (focusedPanel == XrFloatingPanelFocus.GRAPHS) 36.dp else 0.dp,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "xr_center_depth",
  )
  val transactionsDepth by animateDpAsState(
    targetValue = if (focusedPanel == XrFloatingPanelFocus.TRANSACTIONS) 48.dp else 0.dp,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "xr_tx_depth",
  )

  Subspace {
    SpatialCurvedRow(
      curveRadius = SpatialCurvedRowDefaults.curveRadius,
      horizontalArrangement = SpatialArrangement.spacedBy(20.dp),
    ) {
      // Left Wing Column: Floating Account Balances + Protected Payout Destinations Gate
      SpatialColumn(
        verticalArrangement = SpatialArrangement.spacedBy(18.dp),
      ) {
        SpatialPanel(
          modifier = SubspaceModifier
            .width(390.dp)
            .height(430.dp)
            .offset(z = balancesDepth)
            .movable()
            .resizable(),
        ) {
          Scaffold(
            topBar = {
              TopAppBar(
                title = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      Icons.Rounded.AccountBalanceWallet,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(18.dp),
                    )
                    Text("Account Balances", style = MaterialTheme.typography.titleMedium)
                  }
                },
                actions = {
                  IconButton(
                    onClick = {
                      SpatialAudioFeedback.play(SpatialAudioCue.PANEL_FOCUS, azimuthPan = -0.65f)
                      focusedPanel = if (focusedPanel == XrFloatingPanelFocus.BALANCES) null else XrFloatingPanelFocus.BALANCES
                    },
                    modifier = Modifier.size(48.dp).testTag("xr_focus_balances_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.CenterFocusStrong,
                      contentDescription = "Toggle forward focus on Account Balances panel",
                      tint = if (focusedPanel == XrFloatingPanelFocus.BALANCES) {
                        MaterialTheme.colorScheme.primary
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      },
                    )
                  }
                },
              )
            },
          ) { innerPadding ->
            SpatialAccountBalancesPanelContent(
              blocks = blocks,
              defaultCurrency = defaultCurrency,
              selectedBlockId = selectedBlockId,
              onSelectBlock = onSelectBlock,
              onCreateBlock = onCreateBlock,
              onQuickTransaction = onQuickTransaction,
              modifier = Modifier.padding(innerPadding),
            )
          }
        }

        SpatialPanel(
          modifier = SubspaceModifier
            .width(390.dp)
            .height(350.dp)
            .offset(z = payoutsDepth)
            .movable()
            .resizable(),
        ) {
          Scaffold(
            topBar = {
              TopAppBar(
                title = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = if (isSensitiveAccessUnlocked) Icons.Rounded.AccountBalance else Icons.Rounded.Lock,
                      contentDescription = null,
                      tint = if (isSensitiveAccessUnlocked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                      modifier = Modifier.size(18.dp),
                    )
                    Text("Payout Destinations", style = MaterialTheme.typography.titleMedium)
                  }
                },
                actions = {
                  if (isSensitiveAccessUnlocked) {
                    IconButton(
                      onClick = onLockSensitiveAccess,
                      modifier = Modifier.size(48.dp).testTag("xr_lock_payouts_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock payout destinations and profile",
                        tint = MaterialTheme.colorScheme.secondary,
                      )
                    }
                  }
                },
              )
            },
          ) { innerPadding ->
            SpatialProtectedPayoutsPanelContent(
              userId = userId,
              userDisplayName = userDisplayName,
              destinations = destinations,
              ibanDetailsByDestId = ibanDetailsByDestId,
              isSensitiveAccessUnlocked = isSensitiveAccessUnlocked,
              onVerified = onSensitiveVerified,
              onOpenFullPayouts = { onSelectSection(AppSection.PAYOUT_RAILS) },
              onInitiatePayout = { onQuickTransaction(TransactionType.PAYOUT) },
              modifier = Modifier.padding(innerPadding),
            )
          }
        }
      }

      // Center Stage Panel: Interactive 3D Financial Graphs & Active Section Workspace
      SpatialPanel(
        modifier = SubspaceModifier
          .width(700.dp)
          .height(798.dp)
          .offset(z = centerDepth)
          .movable()
          .resizable(),
      ) {
        Orbiter(
          position = OrbiterPosition.TopCenter(
            verticalEdgeAlignment = OrbiterPosition.EdgeAlignment.Outside,
            offset = DpVolumeOffset(y = 18.dp),
          ),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              XrGraphLens.entries.forEach { lens ->
                FilterChip(
                  selected = selectedSection == AppSection.SPATIAL_VAULT && activeGraphLens == lens,
                  onClick = {
                    activeGraphLens = lens
                    onSelectSection(AppSection.SPATIAL_VAULT)
                    focusedPanel = XrFloatingPanelFocus.GRAPHS
                  },
                  label = { Text(lens.label, style = MaterialTheme.typography.labelSmall) },
                  modifier = Modifier.testTag("xr_orbiter_lens_${lens.name.lowercase()}"),
                )
              }
              if (activeGraphLens == XrGraphLens.INCOME_EXPENSE && selectedSection == AppSection.SPATIAL_VAULT) {
                TrendTimeWindow.entries.forEach { win ->
                  FilterChip(
                    selected = xrTrendWindow == win,
                    onClick = { xrTrendWindow = win },
                    label = { Text(win.label, style = MaterialTheme.typography.labelSmall) },
                  )
                }
              }
            }
          }
        }

        Orbiter(
          position = OrbiterPosition.BottomCenter(
            verticalEdgeAlignment = OrbiterPosition.EdgeAlignment.Outside,
            offset = DpVolumeOffset(y = 24.dp),
          ),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AppSection.entries.forEach { section ->
                val (selectedIcon, unselectedIcon) = sectionIconsProvider(section)
                NavigationBarItem(
                  selected = selectedSection == section,
                  onClick = { onSelectSection(section) },
                  icon = {
                    Icon(
                      imageVector = if (selectedSection == section) selectedIcon else unselectedIcon,
                      contentDescription = section.label,
                    )
                  },
                  label = { Text(section.label) },
                )
              }
              if (isSensitiveAccessUnlocked) {
                FilledTonalIconButton(
                  onClick = onLockSensitiveAccess,
                  modifier = Modifier.size(48.dp).testTag("xr_orbiter_lock_sensitive"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Lock sensitive profile and payout destinations",
                  )
                }
              }
              if (xrSession != null) {
                FilledTonalIconButton(
                  onClick = { xrSession.scene.requestHomeSpace() },
                  modifier = Modifier.size(48.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = "Switch to Home Space",
                  )
                }
              }
            }
          }
        }

        Scaffold(
          snackbarHost = { SnackbarHost(snackbarHostState) },
          topBar = {
            TopAppBar(
              title = {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Column {
                    Text(stringResource(R.string.app_name))
                    Text(
                      text = if (selectedSection == AppSection.SPATIAL_VAULT) {
                        "Spatial Financial Cockpit · ${activeGraphLens.label}"
                      } else {
                        selectedSection.label
                      },
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              },
              actions = {
                IconButton(
                  onClick = {
                    SpatialAudioFeedback.play(SpatialAudioCue.PANEL_FOCUS, azimuthPan = 0f)
                    focusedPanel = if (focusedPanel == XrFloatingPanelFocus.GRAPHS) null else XrFloatingPanelFocus.GRAPHS
                  },
                  modifier = Modifier.size(48.dp).testTag("xr_focus_graphs_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Bring Financial Graphs panel forward",
                    tint = if (focusedPanel == XrFloatingPanelFocus.GRAPHS) {
                      MaterialTheme.colorScheme.primary
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                }
              },
            )
          },
        ) { innerPadding ->
          if (selectedSection == AppSection.SPATIAL_VAULT) {
            SpatialFinancialGraphsPanelContent(
              activeLens = activeGraphLens,
              blocks = blocks,
              destinations = destinations,
              transactions = transactions,
              defaultCurrency = defaultCurrency,
              selectedBlockId = selectedBlockId,
              selectedDestinationId = selectedDestinationId,
              spatialGridEnabled = profile?.spatialGridEnabled ?: true,
              externalWindow = xrTrendWindow,
              onSelectLens = { activeGraphLens = it },
              onSelectWindow = { xrTrendWindow = it },
              onSelectBlock = onSelectBlock,
              onSelectDestination = onSelectDestination,
              onInspectTransaction = onInspectTransaction,
              onConfigureBlock = onOpenEditBlock,
              onCreateBlock = onCreateBlock,
              fxRatesSnapshot = fxRatesSnapshot,
              isLoadingFxRates = isLoadingFxRates,
              fxErrorMessage = fxErrorMessage,
              onRefreshFxRates = onRefreshFxRates,
              ingAccounts = ingAccounts,
              ingBalances = ingBalances,
              selectedIngAccountId = selectedIngAccountId,
              onOpenApprovals = onOpenApprovals,
              onOpenIngReporting = onOpenIngReporting,
              onOpenFxConverter = onOpenFxConverter,
              schedules = schedules,
              fxHistory7d = fxHistory7d,
              fxHistory30d = fxHistory30d,
              isLoadingFxHistory = isLoadingFxHistory,
              modifier = Modifier.padding(innerPadding),
            )
          } else {
            activeCenterContent(Modifier.padding(innerPadding))
          }
        }
      }

      // Right Wing Panel: Floating Recent Transactions Telemetry
      SpatialPanel(
        modifier = SubspaceModifier
          .width(410.dp)
          .height(798.dp)
          .offset(z = transactionsDepth)
          .movable()
          .resizable(),
      ) {
        Scaffold(
          topBar = {
            TopAppBar(
              title = {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    Icons.AutoMirrored.Rounded.ReceiptLong,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                  )
                  Text("Recent Transactions", style = MaterialTheme.typography.titleMedium)
                }
              },
              actions = {
                IconButton(
                  onClick = {
                    SpatialAudioFeedback.play(SpatialAudioCue.PANEL_FOCUS, azimuthPan = 0.65f)
                    focusedPanel = if (focusedPanel == XrFloatingPanelFocus.TRANSACTIONS) null else XrFloatingPanelFocus.TRANSACTIONS
                  },
                  modifier = Modifier.size(48.dp).testTag("xr_focus_transactions_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Bring Recent Transactions panel forward",
                    tint = if (focusedPanel == XrFloatingPanelFocus.TRANSACTIONS) {
                      MaterialTheme.colorScheme.primary
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                }
              },
            )
          },
        ) { innerPadding ->
          SpatialRecentTransactionsPanelContent(
            transactions = transactions,
            defaultCurrency = defaultCurrency,
            onSelectTransaction = onInspectTransaction,
            onNewTransaction = { onQuickTransaction(TransactionType.PAYOUT) },
            onOpenFullLedger = { onSelectSection(AppSection.LEDGER) },
            modifier = Modifier.padding(innerPadding),
          )
        }
      }
    }
  }
}

@Composable
fun SpatialAccountBalancesPanelContent(
  blocks: List<BankingBlock>,
  defaultCurrency: CurrencyCode,
  selectedBlockId: String?,
  onSelectBlock: (String?) -> Unit,
  onCreateBlock: () -> Unit,
  onQuickTransaction: (TransactionType) -> Unit,
  modifier: Modifier = Modifier,
) {
  val totalBalanceCents = blocks.sumOf { it.balanceCents }
  val totalCapacityCents = blocks.sumOf { it.allocatedLimitCents }.coerceAtLeast(1L)

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("xr_balances_panel"),
    contentPadding = PaddingValues(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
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
              text = "TOTAL LIQUIDITY",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "${blocks.size} blocks",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Text(
            text = formatCents(totalBalanceCents, defaultCurrency),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("xr_balances_total"),
          )
          Text(
            text = "Capacity ${formatCents(if (blocks.isEmpty()) 0L else totalCapacityCents, defaultCurrency)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilledTonalButton(
              onClick = { onQuickTransaction(TransactionType.DEPOSIT) },
              contentPadding = PaddingValues(horizontal = 8.dp),
              modifier = Modifier.weight(1f).height(48.dp).testTag("xr_quick_deposit"),
            ) {
              Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Deposit", maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(
              onClick = { onQuickTransaction(TransactionType.BLOCK_TRANSFER) },
              contentPadding = PaddingValues(horizontal = 8.dp),
              modifier = Modifier.weight(1f).height(48.dp).testTag("xr_quick_transfer"),
            ) {
              Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Move", maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
    }

    if (blocks.isEmpty()) {
      item {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text("No account blocks yet", style = MaterialTheme.typography.titleSmall)
            FilledTonalButton(onClick = onCreateBlock, modifier = Modifier.height(48.dp)) {
              Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Create Block")
            }
          }
        }
      }
    } else {
      items(blocks, key = { it.id }) { block ->
        val selected = block.id == selectedBlockId
        val limit = block.allocatedLimitCents.coerceAtLeast(1L)
        val fraction = (block.balanceCents.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
        val accent = block.accentEnum.color

        Surface(
          shape = MaterialTheme.shapes.medium,
          color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable {
              SpatialAudioFeedback.play(SpatialAudioCue.CARD_SELECT, azimuthPan = -0.65f)
              onSelectBlock(if (selected) null else block.id)
            }
            .testTag("xr_balance_block_${block.id}"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                Box(
                  modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent),
                )
                Text(
                  text = block.blockName,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Text(
                text = formatCents(block.balanceCents, block.currencyEnum),
                style = MaterialTheme.typography.titleSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
              )
            }
            LinearProgressIndicator(
              progress = { fraction },
              color = accent,
              trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
              modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
            )
          }
        }
      }
    }
  }
}

@Composable
fun SpatialFinancialGraphsPanelContent(
  activeLens: XrGraphLens,
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  transactions: List<BankTransaction>,
  defaultCurrency: CurrencyCode,
  selectedBlockId: String?,
  selectedDestinationId: String?,
  spatialGridEnabled: Boolean,
  externalWindow: TrendTimeWindow,
  onSelectLens: (XrGraphLens) -> Unit,
  onSelectWindow: (TrendTimeWindow) -> Unit,
  onSelectBlock: (String?) -> Unit,
  onSelectDestination: (String?) -> Unit,
  onInspectTransaction: (BankTransaction) -> Unit,
  onConfigureBlock: (BankingBlock) -> Unit = {},
  onCreateBlock: () -> Unit = {},
  fxRatesSnapshot: FxRatesSnapshot? = null,
  isLoadingFxRates: Boolean = false,
  fxErrorMessage: String? = null,
  onRefreshFxRates: () -> Unit = {},
  ingAccounts: List<IngAccount> = emptyList(),
  ingBalances: List<IngBalance> = emptyList(),
  selectedIngAccountId: String? = null,
  onOpenApprovals: () -> Unit = {},
  onOpenIngReporting: () -> Unit = {},
  onOpenFxConverter: (fromCurrency: String, toCurrency: String) -> Unit = { _, _ -> },
  schedules: List<ScheduledTransfer> = emptyList(),
  fxHistory7d: FxHistoricalBundle? = null,
  fxHistory30d: FxHistoricalBundle? = null,
  isLoadingFxHistory: Boolean = false,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("xr_graphs_panel"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        XrGraphLens.entries.forEach { lens ->
          FilterChip(
            selected = activeLens == lens,
            onClick = { onSelectLens(lens) },
            leadingIcon = {
              val icon = when (lens) {
                XrGraphLens.UNIFIED_COCKPIT -> Icons.Rounded.ViewInAr
                XrGraphLens.INCOME_EXPENSE -> Icons.AutoMirrored.Rounded.ShowChart
                XrGraphLens.FLOW_GRAPH -> Icons.Rounded.ViewInAr
                XrGraphLens.VAULT_BLOCKS -> Icons.Rounded.Layers
                XrGraphLens.VAULT_GROWTH -> Icons.Rounded.AccountBalanceWallet
              }
              Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text(lens.label) },
            modifier = Modifier.height(48.dp).testTag("xr_graph_lens_${lens.name.lowercase()}"),
          )
        }
      }
    }

    item {
      when (activeLens) {
        XrGraphLens.UNIFIED_COCKPIT -> SpatialCockpit3DView(
          blocks = blocks,
          destinations = destinations,
          transactions = transactions,
          defaultCurrency = defaultCurrency,
          selectedBlockId = selectedBlockId,
          selectedDestinationId = selectedDestinationId,
          spatialGridEnabled = spatialGridEnabled,
          isSpatialSessionActive = true,
          onSelectBlock = onSelectBlock,
          onSelectDestination = onSelectDestination,
          onConfigureBlock = onConfigureBlock,
          onCreateBlock = onCreateBlock,
          ingAccounts = ingAccounts,
          ingBalances = ingBalances,
          selectedIngAccountId = selectedIngAccountId,
          fxRatesSnapshot = fxRatesSnapshot,
          isLoadingFxRates = isLoadingFxRates,
          fxErrorMessage = fxErrorMessage,
          onRefreshFxRates = onRefreshFxRates,
          onOpenApprovals = onOpenApprovals,
          onOpenIngReporting = onOpenIngReporting,
          onOpenFxConverter = onOpenFxConverter,
          schedules = schedules,
          fxHistory7d = fxHistory7d,
          fxHistory30d = fxHistory30d,
          isLoadingFxHistory = isLoadingFxHistory,
        )

        XrGraphLens.INCOME_EXPENSE -> SpatialIncomeExpenseTrendChart3D(
          transactions = transactions,
          defaultCurrency = defaultCurrency,
          isSpatialSessionActive = true,
          externalWindow = externalWindow,
          onSelectWindow = onSelectWindow,
          onInspectTransaction = onInspectTransaction,
        )

        XrGraphLens.FLOW_GRAPH -> SpatialAnalyticsChart3D(
          transactions = transactions,
          destinations = destinations,
          defaultCurrency = defaultCurrency,
          isSpatialSessionActive = true,
          onSelectTransaction = onInspectTransaction,
        )

        XrGraphLens.VAULT_BLOCKS -> SpatialBankingCanvas(
          blocks = blocks,
          destinations = destinations,
          transactions = transactions,
          selectedBlockId = selectedBlockId,
          selectedDestinationId = selectedDestinationId,
          spatialGridEnabled = spatialGridEnabled,
          isSpatialSessionActive = true,
          onSelectBlock = onSelectBlock,
          onSelectDestination = onSelectDestination,
        )

        XrGraphLens.VAULT_GROWTH -> SpatialVaultGrowth3DView(
          blocks = blocks,
          transactions = transactions,
          defaultCurrency = defaultCurrency,
          selectedBlockId = selectedBlockId,
          spatialGridEnabled = spatialGridEnabled,
          isSpatialSessionActive = true,
          onSelectBlock = onSelectBlock,
          onConfigureBlock = onConfigureBlock,
          onCreateBlock = onCreateBlock,
        )
      }
    }
  }
}

@Composable
fun SpatialRecentTransactionsPanelContent(
  transactions: List<BankTransaction>,
  defaultCurrency: CurrencyCode,
  onSelectTransaction: (BankTransaction) -> Unit,
  onNewTransaction: () -> Unit,
  onOpenFullLedger: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var typeFilter by remember { mutableStateOf<TransactionType?>(null) }
  val filtered = remember(transactions, typeFilter) {
    transactions
      .filter { typeFilter == null || it.txTypeEnum == typeFilter }
      .take(12)
  }
  val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.US) }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("xr_transactions_panel"),
    contentPadding = PaddingValues(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = typeFilter == null,
          onClick = { typeFilter = null },
          label = { Text("All (${transactions.size})") },
          modifier = Modifier.height(48.dp).testTag("xr_tx_filter_all"),
        )
        FilterChip(
          selected = typeFilter == TransactionType.DEPOSIT,
          onClick = {
            typeFilter = if (typeFilter == TransactionType.DEPOSIT) null else TransactionType.DEPOSIT
          },
          label = { Text("Income") },
          modifier = Modifier.height(48.dp).testTag("xr_tx_filter_deposit"),
        )
        FilterChip(
          selected = typeFilter == TransactionType.PAYOUT,
          onClick = {
            typeFilter = if (typeFilter == TransactionType.PAYOUT) null else TransactionType.PAYOUT
          },
          label = { Text("Payouts") },
          modifier = Modifier.height(48.dp).testTag("xr_tx_filter_payout"),
        )
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilledTonalButton(
          onClick = onNewTransaction,
          modifier = Modifier.weight(1f).height(48.dp).testTag("xr_new_transaction_button"),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Record")
        }
        FilledTonalButton(
          onClick = onOpenFullLedger,
          modifier = Modifier.height(48.dp).testTag("xr_open_full_ledger_button"),
        ) {
          Text("Full Ledger")
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "No matching recent transactions in this view.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
          )
        }
      }
    } else {
      items(filtered, key = { it.id }) { tx ->
        val (icon, tint, prefix) = when (tx.txTypeEnum) {
          TransactionType.DEPOSIT -> Triple(Icons.Rounded.ArrowDownward, MaterialTheme.colorScheme.tertiary, "+")
          TransactionType.BLOCK_TRANSFER -> Triple(Icons.Rounded.SwapHoriz, MaterialTheme.colorScheme.primary, "")
          TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT ->
            Triple(Icons.Rounded.ArrowUpward, MaterialTheme.colorScheme.secondary, "-")
        }
        val dateText = dateFormatter.format(tx.createdAt?.toDate() ?: Date())

        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable {
              SpatialAudioFeedback.play(SpatialAudioCue.CARD_SELECT, azimuthPan = 0.65f)
              onSelectTransaction(tx)
            }
            .testTag("xr_tx_card_${tx.id}"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = tx.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${tx.category} • $dateText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = "$prefix${formatCents(tx.amountCents, defaultCurrency)}",
                style = MaterialTheme.typography.labelLarge,
                color = tint,
                fontWeight = FontWeight.Bold,
              )
              if (tx.statusEnum == TransactionStatus.PENDING) {
                Text(
                  text = "Pending",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.secondary,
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
fun SpatialProtectedPayoutsPanelContent(
  userId: String,
  userDisplayName: String,
  destinations: List<PayoutDestination>,
  isSensitiveAccessUnlocked: Boolean,
  onVerified: () -> Unit,
  onOpenFullPayouts: () -> Unit,
  onInitiatePayout: () -> Unit,
  modifier: Modifier = Modifier,
  ibanDetailsByDestId: Map<String, IbanDetails> = emptyMap(),
) {
  if (!isSensitiveAccessUnlocked) {
    SensitiveAccessAuthGate(
      userId = userId,
      userDisplayName = userDisplayName,
      protectedResourceLabel = "Payout Destinations",
      onVerified = onVerified,
      compact = true,
      modifier = modifier.testTag("xr_protected_payouts_locked"),
    )
    return
  }

  val primary = destinations.firstOrNull { it.primaryDefault } ?: destinations.firstOrNull()
  val primaryIban = primary?.let { ibanDetailsByDestId[it.id] }
  var revealPrimaryIban by remember(primary?.id) { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("xr_protected_payouts_panel"),
    contentPadding = PaddingValues(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "VERIFIED ACCESS · ${destinations.size} DESTINATIONS",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
              fontWeight = FontWeight.Bold,
            )
          }
          if (primary != null) {
            Text(
              text = primary.label,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "${primary.institutionName} • ${primary.railEnum.label} •••• ${primary.accountLast4}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (primaryIban != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = if (revealPrimaryIban) {
                      "IBAN: ${IbanValidator.formatIban(primaryIban.iban)}"
                    } else {
                      "IBAN: ${IbanValidator.maskIban(primaryIban.iban)}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("xr_primary_iban_text"),
                  )
                  primaryIban.bic?.let { bic ->
                    Text(
                      text = "BIC: $bic · ${primaryIban.accountHolderName}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                IconButton(
                  onClick = { revealPrimaryIban = !revealPrimaryIban },
                  modifier = Modifier.size(48.dp).testTag("xr_toggle_iban_button"),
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
            Text("No primary payout destination linked.", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }

    items(destinations.take(4), key = { it.id }) { dest ->
      val destIban = ibanDetailsByDestId[dest.id]
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().testTag("xr_payout_item_${dest.id}"),
      ) {
        Row(
          modifier = Modifier.padding(10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(dest.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
              text = destIban?.let {
                "${dest.institutionName} · ${IbanValidator.maskIban(it.iban)}"
              } ?: "${dest.institutionName} •••• ${dest.accountLast4}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            dest.routingHint?.let { hint ->
              Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
          Text(
            text = dest.railEnum.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onInitiatePayout,
          enabled = destinations.isNotEmpty(),
          modifier = Modifier.weight(1f).height(48.dp).testTag("xr_send_payout_button"),
        ) {
          Text("Send Payout")
        }
        FilledTonalButton(
          onClick = onOpenFullPayouts,
          modifier = Modifier.height(48.dp).testTag("xr_manage_rails_button"),
        ) {
          Text("Manage")
        }
      }
    }
  }
}
