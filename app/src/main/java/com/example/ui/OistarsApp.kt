package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.scenecore.scene
import com.example.R
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.auth.AuthScreen
import com.example.auth.AutoLockTimeout
import com.example.auth.BiometricAuthManager
import com.example.auth.BiometricLockScreen
import com.example.auth.SessionSecurityManager
import com.example.auth.signOut
import com.example.data.firebase.OistarsRepository
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.BillingBackendClient
import com.example.notifications.FxRateAlertStore
import com.example.notifications.TreasuryAlertsManager
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.example.security.AegisVerdict
import com.example.ui.components.GlobalSearchDialog
import com.example.ui.components.GlobalSearchTarget
import com.example.ui.screens.BeneficiaryEditorDialog
import com.example.ui.screens.BlockEditorDialog
import com.example.ui.screens.ExecuteTransactionDialog
import com.example.ui.screens.FxConverterDialog
import com.example.ui.screens.PayoutDestinationDialog
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.screens.PayoutWorkspaceTab
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ScheduleTransferDialog
import com.example.ui.screens.SpatialVaultScreen
import com.example.ui.screens.TransactionDetailDialog
import com.example.ui.screens.TransactionHistoryScreen
import com.example.ui.state.AppSection
import com.example.ui.state.OistarsViewModel
import com.example.ui.state.UiState
import kotlinx.coroutines.delay
import com.example.ui.xr.SpatialXrDashboardSubspace
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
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
  val selectedPayoutTab by viewModel.selectedPayoutTab.collectAsStateWithLifecycle()
  val selectedBlockId by viewModel.selectedBlockId.collectAsStateWithLifecycle()
  val actionMessage by viewModel.actionMessage.collectAsStateWithLifecycle()
  val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
  val blocksState by viewModel.bankingBlocksState.collectAsStateWithLifecycle()
  val destinationsState by viewModel.payoutDestinationsState.collectAsStateWithLifecycle()
  val transactionsState by viewModel.transactionsState.collectAsStateWithLifecycle()
  val scheduledTransfersState by viewModel.scheduledTransfersState.collectAsStateWithLifecycle()
  val beneficiariesState by viewModel.beneficiariesState.collectAsStateWithLifecycle()
  val ingReportingState by viewModel.ingReportingState.collectAsStateWithLifecycle()
  val fxRatesState by viewModel.fxRatesState.collectAsStateWithLifecycle()
  val stripeAnalyticsState by viewModel.stripeAnalyticsState.collectAsStateWithLifecycle()
  val ibanDetailsMap by viewModel.ibanDetailsMap.collectAsStateWithLifecycle()

  val profile = (profileState as? UiState.Success)?.data
  val blocks = (blocksState as? UiState.Success)?.data.orEmpty()
  val destinations = (destinationsState as? UiState.Success)?.data.orEmpty()
  val transactions = (transactionsState as? UiState.Success)?.data.orEmpty()
  val schedules = (scheduledTransfersState as? UiState.Success)?.data.orEmpty()
  val beneficiaries = (beneficiariesState as? UiState.Success)?.data.orEmpty()
  val pendingPayouts = remember(transactions) {
    transactions.filter { it.statusEnum == TransactionStatus.PENDING && it.txTypeEnum == TransactionType.PAYOUT }
  }
  val defaultCurrency = profile?.currencyEnum ?: CurrencyCode.USD
  val activeCurrencyCodes = remember(blocks, ingReportingState.accounts) {
    (blocks.map { it.currency } + ingReportingState.accounts.map { it.currency })
      .map { it.trim().uppercase() }
      .filter { it.length == 3 }
      .distinct()
      .sorted()
  }
  LaunchedEffect(defaultCurrency, activeCurrencyCodes) {
    viewModel.refreshFxRates(
      baseCurrency = defaultCurrency,
      extraCurrencies = activeCurrencyCodes,
    )
  }
  val hostView = LocalView.current
  DisposableEffect(hostView) {
    SpatialAudioFeedback.attachHostView(hostView)
    onDispose {
      SpatialAudioFeedback.attachHostView(null)
    }
  }
  LaunchedEffect(uid) {
    SpatialAudioFeedback.syncFromPreferences(context, uid)
  }

  // Single Session Unlock with configurable Auto-Lock Timer
  val biometricGateRequired = profile?.biometricGateEnabled != false
  var isVaultUnlocked by rememberSaveable(uid) { mutableStateOf(false) }
  var autoLockTimeout by remember(uid) {
    mutableStateOf(SessionSecurityManager.getAutoLockTimeout(context, uid))
  }
  var lastActiveEpochMs by rememberSaveable(uid) { mutableStateOf(0L) }
  var nowEpochMs by remember { mutableStateOf(System.currentTimeMillis()) }
  var backgroundedSincePause by rememberSaveable(uid) { mutableStateOf(false) }
  val memberDisplayName = profile?.displayName ?: firebaseUser.displayName ?: "Oistars Member"
  val isSessionUnlocked = !biometricGateRequired || isVaultUnlocked

  val lockSessionNow: () -> Unit = {
    isVaultUnlocked = false
    lastActiveEpochMs = 0L
    backgroundedSincePause = false
  }

  var hasNotificationPerm by remember {
    mutableStateOf(TreasuryAlertsManager.hasNotificationPermission(context))
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, biometricGateRequired, autoLockTimeout) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_PAUSE -> {
          if (isVaultUnlocked) {
            backgroundedSincePause = true
          }
        }
        Lifecycle.Event.ON_RESUME -> {
          val now = System.currentTimeMillis()
          nowEpochMs = now
          hasNotificationPerm = TreasuryAlertsManager.hasNotificationPermission(context)
          if (biometricGateRequired && isVaultUnlocked && backgroundedSincePause) {
            if (SessionSecurityManager.shouldAutoLock(lastActiveEpochMs, now, autoLockTimeout, returnedFromBackground = true)) {
              lockSessionNow()
            } else {
              lastActiveEpochMs = now
            }
          }
          backgroundedSincePause = false
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(isVaultUnlocked, biometricGateRequired, autoLockTimeout) {
    if (isVaultUnlocked && biometricGateRequired && autoLockTimeout != AutoLockTimeout.ON_EXIT) {
      while (isVaultUnlocked) {
        delay(1000L)
        val now = System.currentTimeMillis()
        nowEpochMs = now
        if (SessionSecurityManager.shouldAutoLock(lastActiveEpochMs, now, autoLockTimeout, returnedFromBackground = false)) {
          lockSessionNow()
          break
        }
      }
    }
  }

  val sessionCountdownLabel = remember(nowEpochMs, lastActiveEpochMs, autoLockTimeout, isSessionUnlocked) {
    if (!biometricGateRequired) {
      "Disabled"
    } else if (isSessionUnlocked) {
      val rem = SessionSecurityManager.remainingMillis(lastActiveEpochMs, nowEpochMs, autoLockTimeout)
      SessionSecurityManager.formatCountdown(rem, autoLockTimeout)
    } else {
      null
    }
  }

  if (biometricGateRequired && !isVaultUnlocked) {
    BiometricLockScreen(
      userId = uid,
      userDisplayName = memberDisplayName,
      onUnlocked = {
        val now = System.currentTimeMillis()
        lastActiveEpochMs = now
        nowEpochMs = now
        backgroundedSincePause = false
        isVaultUnlocked = true
      },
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
  var showScheduleDialog by remember { mutableStateOf(false) }
  var scheduleInitialBeneficiary by remember { mutableStateOf<Beneficiary?>(null) }
  var editingSchedule by remember { mutableStateOf<ScheduledTransfer?>(null) }
  var showBeneficiaryDialog by remember { mutableStateOf(false) }
  var inspectingTx by remember { mutableStateOf<BankTransaction?>(null) }
  var showGlobalSearch by remember { mutableStateOf(false) }
  var showFxConverterDialog by remember { mutableStateOf(false) }
  var fxConverterFrom by remember { mutableStateOf(defaultCurrency.name) }
  var fxConverterTo by remember {
    mutableStateOf(if (defaultCurrency.name == "EUR") "USD" else "EUR")
  }
  var fxRateAlerts by remember(uid) {
    mutableStateOf(FxRateAlertStore.loadAlerts(context, uid))
  }
  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasNotificationPerm = granted
  }
  val activeTreasuryAlerts = remember(
    blocks,
    transactions,
    schedules,
    fxRatesState.snapshot,
    fxRateAlerts,
  ) {
    TreasuryAlertsManager.evaluateTreasuryAlerts(
      blocks = blocks,
      transactions = transactions,
      schedules = schedules,
      fxSnapshot = fxRatesState.snapshot,
      fxAlerts = fxRateAlerts,
    )
  }
  LaunchedEffect(activeTreasuryAlerts, profile?.payoutAlertsEnabled, hasNotificationPerm) {
    if (profile?.payoutAlertsEnabled != false && hasNotificationPerm) {
      TreasuryAlertsManager.dispatchNewLocalAlerts(
        context = context,
        userId = uid,
        alerts = activeTreasuryAlerts,
      )
    }
  }
  LaunchedEffect(schedules.size, blocks.size, destinations.size) {
    if (schedules.isNotEmpty() && blocks.isNotEmpty()) {
      viewModel.runDueAutoSchedulesIfNeeded(schedules, blocks, destinations)
    }
  }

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
  val pendingIngAuthUrl = ingReportingState.pendingOAuthAuthorize?.authorizationUrl
  LaunchedEffect(pendingIngAuthUrl) {
    val safeUrl = pendingIngAuthUrl?.takeIf { it.startsWith("https://") } ?: return@LaunchedEffect
    try {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
      context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
      snackbarHostState.showSnackbar("Open the ING consent link in a browser, then paste the callback code.")
    } catch (e: Exception) {
      snackbarHostState.showSnackbar(e.localizedMessage ?: "Unable to launch ING authorization link.")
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
        onOpenScheduleDialog = {
          scheduleInitialBeneficiary = null
          showScheduleDialog = true
        },
        onInitializeStarterVault = viewModel::initializeStarterVault,
        ingAccounts = ingReportingState.accounts,
        ingBalances = ingReportingState.balances,
        selectedIngAccountId = ingReportingState.selectedAccountId,
        onOpenApprovals = { viewModel.openPayoutTab(PayoutWorkspaceTab.APPROVALS) },
        onOpenIngReporting = { viewModel.openPayoutTab(PayoutWorkspaceTab.ING_REPORTING) },
        fxRatesSnapshot = fxRatesState.snapshot,
        isLoadingFxRates = fxRatesState.isLoading,
        fxErrorMessage = fxRatesState.errorMessage,
        onRefreshFxRates = {
          viewModel.refreshFxRates(
            baseCurrency = defaultCurrency,
            extraCurrencies = activeCurrencyCodes,
          )
        },
        onOpenFxConverter = { from, to ->
          fxConverterFrom = from
          fxConverterTo = to
          showFxConverterDialog = true
        },
        activeAlerts = activeTreasuryAlerts,
        notificationsEnabled = hasNotificationPerm,
        onRequestNotificationPermission = {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          }
        },
        schedules = schedules,
        fxHistory7d = fxRatesState.history7d,
        fxHistory30d = fxRatesState.history30d,
        isLoadingFxHistory = fxRatesState.isLoadingHistory,
        stripeAnalyticsState = stripeAnalyticsState,
        isBackendConfigured = viewModel.isBackendConfigured,
        onRefreshStripeAnalytics = { viewModel.refreshStripeAnalytics() },
        onOpenStripeSetup = { viewModel.openPayoutTab(PayoutWorkspaceTab.RAILS) },
        modifier = contentModifier,
      )

      AppSection.PAYOUT_RAILS -> {
        PayoutDestinationsScreen(
          destinationsState = destinationsState,
          isBackendConfigured = viewModel.isBackendConfigured,
          isStripeRedirectConfigured = viewModel.isStripeRedirectAvailable,
          defaultStripeEmail = OistarsRepository.DEFAULT_STRIPE_EMAIL,
          ibanDetailsByDestId = ibanDetailsMap,
          defaultCurrency = defaultCurrency,
          beneficiaries = beneficiaries,
          pendingPayouts = pendingPayouts,
          schedules = schedules,
          onAddDestination = {
            editingDestination = null
            initialDestinationRail = PayoutRailType.ACH
            showDestinationDialog = true
          },
          onAddIbanDestination = {
            editingDestination = null
            initialDestinationRail = PayoutRailType.SEPA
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
              subtitle = "Confirm identity to connect Oistars Webshopbrands Inc.",
            ) {
              viewModel.openStripeBackedAccount(
                accountEmail = email ?: OistarsRepository.DEFAULT_STRIPE_EMAIL,
                businessType = OistarsRepository.DEFAULT_STRIPE_BUSINESS_TYPE,
                companyName = OistarsRepository.DEFAULT_STRIPE_COMPANY_NAME,
                country = "NL",
                defaultCurrency = "EUR",
                replaceExistingAccount = false,
              )
            }
          },
          onOpenStripeAccountWithReplace = { email, replaceOld ->
            runWithBiometricGuard(
              title = if (replaceOld) "Replace Old Stripe Account" else "Authorize Stripe Redirect",
              subtitle = if (replaceOld) {
                "Confirm identity to remove old account & connect Oistars Webshopbrands Inc."
              } else {
                "Confirm identity before opening Stripe Connect account"
              },
            ) {
              viewModel.openStripeBackedAccount(
                accountEmail = email ?: OistarsRepository.DEFAULT_STRIPE_EMAIL,
                businessType = OistarsRepository.DEFAULT_STRIPE_BUSINESS_TYPE,
                companyName = OistarsRepository.DEFAULT_STRIPE_COMPANY_NAME,
                country = "NL",
                defaultCurrency = "EUR",
                replaceExistingAccount = replaceOld,
                removeOldDestinations = replaceOld,
              )
            }
          },
          onRemoveStripeAccount = {
            runWithBiometricGuard(
              title = "Remove Old Stripe Account",
              subtitle = "Confirm identity to unlink the old Stripe account and payout rails",
            ) {
              viewModel.removeStripeAccountAndDestinations(removeDestinations = true)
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
          onAddBeneficiary = { showBeneficiaryDialog = true },
          onToggleBeneficiaryTrusted = viewModel::toggleBeneficiaryTrusted,
          onDeleteBeneficiary = viewModel::deleteBeneficiary,
          onPayBeneficiary = { ben ->
            if (ben.destinationId != null) selectedDestinationId = ben.destinationId
            initialTxType = TransactionType.PAYOUT
            showTxDialog = true
          },
          onScheduleBeneficiary = { ben ->
            scheduleInitialBeneficiary = ben
            showScheduleDialog = true
          },
          onApproveQueuedPayout = { tx ->
            runWithBiometricGuard(
              title = "Approve Queued Payout",
              subtitle = "Confirm identity to release ${tx.title}",
            ) {
              viewModel.settlePendingTransaction(tx.id, TransactionStatus.COMPLETED, tx.remotePayoutId)
              SpatialAudioFeedback.play(SpatialAudioCue.TX_APPROVE)
            }
          },
          onRejectQueuedPayout = { tx ->
            viewModel.settlePendingTransaction(tx.id, TransactionStatus.CANCELLED, tx.remotePayoutId)
            SpatialAudioFeedback.play(SpatialAudioCue.TX_BLOCK_OR_REJECT)
          },
          onApproveAllQueuedPayouts = { list ->
            runWithBiometricGuard(
              title = "Batch Approve ${list.size} Payouts",
              subtitle = "Confirm identity to settle all queued payouts",
            ) {
              viewModel.batchApprovePayouts(list)
              SpatialAudioFeedback.play(SpatialAudioCue.TX_APPROVE)
            }
          },
          onInspectQueuedPayout = { tx -> inspectingTx = tx },
          onCreateSchedule = {
            editingSchedule = null
            scheduleInitialBeneficiary = null
            showScheduleDialog = true
          },
          onToggleScheduleStatus = viewModel::toggleScheduledTransferStatus,
          onRunScheduleNow = { sched ->
            viewModel.runScheduledTransferNow(sched, blocks, destinations)
          },
          onDeleteSchedule = viewModel::deleteScheduledTransfer,
          onEditSchedule = { sched ->
            scheduleInitialBeneficiary = null
            editingSchedule = sched
            showScheduleDialog = true
          },
          onSkipScheduleNext = viewModel::skipNextScheduledOccurrence,
          ingReportingState = ingReportingState,
          onSyncIngAccounts = viewModel::syncIngSpecAndAccounts,
          onSelectIngAccount = viewModel::selectIngAccount,
          onLoadIngBalancesAndTx = { accountId ->
            viewModel.loadIngBalancesAndTransactions(accountId, transactions)
          },
          onLoadIngCardTransactions = { accountId -> viewModel.loadIngCardTransactions(accountId) },
          onLoadIngStatement = { fmt, date, accountId -> viewModel.loadIngStatement(fmt, date, accountId) },
          onImportIngTransactions = { viewModel.importIngTransactions(defaultCurrency) },
          onConnectIngOAuth = { viewModel.startIngOAuthConnect() },
          onCompleteIngOAuthExchange = { code, state -> viewModel.completeIngOAuthExchange(code, state) },
          onRefreshIngOAuth = viewModel::refreshIngOAuthToken,
          onDisconnectIngOAuth = viewModel::disconnectIngOAuth,
          onReconcileIngAccount = { accountId ->
            viewModel.reconcileIngAccount(ledgerTransactions = transactions, accountId = accountId)
          },
          ledgerTransactions = transactions,
          onConfirmReconciliationMatch = { ingTxId, ledgerTxId ->
            viewModel.updateTransactionReconciliationLink(ledgerTxId, ingTxId)
          },
          onUnlinkReconciliationMatch = { ledgerTxId ->
            viewModel.updateTransactionReconciliationLink(ledgerTxId, null)
          },
          onImportSingleIngTransaction = { ingTx ->
            viewModel.importSingleIngTransaction(ingTx, defaultCurrency)
          },
          externalTab = selectedPayoutTab,
          onTabSelected = viewModel::selectPayoutTab,
          modifier = contentModifier,
        )
      }

      AppSection.LEDGER -> TransactionHistoryScreen(
        transactionsState = transactionsState,
        destinations = destinations,
        defaultCurrency = defaultCurrency,
        userId = uid,
        companyName = profile?.businessEntity?.takeIf { it.isNotBlank() }
          ?: OistarsRepository.DEFAULT_STRIPE_COMPANY_NAME,
        isSpatialSessionActive = isSpatialUiEnabled,
        onNewTransaction = {
          initialTxType = TransactionType.PAYOUT
          showTxDialog = true
        },
        onSelectTransaction = { tx -> inspectingTx = tx },
        onExportMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        modifier = contentModifier,
      )

      AppSection.PROFILE -> {
        ProfileSettingsScreen(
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
            onLockSensitiveAccess = {
              lockSessionNow()
              scope.launch { snackbarHostState.showSnackbar("Session locked.") }
            },
            autoLockTimeout = autoLockTimeout,
            sessionCountdownLabel = sessionCountdownLabel,
            onSelectAutoLockTimeout = { chosen ->
              autoLockTimeout = chosen
              SessionSecurityManager.setAutoLockTimeout(context, uid, chosen)
              val now = System.currentTimeMillis()
              lastActiveEpochMs = now
              nowEpochMs = now
              scope.launch { snackbarHostState.showSnackbar("Auto-lock set to ${chosen.label}") }
            },
            onSignOut = {
              viewModel.clearLocalCacheOnSignOut()
              signOut(credentialManager = credentialManager, scope = scope)
            },
            modifier = contentModifier,
          )
      }
    }
  }

  if (isSpatialUiEnabled) {
    // Native Android XR Curved Multi-Panel Floating Dashboard:
    // Account Balances + Financial Graphs 3D + Recent Transactions + Protected Payout Destinations
    SpatialXrDashboardSubspace(
      userId = uid,
      userDisplayName = memberDisplayName,
      profile = profile,
      blocks = blocks,
      destinations = destinations,
      transactions = transactions,
      ibanDetailsByDestId = ibanDetailsMap,
      selectedBlockId = selectedBlockId,
      selectedDestinationId = selectedDestinationId,
      selectedSection = selectedSection,
      isSensitiveAccessUnlocked = isSessionUnlocked,
      xrSession = xrSession,
      snackbarHostState = snackbarHostState,
      sectionIconsProvider = ::sectionIcons,
      onSelectSection = viewModel::selectSection,
      onSelectBlock = viewModel::selectBlock,
      onSelectDestination = { destId -> selectedDestinationId = destId },
      onCreateBlock = {
        editingBlock = null
        showBlockDialog = true
      },
      onOpenEditBlock = { block ->
        editingBlock = block
        showBlockDialog = true
      },
      onQuickTransaction = { txType ->
        initialTxType = txType
        showTxDialog = true
      },
      onInspectTransaction = { tx -> inspectingTx = tx },
      onSensitiveVerified = {
        val now = System.currentTimeMillis()
        lastActiveEpochMs = now
        nowEpochMs = now
        isVaultUnlocked = true
      },
      onLockSensitiveAccess = {
        lockSessionNow()
        scope.launch { snackbarHostState.showSnackbar("Session locked.") }
      },
      fxRatesSnapshot = fxRatesState.snapshot,
      isLoadingFxRates = fxRatesState.isLoading,
      fxErrorMessage = fxRatesState.errorMessage,
      onRefreshFxRates = {
        viewModel.refreshFxRates(
          baseCurrency = defaultCurrency,
          extraCurrencies = activeCurrencyCodes,
        )
      },
      ingAccounts = ingReportingState.accounts,
      ingBalances = ingReportingState.balances,
      selectedIngAccountId = ingReportingState.selectedAccountId,
      onOpenApprovals = { viewModel.openPayoutTab(PayoutWorkspaceTab.APPROVALS) },
      onOpenIngReporting = { viewModel.openPayoutTab(PayoutWorkspaceTab.ING_REPORTING) },
      onOpenFxConverter = { from, to ->
        fxConverterFrom = from
        fxConverterTo = to
        showFxConverterDialog = true
      },
      schedules = schedules,
      fxHistory7d = fxRatesState.history7d,
      fxHistory30d = fxRatesState.history30d,
      isLoadingFxHistory = fxRatesState.isLoadingHistory,
      activeCenterContent = activeScreenContent,
    )
  } else {
    // Responsive 2D Adaptive Layout (Compact Phone -> NavigationBar; Medium/Expanded Tablet -> NavigationRail)
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .pointerInput(isVaultUnlocked) {
          awaitPointerEventScope {
            while (true) {
              awaitPointerEvent(PointerEventPass.Initial)
              if (isVaultUnlocked) {
                lastActiveEpochMs = System.currentTimeMillis()
              }
            }
          }
        },
    ) {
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
              IconButton(
                onClick = { showGlobalSearch = true },
                modifier = Modifier.size(48.dp).testTag("global_search_topbar_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Search,
                  contentDescription = "Global search",
                  tint = MaterialTheme.colorScheme.onBackground,
                )
              }
              if (isSessionUnlocked && biometricGateRequired) {
                sessionCountdownLabel?.let { label ->
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                  ) {
                    Text(
                      text = label,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).testTag("topbar_autolock_badge"),
                    )
                  }
                }
                IconButton(
                  onClick = {
                    lockSessionNow()
                    scope.launch { snackbarHostState.showSnackbar("Session locked.") }
                  },
                  modifier = Modifier.size(48.dp).testTag("lock_sensitive_topbar_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Lock session now",
                    tint = MaterialTheme.colorScheme.secondary,
                  )
                }
              }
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
      onConfirmCreateWithCap = { name, type, bal, lim, curr, accent, depth, capCents, thresholdPct ->
        viewModel.createBankingBlock(
          blockName = name,
          blockType = type,
          initialBalanceCents = bal,
          allocatedLimitCents = lim,
          currency = curr,
          accentColorKey = accent,
          spatialOrder = blocks.size.toLong(),
          spatialDepthDp = depth,
          monthlySpendingCapCents = capCents,
          alertThresholdPercent = thresholdPct,
        )
      },
      onConfirmEditWithCap = { id, name, type, lim, curr, accent, depth, status, capCents, thresholdPct ->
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
          monthlySpendingCapCents = capCents,
          alertThresholdPercent = thresholdPct,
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
      existingIban = editingDestination?.let { ibanDetailsMap[it.id] },
      onDismiss = { showDestinationDialog = false },
      onConfirmCreateWithIban = { label, inst, rail, last4, hint, curr, primary, stripeExtId, stripeToken, iban, bic, holder ->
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
          iban = iban,
          bic = bic,
          accountHolderName = holder,
        )
      },
      onConfirmUpdateWithIban = { id, label, inst, rail, last4, hint, curr, stripeExtId, iban, bic, holder ->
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
          iban = iban,
          bic = bic,
          accountHolderName = holder,
        )
      },
    )
  }

  if (showTxDialog) {
    val handleExecuteTx: (
      String,
      TransactionType,
      Long,
      CurrencyCode,
      BankingBlock?,
      BankingBlock?,
      PayoutDestination?,
      String,
      String?,
      TransactionStatus,
      Long?,
    ) -> Unit = { title, txType, cents, curr, src, dstBlock, destRail, cat, note, status, targetCents ->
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
        fxRatesSnapshot = fxRatesState.snapshot,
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
          targetAmountCents = targetCents,
        )
        SpatialAudioFeedback.play(SpatialAudioCue.TX_CONFIRM)
      }
      when (verdict.decision) {
        AegisDecision.BLOCK -> {
          SpatialAudioFeedback.play(SpatialAudioCue.TX_BLOCK_OR_REJECT)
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
    }
    ExecuteTransactionDialog(
      initialType = initialTxType,
      blocks = blocks,
      destinations = destinations,
      defaultCurrency = defaultCurrency,
      onDismiss = { showTxDialog = false },
      fxRatesSnapshot = fxRatesState.snapshot,
      onExecute = { title, txType, cents, curr, src, dstBlock, destRail, cat, note, status ->
        handleExecuteTx(title, txType, cents, curr, src, dstBlock, destRail, cat, note, status, null)
      },
      onExecuteWithFx = handleExecuteTx,
    )
  }

  if (showFxConverterDialog) {
    FxConverterDialog(
      initialFromCurrency = fxConverterFrom,
      initialToCurrency = fxConverterTo,
      fxSnapshot = fxRatesState.snapshot,
      fxAlerts = fxRateAlerts,
      canTransferBetweenBlocks = blocks.size >= 2,
      onSaveAlert = { base, quote, direction, targetRate ->
        fxRateAlerts = FxRateAlertStore.saveAlert(
          context = context,
          userId = uid,
          baseCurrency = base,
          quoteCurrency = quote,
          direction = direction,
          targetRate = targetRate,
        )
        scope.launch {
          snackbarHostState.showSnackbar("FX alert set for $base/$quote ${direction.symbol} $targetRate")
        }
      },
      onDeleteAlert = { alertId ->
        fxRateAlerts = FxRateAlertStore.deleteAlert(context = context, userId = uid, alertId = alertId)
      },
      onOpenBlockTransfer = {
        initialTxType = TransactionType.BLOCK_TRANSFER
        showTxDialog = true
      },
      onRefreshFx = {
        viewModel.refreshFxRates(
          baseCurrency = defaultCurrency,
          extraCurrencies = activeCurrencyCodes,
        )
      },
      history7d = fxRatesState.history7d,
      history30d = fxRatesState.history30d,
      isLoadingHistory = fxRatesState.isLoadingHistory,
      onDismiss = { showFxConverterDialog = false },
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
          SpatialAudioFeedback.play(SpatialAudioCue.TX_APPROVE)
        }
      },
      onCancelPending = {
        runWithBiometricGuard(
          title = "Cancel Pending Payout",
          subtitle = "Confirm biometric identity to cancel pending payout",
        ) {
          viewModel.settlePendingTransaction(tx.id, TransactionStatus.CANCELLED, tx.remotePayoutId)
          SpatialAudioFeedback.play(SpatialAudioCue.TX_BLOCK_OR_REJECT)
        }
      },
      onSaveNote = { newNote -> viewModel.updateTransactionNote(tx.id, newNote) },
      onSaveNoteAndVat = { newNote, vatOverride ->
        viewModel.updateTransactionNoteAndVat(tx.id, newNote, vatOverride)
      },
      onDelete = { viewModel.deleteTransaction(tx.id) },
      onReconcile = if (viewModel.isBackendConfigured) {
        { viewModel.reconcilePendingTransaction(tx) }
      } else {
        null
      },
      userId = uid,
      onReceiptAttachmentChanged = { attachmentId, fileName ->
        viewModel.updateTransactionReceiptAttachment(tx.id, attachmentId, fileName)
      },
    )
  }

  if (showScheduleDialog) {
    val activeEdit = editingSchedule
    ScheduleTransferDialog(
      blocks = blocks,
      destinations = destinations,
      beneficiaries = beneficiaries,
      defaultCurrency = defaultCurrency,
      initialBeneficiary = scheduleInitialBeneficiary,
      editingSchedule = activeEdit,
      onDismiss = {
        showScheduleDialog = false
        editingSchedule = null
      },
      onConfirm = { title, txType, cents, curr, freq, src, dstBlk, dest, benName, cat, note, firstRunMs, reqApproval ->
        viewModel.createScheduledTransfer(
          title = title,
          txType = txType,
          amountCents = cents,
          currency = curr,
          frequency = freq,
          sourceBlock = src,
          targetBlock = dstBlk,
          destination = dest,
          beneficiaryName = benName,
          category = cat,
          note = note,
          firstRunEpochMs = firstRunMs,
          requiresApproval = reqApproval,
        )
      },
      onConfirmWithAutoExecute = { title, txType, cents, curr, freq, src, dstBlk, dest, benName, cat, note, firstRunMs, reqApproval, autoExec ->
        if (activeEdit != null) {
          viewModel.updateScheduledTransfer(
            scheduleId = activeEdit.id,
            title = title,
            txType = txType,
            amountCents = cents,
            currency = curr,
            frequency = freq,
            sourceBlock = src,
            targetBlock = dstBlk,
            destination = dest,
            beneficiaryName = benName,
            category = cat,
            note = note,
            nextRunEpochMs = firstRunMs,
            status = activeEdit.statusEnum,
            requiresApproval = reqApproval,
            autoExecuteEnabled = autoExec,
          )
        } else {
          viewModel.createScheduledTransfer(
            title = title,
            txType = txType,
            amountCents = cents,
            currency = curr,
            frequency = freq,
            sourceBlock = src,
            targetBlock = dstBlk,
            destination = dest,
            beneficiaryName = benName,
            category = cat,
            note = note,
            firstRunEpochMs = firstRunMs,
            requiresApproval = reqApproval,
            autoExecuteEnabled = autoExec,
          )
        }
      },
    )
  }

  if (showBeneficiaryDialog) {
    BeneficiaryEditorDialog(
      defaultCurrency = defaultCurrency,
      destinations = destinations,
      onDismiss = { showBeneficiaryDialog = false },
      onConfirm = { name, rel, bank, rail, last4, hint, curr, destId, defAmt, trusted, notes, iban, bic ->
        viewModel.createBeneficiary(
          name = name,
          relationship = rel,
          bankName = bank,
          railType = rail,
          accountLast4 = last4,
          routingHint = hint,
          currency = curr,
          destinationId = destId,
          defaultAmountCents = defAmt,
          trusted = trusted,
          notes = notes,
          iban = iban,
          bic = bic,
        )
      },
    )
  }

  if (showGlobalSearch) {
    GlobalSearchDialog(
      blocks = blocks,
      transactions = transactions,
      destinations = destinations,
      schedules = schedules,
      beneficiaries = beneficiaries,
      stripeCharges = stripeAnalyticsState.analytics?.charges.orEmpty(),
      defaultCurrency = defaultCurrency,
      onSelectTarget = { target ->
        when (target) {
          is GlobalSearchTarget.TransactionTarget -> {
            viewModel.selectSection(AppSection.LEDGER)
            inspectingTx = target.transaction
          }
          is GlobalSearchTarget.BlockTarget -> {
            viewModel.selectBlock(target.block.id)
            viewModel.selectSection(AppSection.SPATIAL_VAULT)
          }
          is GlobalSearchTarget.DestinationTarget -> {
            selectedDestinationId = target.destination.id
            viewModel.openPayoutTab(PayoutWorkspaceTab.RAILS)
          }
          is GlobalSearchTarget.ScheduleTarget -> {
            viewModel.openPayoutTab(PayoutWorkspaceTab.SCHEDULES)
          }
          is GlobalSearchTarget.BeneficiaryTarget -> {
            viewModel.openPayoutTab(PayoutWorkspaceTab.BENEFICIARIES)
          }
          is GlobalSearchTarget.StripeChargeTarget -> {
            viewModel.selectSection(AppSection.SPATIAL_VAULT)
            scope.launch {
              snackbarHostState.showSnackbar(
                "Stripe charge ${target.charge.id} (${target.charge.status})",
              )
            }
          }
        }
      },
      onDismiss = { showGlobalSearch = false },
    )
  }
}

private fun sectionIcons(section: AppSection) = when (section) {
  AppSection.SPATIAL_VAULT -> Icons.Rounded.Layers to Icons.Outlined.Layers
  AppSection.PAYOUT_RAILS -> Icons.Rounded.AccountBalance to Icons.Outlined.AccountBalance
  AppSection.LEDGER -> Icons.AutoMirrored.Rounded.ReceiptLong to Icons.AutoMirrored.Outlined.ReceiptLong
  AppSection.PROFILE -> Icons.Rounded.Person to Icons.Outlined.Person
}
