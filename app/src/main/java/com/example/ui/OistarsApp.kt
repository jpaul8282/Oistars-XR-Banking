package com.example.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.OrbiterPosition
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialColumn
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.SpatialRow
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.resizable
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.unit.DpVolumeOffset
import androidx.xr.scenecore.scene
import com.example.R
import com.example.auth.AuthScreen
import com.example.auth.BiometricAuthManager
import com.example.auth.BiometricLockScreen
import com.example.auth.signOut
import com.example.data.firebase.OistarsRepository
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.BillingBackendClient
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.example.security.AegisVerdict
import com.example.ui.screens.BlockEditorDialog
import com.example.ui.screens.ExecuteTransactionDialog
import com.example.ui.screens.PayoutDestinationDialog
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.SpatialVaultScreen
import com.example.ui.screens.TransactionDetailDialog
import com.example.ui.screens.TransactionHistoryScreen
import com.example.ui.state.AppSection
import com.example.ui.state.OistarsViewModel
import com.example.ui.state.UiState
import com.example.ui.xr.SpatialIncomeExpenseTrendChart3D
import com.example.ui.xr.TrendTimeWindow
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

@Composable
fun AppContent() {
  var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth ->
      currentUser = auth.currentUser
    }
    Firebase.auth.addAuthStateListener(listener)
    onDispose { Firebase.auth.removeAuthStateListener(listener) }
  }

  val user = currentUser
  if (user == null) {
    AuthScreen(
      onAuthSuccess = { currentUser = Firebase.auth.currentUser },
    )
  } else {
    key(user.uid) {
      OistarsAuthenticatedShell(firebaseUser = user)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OistarsAuthenticatedShell(
  firebaseUser: FirebaseUser,
) {
  val uid = firebaseUser.uid
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  val viewModel: OistarsViewModel = viewModel(
    key = uid,
    factory = viewModelFactory {
      initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) {
          "APPLICATION_KEY missing from CreationExtras"
        }
        OistarsViewModel(
          repository = OistarsRepository(app),
          currentUserId = uid,
          initialDisplayName = firebaseUser.displayName ?: "Oistars Member",
          initialEmail = firebaseUser.email,
        )
      }
    },
  )

  val selectedSection by viewModel.selectedSection.collectAsStateWithLifecycle()
  val selectedBlockId by viewModel.selectedBlockId.collectAsStateWithLifecycle()
  val actionMessage by viewModel.actionMessage.collectAsStateWithLifecycle()
  val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
  val blocksState by viewModel.bankingBlocksState.collectAsStateWithLifecycle()
  val destinationsState by viewModel.payoutDestinationsState.collectAsStateWithLifecycle()
  val transactionsState by viewModel.transactionsState.collectAsStateWithLifecycle()

  val profile = (profileState as? UiState.Success)?.data
  val blocks = (blocksState as? UiState.Success)?.data.orEmpty()
  val destinations = (destinationsState as? UiState.Success)?.data.orEmpty()
  val transactions = (transactionsState as? UiState.Success)?.data.orEmpty()
  val defaultCurrency = profile?.currencyEnum ?: CurrencyCode.USD

  val biometricGateRequired = profile?.biometricGateEnabled != false
  var isVaultUnlocked by rememberSaveable(uid) { mutableStateOf(false) }

  if (biometricGateRequired && !isVaultUnlocked) {
    BiometricLockScreen(
      userDisplayName = profile?.displayName ?: firebaseUser.displayName ?: "Oistars Member",
      onUnlocked = { isVaultUnlocked = true },
      onSignOut = {
        viewModel.clearLocalCacheOnSignOut()
        signOut(credentialManager = credentialManager, scope = scope)
      },
    )
    return
  }

  var selectedDestinationId by remember { mutableStateOf<String?>(null) }
  var showBlockDialog by remember { mutableStateOf(false) }
  var editingBlock by remember { mutableStateOf<BankingBlock?>(null) }
  var showDestinationDialog by remember { mutableStateOf(false) }
  var editingDestination by remember { mutableStateOf<PayoutDestination?>(null) }
  var initialDestinationRail by remember { mutableStateOf(PayoutRailType.ACH) }
  var showTxDialog by remember { mutableStateOf(false) }
  var initialTxType by remember { mutableStateOf(TransactionType.PAYOUT) }
  var inspectingTx by remember { mutableStateOf<BankTransaction?>(null) }

  val pendingStripeRedirectUrl by viewModel.pendingStripeRedirectUrl.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(actionMessage) {
    actionMessage?.let { msg ->
      snackbarHostState.showSnackbar(msg)
      viewModel.clearActionMessage()
    }
  }
  LaunchedEffect(pendingStripeRedirectUrl) {
    pendingStripeRedirectUrl?.let { targetUrl ->
      viewModel.clearPendingStripeRedirect()
      try {
        val safeUrl = BillingBackendClient.validateSafeStripeRedirectUrl(targetUrl)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
          addCategory(Intent.CATEGORY_BROWSABLE)
          if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
        }
        context.startActivity(intent)
      } catch (_: ActivityNotFoundException) {
        snackbarHostState.showSnackbar("No browser app available to open Stripe link.")
      } catch (e: Exception) {
        snackbarHostState.showSnackbar(e.localizedMessage ?: "Unable to launch Stripe browser redirect.")
      }
    }
  }

  fun runWithBiometricGuard(
    title: String,
    subtitle: String,
    action: () -> Unit,
  ) {
    if (!biometricGateRequired || !BiometricAuthManager.checkCapability(context).isAvailable) {
      action()
      return
    }
    BiometricAuthManager.authenticate(
      context = context,
      title = title,
      subtitle = subtitle,
      confirmationRequired = true,
      onSuccess = action,
      onError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
      onCancelled = {
        scope.launch { snackbarHostState.showSnackbar("Action cancelled — biometric check required.") }
      },
    )
  }

  // Handle system Back on secondary tabs by returning to Spatial Vault
  BackHandler(enabled = selectedSection != AppSection.SPATIAL_VAULT) {
    viewModel.selectSection(AppSection.SPATIAL_VAULT)
  }

  val spatialCaps = LocalSpatialCapabilities.current
  val xrSession = LocalSession.current
  val isSpatialUiEnabled = spatialCaps.isSpatialUiEnabled
  val isContent3dEnabled = spatialCaps.isContent3dEnabled

  val aegisPosture = remember(
    context,
    biometricGateRequired,
    viewModel.isBackendConfigured,
    viewModel.isCertificatePinningActive,
  ) {
    AegisSecurityLayer.assessDeviceIntegrity(
      context = context,
      biometricGateEnabled = biometricGateRequired,
      isBackendConfigured = viewModel.isBackendConfigured,
      isCertificatePinningActive = viewModel.isCertificatePinningActive,
    )
  }
  val aegisEvents by AegisSecurityLayer.events.collectAsStateWithLifecycle()

  val activeScreenContent: @Composable (Modifier) -> Unit = { contentModifier ->
    when (selectedSection) {
      AppSection.SPATIAL_VAULT -> SpatialVaultScreen(
        profile = profile,
        blocksState = blocksState,
        destinations = destinations,
        transactions = transactions,
        selectedBlockId = selectedBlockId,
        selectedDestinationId = selectedDestinationId,
        isSpatialSessionActive = isSpatialUiEnabled,
        aegisPosture = aegisPosture,
        onSelectBlock = viewModel::selectBlock,
        onSelectDestination = { destId -> selectedDestinationId = destId },
        onOpenCreateBlock = {
          editingBlock = null
          showBlockDialog = true
        },
        onOpenEditBlock = { block ->
          editingBlock = block
          showBlockDialog = true
        },
        onDeleteBlock = { block ->
          viewModel.deleteBankingBlock(block.id, block.blockName)
        },
        onQuickTransaction = { txType ->
          initialTxType = txType
          showTxDialog = true
        },
        onOpenPayoutRails = { viewModel.selectSection(AppSection.PAYOUT_RAILS) },
        onInitializeStarterVault = viewModel::initializeStarterVault,
        modifier = contentModifier,
      )

      AppSection.PAYOUT_RAILS -> PayoutDestinationsScreen(
        destinationsState = destinationsState,
        isBackendConfigured = viewModel.isBackendConfigured,
        isStripeRedirectConfigured = viewModel.isStripeRedirectAvailable,
        defaultStripeEmail = profile?.email ?: firebaseUser.email.orEmpty(),
        onAddDestination = {
          editingDestination = null
          initialDestinationRail = PayoutRailType.ACH
          showDestinationDialog = true
        },
        onLinkStripeDestination = {
          editingDestination = null
          initialDestinationRail = PayoutRailType.STRIPE
          showDestinationDialog = true
        },
        onSyncStripeDestinations = viewModel::syncStripePayoutDestinations,
        onOpenStripeAccount = { email ->
          runWithBiometricGuard(
            title = "Authorize Stripe Redirect",
            subtitle = "Confirm identity before opening Stripe Connect account",
          ) {
            viewModel.openStripeBackedAccount(email)
          }
        },
        onEditDestination = { dest ->
          editingDestination = dest
          initialDestinationRail = dest.railEnum
          showDestinationDialog = true
        },
        onSetPrimary = { dest ->
          viewModel.setPrimaryPayoutDestination(dest.id, dest.label)
        },
        onDeleteDestination = { dest ->
          viewModel.deletePayoutDestination(dest.id, dest.label)
        },
        onInitiatePayout = {
          initialTxType = TransactionType.PAYOUT
          showTxDialog = true
        },
        modifier = contentModifier,
      )

      AppSection.LEDGER -> TransactionHistoryScreen(
        transactionsState = transactionsState,
        destinations = destinations,
        defaultCurrency = defaultCurrency,
        isSpatialSessionActive = isSpatialUiEnabled,
        onNewTransaction = {
          initialTxType = TransactionType.PAYOUT
          showTxDialog = true
        },
        onSelectTransaction = { tx -> inspectingTx = tx },
        modifier = contentModifier,
      )

      AppSection.PROFILE -> ProfileSettingsScreen(
        firebaseUser = firebaseUser,
        profile = profile,
        isSpatialUiEnabled = isSpatialUiEnabled,
        isContent3dEnabled = isContent3dEnabled,
        isBackendConfigured = viewModel.isBackendConfigured,
        isCertificatePinningActive = viewModel.isCertificatePinningActive,
        aegisPosture = aegisPosture,
        aegisEvents = aegisEvents,
        transactions = transactions,
        blocks = blocks,
        onSyncRemoteBalance = viewModel::syncRemoteBalance,
        onAvatarStatusMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        onAuthorizeStatementExport = { onAuthorized ->
          runWithBiometricGuard(
            title = "Authorize Statement Export",
            subtitle = "Confirm biometric identity before exporting encrypted monthly PDF",
            action = onAuthorized,
          )
        },
        onStatementExportResult = { success, message, monthLabel, txCount ->
          AegisSecurityLayer.recordVerdict(
            actionType = "PDF_STATEMENT_EXPORT",
            verdict = AegisVerdict(
              decision = if (success) AegisDecision.ALLOW else AegisDecision.BLOCK,
              riskScore = if (success) 10 else 45,
              reasons = listOf(message),
            ),
            summary = "Statement $monthLabel ($txCount entries) -> AES-128 PDF",
          )
          scope.launch { snackbarHostState.showSnackbar(message) }
        },
        onSaveProfile = { displayName, email, entity, currency, mode, grid, bioGate, alerts, autoApprove, limitCents ->
          runWithBiometricGuard(
            title = "Confirm Account Update",
            subtitle = "Verify identity before changing payout limits or security settings",
          ) {
            viewModel.saveUserProfile(
              displayName = displayName,
              email = email,
              businessEntity = entity,
              preferredCurrency = currency,
              spatialModeDefault = mode,
              spatialGridEnabled = grid,
              biometricGateEnabled = bioGate,
              payoutAlertsEnabled = alerts,
              autoApproveSmallPayouts = autoApprove,
              dailyPayoutLimitCents = limitCents,
            )
          }
        },
        onSignOut = {
          viewModel.clearLocalCacheOnSignOut()
          signOut(credentialManager = credentialManager, scope = scope)
        },
        modifier = contentModifier,
      )
    }
  }

  if (isSpatialUiEnabled) {
    // Native Android XR 3-Panel Spatial Cockpit: Payout Rails + 3D Treasury Vault + Live Ledger
    Subspace {
      SpatialRow {
        SpatialPanel(
          modifier = SubspaceModifier
            .width(380.dp)
            .height(740.dp)
            .movable()
            .resizable(),
        ) {
          Scaffold(
            topBar = {
              TopAppBar(title = { Text("Spatial Payout Rails") })
            },
          ) { innerPadding ->
            PayoutDestinationsScreen(
              destinationsState = destinationsState,
              isBackendConfigured = viewModel.isBackendConfigured,
              isStripeRedirectConfigured = viewModel.isStripeRedirectAvailable,
              defaultStripeEmail = profile?.email ?: firebaseUser.email.orEmpty(),
              onAddDestination = {
                editingDestination = null
                initialDestinationRail = PayoutRailType.ACH
                showDestinationDialog = true
              },
              onLinkStripeDestination = {
                editingDestination = null
                initialDestinationRail = PayoutRailType.STRIPE
                showDestinationDialog = true
              },
              onSyncStripeDestinations = viewModel::syncStripePayoutDestinations,
              onOpenStripeAccount = { email ->
                runWithBiometricGuard(
                  title = "Authorize Stripe Redirect",
                  subtitle = "Confirm identity before opening Stripe Connect account",
                ) {
                  viewModel.openStripeBackedAccount(email)
                }
              },
              onEditDestination = { dest ->
                editingDestination = dest
                initialDestinationRail = dest.railEnum
                showDestinationDialog = true
              },
              onSetPrimary = { dest ->
                viewModel.setPrimaryPayoutDestination(dest.id, dest.label)
              },
              onDeleteDestination = { dest ->
                viewModel.deletePayoutDestination(dest.id, dest.label)
              },
              onInitiatePayout = {
                initialTxType = TransactionType.PAYOUT
                showTxDialog = true
              },
              modifier = Modifier.padding(innerPadding),
            )
          }
        }

        SpatialPanel(
          modifier = SubspaceModifier
            .width(760.dp)
            .height(740.dp)
            .movable()
            .resizable(),
        ) {
          Orbiter(
            position = OrbiterPosition.BottomCenter(
              verticalEdgeAlignment = OrbiterPosition.EdgeAlignment.Outside,
              offset = DpVolumeOffset(y = 24.dp),
            ),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                AppSection.entries.forEach { section ->
                  val (selectedIcon, unselectedIcon) = sectionIcons(section)
                  NavigationBarItem(
                    selected = selectedSection == section,
                    onClick = { viewModel.selectSection(section) },
                    icon = {
                      Icon(
                        imageVector = if (selectedSection == section) selectedIcon else unselectedIcon,
                        contentDescription = section.label,
                      )
                    },
                    label = { Text(section.label) },
                  )
                }
                if (xrSession != null) {
                  FilledTonalIconButton(onClick = { xrSession.scene.requestHomeSpace() }) {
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
                    Text(stringResource(R.string.app_name))
                  }
                },
                actions = {
                  if (xrSession != null) {
                    IconButton(onClick = { xrSession.scene.requestHomeSpace() }) {
                      Icon(
                        imageVector = Icons.Rounded.ViewInAr,
                        contentDescription = "Switch to Home Space",
                      )
                    }
                  }
                },
              )
            },
          ) { innerPadding ->
            activeScreenContent(Modifier.padding(innerPadding))
          }
        }

        SpatialColumn {
          var xrTrendWindow by remember { mutableStateOf(TrendTimeWindow.DAYS_7) }

          SpatialPanel(
            modifier = SubspaceModifier
              .width(460.dp)
              .height(440.dp)
              .movable()
              .resizable(),
          ) {
            Orbiter(
              position = OrbiterPosition.TopCenter(
                verticalEdgeAlignment = OrbiterPosition.EdgeAlignment.Outside,
                offset = DpVolumeOffset(y = 16.dp),
              ),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  TrendTimeWindow.entries.forEach { win ->
                    androidx.compose.material3.FilterChip(
                      selected = xrTrendWindow == win,
                      onClick = { xrTrendWindow = win },
                      label = { Text(win.label, style = MaterialTheme.typography.labelSmall) },
                    )
                  }
                }
              }
            }
            Scaffold(
              topBar = {
                TopAppBar(title = { Text("3D Income & Expense Trends") })
              },
            ) { innerPadding ->
              Box(modifier = Modifier.padding(innerPadding).padding(horizontal = 12.dp, vertical = 6.dp)) {
                SpatialIncomeExpenseTrendChart3D(
                  transactions = transactions,
                  defaultCurrency = defaultCurrency,
                  isSpatialSessionActive = isSpatialUiEnabled,
                  externalWindow = xrTrendWindow,
                  onSelectWindow = { xrTrendWindow = it },
                  onInspectTransaction = { tx -> inspectingTx = tx },
                )
              }
            }
          }

          SpatialPanel(
            modifier = SubspaceModifier
              .width(460.dp)
              .height(340.dp)
              .movable()
              .resizable(),
          ) {
            Scaffold(
              topBar = {
                TopAppBar(title = { Text("3D Telemetry & Ledger") })
              },
            ) { innerPadding ->
              TransactionHistoryScreen(
                transactionsState = transactionsState,
                destinations = destinations,
                defaultCurrency = defaultCurrency,
                isSpatialSessionActive = isSpatialUiEnabled,
                onNewTransaction = {
                  initialTxType = TransactionType.PAYOUT
                  showTxDialog = true
                },
                onSelectTransaction = { tx -> inspectingTx = tx },
                modifier = Modifier.padding(innerPadding),
              )
            }
          }
        }
      }
    }
  } else {
    // Responsive 2D Adaptive Layout (Compact Phone -> NavigationBar; Medium/Expanded Tablet -> NavigationRail)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useNavRail = maxWidth >= 600.dp

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
          TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.background,
              titleContentColor = MaterialTheme.colorScheme.onBackground,
            ),
            title = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primaryContainer,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(6.dp).size(18.dp),
                  )
                }
                Column {
                  Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                  )
                  Text(
                    text = selectedSection.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            },
            actions = {
              if (xrSession != null) {
                IconButton(
                  onClick = { xrSession.scene.requestFullSpace() },
                  modifier = Modifier.size(48.dp).testTag("enter_full_space_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = "Enter Full Space XR",
                    tint = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            },
          )
        },
        bottomBar = {
          if (!useNavRail) {
            NavigationBar(
              containerColor = MaterialTheme.colorScheme.surface,
              modifier = Modifier.navigationBarsPadding(),
            ) {
              AppSection.entries.forEach { section ->
                val (selectedIcon, unselectedIcon) = sectionIcons(section)
                NavigationBarItem(
                  selected = selectedSection == section,
                  onClick = { viewModel.selectSection(section) },
                  icon = {
                    Icon(
                      imageVector = if (selectedSection == section) selectedIcon else unselectedIcon,
                      contentDescription = section.label,
                    )
                  },
                  label = { Text(section.label) },
                  modifier = Modifier.testTag("nav_${section.name.lowercase()}"),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          if (useNavRail) {
            NavigationRail(
              containerColor = MaterialTheme.colorScheme.surface,
              modifier = Modifier.fillMaxHeight(),
            ) {
              Spacer(modifier = Modifier.size(12.dp))
              AppSection.entries.forEach { section ->
                val (selectedIcon, unselectedIcon) = sectionIcons(section)
                NavigationRailItem(
                  selected = selectedSection == section,
                  onClick = { viewModel.selectSection(section) },
                  icon = {
                    Icon(
                      imageVector = if (selectedSection == section) selectedIcon else unselectedIcon,
                      contentDescription = section.label,
                    )
                  },
                  label = { Text(section.label) },
                  modifier = Modifier.testTag("rail_${section.name.lowercase()}"),
                )
              }
            }
          }

          Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
          ) {
            activeScreenContent(
              Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(),
            )
          }
        }
      }
    }
  }

  // Modal Dialogs
  if (showBlockDialog) {
    BlockEditorDialog(
      existingBlock = editingBlock,
      nextOrderIndex = blocks.size.toLong(),
      defaultCurrency = defaultCurrency,
      onDismiss = { showBlockDialog = false },
      onConfirmCreate = { name, type, bal, lim, curr, accent, depth ->
        viewModel.createBankingBlock(
          blockName = name,
          blockType = type,
          initialBalanceCents = bal,
          allocatedLimitCents = lim,
          currency = curr,
          accentColorKey = accent,
          spatialOrder = blocks.size.toLong(),
          spatialDepthDp = depth,
        )
      },
      onConfirmEdit = { id, name, type, lim, curr, accent, depth, status ->
        viewModel.updateBankingBlock(
          blockId = id,
          blockName = name,
          blockType = type,
          allocatedLimitCents = lim,
          currency = curr,
          accentColorKey = accent,
          spatialOrder = editingBlock?.spatialOrder ?: 0L,
          spatialDepthDp = depth,
          status = status,
        )
      },
    )
  }

  if (showDestinationDialog) {
    PayoutDestinationDialog(
      existing = editingDestination,
      defaultCurrency = defaultCurrency,
      initialRail = initialDestinationRail,
      isBackendConfigured = viewModel.isBackendConfigured,
      onDismiss = { showDestinationDialog = false },
      onConfirmCreate = { label, inst, rail, last4, hint, curr, primary, stripeExtId, stripeToken ->
        viewModel.createPayoutDestination(
          label = label,
          institutionName = inst,
          railType = rail,
          accountLast4 = last4,
          routingHint = hint,
          currency = curr,
          primaryDefault = primary,
          stripeExternalAccountId = stripeExtId,
          stripeBankToken = stripeToken,
        )
      },
      onConfirmUpdate = { id, label, inst, rail, last4, hint, curr, stripeExtId ->
        viewModel.updatePayoutDestination(
          destinationId = id,
          label = label,
          institutionName = inst,
          railType = rail,
          accountLast4 = last4,
          routingHint = hint,
          currency = curr,
          verificationStatus = editingDestination?.verificationEnum
            ?: com.example.data.model.VerificationStatus.VERIFIED,
          stripeExternalAccountId = stripeExtId,
        )
      },
    )
  }

  if (showTxDialog) {
    ExecuteTransactionDialog(
      initialType = initialTxType,
      blocks = blocks,
      destinations = destinations,
      defaultCurrency = defaultCurrency,
      onDismiss = { showTxDialog = false },
      onExecute = { title, txType, cents, curr, src, dstBlock, destRail, cat, note, status ->
        val verdict = AegisSecurityLayer.evaluateTransaction(
          title = title,
          txType = txType,
          amountCents = cents,
          sourceBlock = src,
          targetBlock = dstBlock,
          destination = destRail,
          note = note,
          recentTransactions = transactions,
          dailyPayoutLimitCents = profile?.dailyPayoutLimitCents ?: 2_500_000L,
        )
        AegisSecurityLayer.recordVerdict(
          actionType = txType.name,
          verdict = verdict,
          summary = "$title (${verdict.riskScore}/100)",
        )

        val executeCall = {
          viewModel.executeTransaction(
            title = title,
            txType = txType,
            amountCents = cents,
            currency = curr,
            sourceBlock = src,
            targetBlock = dstBlock,
            destination = destRail,
            category = cat,
            note = note,
            status = status,
          )
        }
        when (verdict.decision) {
          AegisDecision.BLOCK -> {
            scope.launch {
              snackbarHostState.showSnackbar(
                "AEGIS blocked transaction: ${verdict.reasons.firstOrNull() ?: "Security policy triggered"}",
              )
            }
          }
          AegisDecision.CHALLENGE -> {
            runWithBiometricGuard(
              title = "AEGIS Step-Up · Risk ${verdict.riskScore}/100",
              subtitle = verdict.reasons.firstOrNull() ?: "Verify biometric identity to authorize",
              action = executeCall,
            )
          }
          AegisDecision.ALLOW -> executeCall()
        }
      },
    )
  }

  inspectingTx?.let { tx ->
    TransactionDetailDialog(
      tx = tx,
      onDismiss = { inspectingTx = null },
      onSettle = {
        runWithBiometricGuard(
          title = "Authorize Settlement",
          subtitle = "Confirm biometric identity to complete pending payout",
        ) {
          viewModel.settlePendingTransaction(tx.id, TransactionStatus.COMPLETED, tx.remotePayoutId)
        }
      },
      onCancelPending = {
        runWithBiometricGuard(
          title = "Cancel Pending Payout",
          subtitle = "Confirm biometric identity to cancel pending payout",
        ) {
          viewModel.settlePendingTransaction(tx.id, TransactionStatus.CANCELLED, tx.remotePayoutId)
        }
      },
      onSaveNote = { newNote -> viewModel.updateTransactionNote(tx.id, newNote) },
      onDelete = { viewModel.deleteTransaction(tx.id) },
      onReconcile = if (viewModel.isBackendConfigured) {
        { viewModel.reconcilePendingTransaction(tx) }
      } else {
        null
      },
    )
  }
}

private fun sectionIcons(section: AppSection) = when (section) {
  AppSection.SPATIAL_VAULT -> Icons.Rounded.Layers to Icons.Outlined.Layers
  AppSection.PAYOUT_RAILS -> Icons.Rounded.AccountBalance to Icons.Outlined.AccountBalance
  AppSection.LEDGER -> Icons.AutoMirrored.Rounded.ReceiptLong to Icons.AutoMirrored.Outlined.ReceiptLong
  AppSection.PROFILE -> Icons.Rounded.Person to Icons.Outlined.Person
}
