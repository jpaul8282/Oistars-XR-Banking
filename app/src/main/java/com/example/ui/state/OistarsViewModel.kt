package com.example.ui.state

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.OistarsRepository
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.BeneficiaryRelationship
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduleAutomation
import com.example.data.model.ScheduleFrequency
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SpatialModePreference
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.VerificationStatus
import com.example.data.network.FxRatesClient
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.IngAccount
import com.example.data.network.IngBackendSpecStatus
import com.example.data.network.IngBalance
import com.example.data.network.IngCardTransaction
import com.example.data.network.IngOAuthAuthorizeResponse
import com.example.data.network.IngOAuthStatus
import com.example.data.network.IngOpenBankingResponseMeta
import com.example.data.network.IngReconciliationSummary
import com.example.data.network.IngStatementFormat
import com.example.data.network.IngStatementMessagesResponse
import com.example.data.network.IngTransaction
import com.example.data.network.IngTransactionV2
import com.example.data.network.StripeAnalyticsResponse
import com.example.data.network.StripeWebhookEventItem
import com.example.ui.screens.PayoutWorkspaceTab
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}

data class IngReportingUiState(
  val isProxyConfigured: Boolean = false,
  val isLoading: Boolean = false,
  val isReconciling: Boolean = false,
  val errorMessage: String? = null,
  val specStatus: IngBackendSpecStatus = IngBackendSpecStatus(),
  val oauthStatus: IngOAuthStatus = IngOAuthStatus(),
  val pendingOAuthAuthorize: IngOAuthAuthorizeResponse? = null,
  val lastReconciliation: IngReconciliationSummary? = null,
  val accounts: List<IngAccount> = emptyList(),
  val selectedAccountId: String? = null,
  val balances: List<IngBalance> = emptyList(),
  val standardTransactions: List<IngTransaction> = emptyList(),
  val extendedTransactions: List<IngTransactionV2> = emptyList(),
  val cardTransactions: List<IngCardTransaction> = emptyList(),
  val lastStatement: IngStatementMessagesResponse? = null,
  val lastMeta: IngOpenBankingResponseMeta? = null,
)

data class FxRatesUiState(
  val baseCurrency: String = CurrencyCode.EUR.name,
  val snapshot: FxRatesSnapshot? = null,
  val history7d: com.example.data.network.FxHistoricalBundle? = null,
  val history30d: com.example.data.network.FxHistoricalBundle? = null,
  val isLoadingHistory: Boolean = false,
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

data class StripeAnalyticsUiState(
  val analytics: StripeAnalyticsResponse? = null,
  val webhookEvents: List<StripeWebhookEventItem> = emptyList(),
  val webhookConfigured: Boolean = false,
  val lastWebhookSyncIso: String? = null,
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

enum class AppSection(val label: String) {
  SPATIAL_VAULT("Spatial Vault"),
  PAYOUT_RAILS("Payouts"),
  LEDGER("History"),
  PROFILE("Account"),
}

class OistarsViewModel(
  private val repository: OistarsRepository,
  private val currentUserId: String,
  private val initialDisplayName: String,
  private val initialEmail: String?,
  private val fxRatesClient: FxRatesClient = FxRatesClient(),
) : ViewModel() {

  private val _selectedSection = MutableStateFlow(AppSection.SPATIAL_VAULT)
  val selectedSection: StateFlow<AppSection> = _selectedSection.asStateFlow()

  private val _selectedPayoutTab = MutableStateFlow(PayoutWorkspaceTab.RAILS)
  val selectedPayoutTab: StateFlow<PayoutWorkspaceTab> = _selectedPayoutTab.asStateFlow()

  private val _selectedBlockId = MutableStateFlow<String?>(null)
  val selectedBlockId: StateFlow<String?> = _selectedBlockId.asStateFlow()

  private val _actionMessage = MutableStateFlow<String?>(null)
  val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _pendingStripeRedirectUrl = MutableStateFlow<String?>(null)
  val pendingStripeRedirectUrl: StateFlow<String?> = _pendingStripeRedirectUrl.asStateFlow()

  val userProfileState: StateFlow<UiState<UserProfile?>> =
    repository
      .observeUserProfile(currentUserId)
      .asUiState("Failed to observe profile")

  val bankingBlocksState: StateFlow<UiState<List<BankingBlock>>> =
    repository
      .observeBankingBlocks(currentUserId)
      .asUiState("Failed to observe banking blocks")

  private val _ibanDetailsMap = MutableStateFlow<Map<String, IbanDetails>>(emptyMap())
  val ibanDetailsMap: StateFlow<Map<String, IbanDetails>> = _ibanDetailsMap.asStateFlow()

  val payoutDestinationsState: StateFlow<UiState<List<PayoutDestination>>> =
    repository
      .observePayoutDestinations(currentUserId)
      .asUiState("Failed to observe payout destinations")

  val transactionsState: StateFlow<UiState<List<BankTransaction>>> =
    repository
      .observeTransactions(currentUserId)
      .asUiState("Failed to observe transaction history")

  val scheduledTransfersState: StateFlow<UiState<List<ScheduledTransfer>>> =
    repository
      .observeScheduledTransfers(currentUserId)
      .asUiState("Failed to observe recurring schedules")

  val beneficiariesState: StateFlow<UiState<List<Beneficiary>>> =
    repository
      .observeBeneficiaries(currentUserId)
      .asUiState("Failed to observe saved beneficiaries")

  private val _ingReportingState = MutableStateFlow(
    IngReportingUiState(isProxyConfigured = repository.isIngProxyConfigured()),
  )
  val ingReportingState: StateFlow<IngReportingUiState> = _ingReportingState.asStateFlow()

  private val _fxRatesState = MutableStateFlow(FxRatesUiState())
  val fxRatesState: StateFlow<FxRatesUiState> = _fxRatesState.asStateFlow()

  private val _stripeAnalyticsState = MutableStateFlow(StripeAnalyticsUiState())
  val stripeAnalyticsState: StateFlow<StripeAnalyticsUiState> = _stripeAnalyticsState.asStateFlow()

  init {
    viewModelScope.launch {
      repository.ensureUserProfileExists(
        displayName = initialDisplayName,
        email = initialEmail,
      )
      repository.ensureDefaultIngPayoutDestination()
    }
    viewModelScope.launch {
      payoutDestinationsState.collect { state ->
        if (state is UiState.Success) {
          refreshIbanDetails(state.data.map { it.id })
        }
      }
    }
    if (repository.isBackendConfigured()) {
      refreshStripeAnalytics()
    }
  }

  fun refreshStripeAnalytics(limit: Int = 25) {
    if (!repository.isBackendConfigured()) {
      _stripeAnalyticsState.value = _stripeAnalyticsState.value.copy(
        isLoading = false,
        errorMessage = null,
      )
      return
    }
    if (_stripeAnalyticsState.value.isLoading) return
    _stripeAnalyticsState.value = _stripeAnalyticsState.value.copy(isLoading = true, errorMessage = null)
    viewModelScope.launch {
      val analyticsResult = repository.fetchStripeAnalytics(limit = limit)
      val webhookResult = repository.fetchWebhookEvents(limit = 30)
      val current = _stripeAnalyticsState.value
      val webhookResp = webhookResult.getOrNull()

      analyticsResult
        .onSuccess { response ->
          _stripeAnalyticsState.value = StripeAnalyticsUiState(
            analytics = response,
            webhookEvents = webhookResp?.events ?: current.webhookEvents,
            webhookConfigured = webhookResp?.webhookConfigured ?: current.webhookConfigured,
            lastWebhookSyncIso = webhookResp?.lastSyncedAtIso ?: current.lastWebhookSyncIso,
            isLoading = false,
            errorMessage = null,
          )
        }
        .onFailure { err ->
          _stripeAnalyticsState.value = current.copy(
            webhookEvents = webhookResp?.events ?: current.webhookEvents,
            webhookConfigured = webhookResp?.webhookConfigured ?: current.webhookConfigured,
            lastWebhookSyncIso = webhookResp?.lastSyncedAtIso ?: current.lastWebhookSyncIso,
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to load Stripe analytics.",
          )
        }
    }
  }

  private fun refreshIbanDetails(destinationIds: Collection<String>? = null) {
    val ids = destinationIds
      ?: (payoutDestinationsState.value as? UiState.Success)?.data?.map { it.id }
      ?: emptyList()
    _ibanDetailsMap.value = repository.loadIbanDetailsMap(currentUserId, ids)
  }

  private fun <T> Flow<T>.asUiState(fallbackError: String): StateFlow<UiState<T>> =
    map<T, UiState<T>> { UiState.Success(it) }
      .catch { error ->
        val firestoreError =
          generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, fallbackError, rootError)
        emit(UiState.Error(rootError.localizedMessage ?: fallbackError))
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = UiState.Loading,
      )

  fun selectSection(section: AppSection) {
    _selectedSection.value = section
  }

  fun selectPayoutTab(tab: PayoutWorkspaceTab) {
    _selectedPayoutTab.value = tab
  }

  fun openPayoutTab(tab: PayoutWorkspaceTab) {
    _selectedPayoutTab.value = tab
    _selectedSection.value = AppSection.PAYOUT_RAILS
  }

  fun selectBlock(blockId: String?) {
    _selectedBlockId.value = blockId
  }

  fun clearActionMessage() {
    _actionMessage.value = null
  }

  fun initializeStarterVault() = runAction("Starter XR banking blocks loaded") {
    repository.initializeStarterVault()
  }

  fun createBankingBlock(
    blockName: String,
    blockType: BlockType,
    initialBalanceCents: Long,
    allocatedLimitCents: Long,
    currency: CurrencyCode,
    accentColorKey: AccentColorKey,
    spatialOrder: Long,
    spatialDepthDp: Long,
    monthlySpendingCapCents: Long? = null,
    alertThresholdPercent: Long = 80L,
  ) = runAction("Banking block \"$blockName\" created") {
    repository.createBankingBlock(
      blockName = blockName,
      blockType = blockType,
      initialBalanceCents = initialBalanceCents,
      allocatedLimitCents = allocatedLimitCents,
      currency = currency,
      accentColorKey = accentColorKey,
      spatialOrder = spatialOrder,
      spatialDepthDp = spatialDepthDp,
      monthlySpendingCapCents = monthlySpendingCapCents,
      alertThresholdPercent = alertThresholdPercent,
    )
  }

  fun updateBankingBlock(
    blockId: String,
    blockName: String,
    blockType: BlockType,
    allocatedLimitCents: Long,
    currency: CurrencyCode,
    accentColorKey: AccentColorKey,
    spatialOrder: Long,
    spatialDepthDp: Long,
    status: BlockStatus,
    monthlySpendingCapCents: Long? = null,
    alertThresholdPercent: Long = 80L,
  ) = runAction("Updated \"$blockName\"") {
    repository.updateBankingBlock(
      blockId = blockId,
      blockName = blockName,
      blockType = blockType,
      allocatedLimitCents = allocatedLimitCents,
      currency = currency,
      accentColorKey = accentColorKey,
      spatialOrder = spatialOrder,
      spatialDepthDp = spatialDepthDp,
      status = status,
      monthlySpendingCapCents = monthlySpendingCapCents,
      alertThresholdPercent = alertThresholdPercent,
    )
  }

  fun deleteBankingBlock(blockId: String, name: String) = runAction("Removed \"$name\"") {
    if (_selectedBlockId.value == blockId) {
      _selectedBlockId.value = null
    }
    repository.deleteBankingBlock(blockId)
  }

  fun createPayoutDestination(
    label: String,
    institutionName: String,
    railType: PayoutRailType,
    accountLast4: String,
    routingHint: String?,
    currency: CurrencyCode,
    primaryDefault: Boolean,
    stripeExternalAccountId: String? = null,
    stripeBankToken: String? = null,
    iban: String? = null,
    bic: String? = null,
    accountHolderName: String? = null,
  ) = runAction("Added payout destination \"$label\"") {
    repository.createPayoutDestination(
      label = label,
      institutionName = institutionName,
      railType = railType,
      accountLast4 = accountLast4,
      routingHint = routingHint,
      currency = currency,
      primaryDefault = primaryDefault,
      stripeExternalAccountId = stripeExternalAccountId,
      stripeBankToken = stripeBankToken,
      iban = iban,
      bic = bic,
      accountHolderName = accountHolderName,
    ).also {
      if (it.isSuccess) refreshIbanDetails()
    }
  }

  fun updatePayoutDestination(
    destinationId: String,
    label: String,
    institutionName: String,
    railType: PayoutRailType,
    accountLast4: String,
    routingHint: String?,
    currency: CurrencyCode,
    verificationStatus: VerificationStatus,
    stripeExternalAccountId: String? = null,
    iban: String? = null,
    bic: String? = null,
    accountHolderName: String? = null,
  ) = runAction("Updated payout destination") {
    repository.updatePayoutDestination(
      destinationId = destinationId,
      label = label,
      institutionName = institutionName,
      railType = railType,
      accountLast4 = accountLast4,
      routingHint = routingHint,
      currency = currency,
      verificationStatus = verificationStatus,
      stripeExternalAccountId = stripeExternalAccountId,
      iban = iban,
      bic = bic,
      accountHolderName = accountHolderName,
    ).also {
      if (it.isSuccess) refreshIbanDetails()
    }
  }

  fun syncStripePayoutDestinations() {
    viewModelScope.launch {
      _isBusy.value = true
      val result = repository.syncStripePayoutDestinations()
      _isBusy.value = false
      result
        .onSuccess { sync ->
          _actionMessage.value = when {
            sync.syncedCount > 0 -> "Synced ${sync.syncedCount} Stripe payout destination(s)"
            !sync.connectedAccountConfigured ->
              "No Stripe connected account linked yet — tap Open Stripe Account or Link Stripe Account"
            else -> "Connected to Stripe, but no external bank accounts are attached yet"
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Failed to sync Stripe destinations"
        }
    }
  }

  fun setPrimaryPayoutDestination(destinationId: String, label: String) =
    runAction("\"$label\" set as primary payout destination") {
      repository.setPrimaryPayoutDestination(destinationId)
    }

  fun deletePayoutDestination(destinationId: String, label: String) =
    runAction("Removed \"$label\"") {
      repository.deletePayoutDestination(destinationId)
    }

  fun executeTransaction(
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock? = null,
    destination: PayoutDestination? = null,
    category: String,
    note: String?,
    status: TransactionStatus = TransactionStatus.COMPLETED,
    targetAmountCents: Long? = null,
  ) = runAction("${txType.label} recorded") {
    repository.executeFinancialTransaction(
      title = title,
      txType = txType,
      amountCents = amountCents,
      currency = currency,
      sourceBlock = sourceBlock,
      targetBlock = targetBlock,
      destination = destination,
      category = category,
      note = note,
      status = status,
      targetAmountCents = targetAmountCents,
    )
  }

  val isBackendConfigured: Boolean get() = repository.isBackendConfigured()
  val isStripeRedirectAvailable: Boolean get() = repository.isStripeRedirectConfigured()
  val isCertificatePinningActive: Boolean get() = repository.isCertificatePinningActive()

  fun clearPendingStripeRedirect() {
    _pendingStripeRedirectUrl.value = null
  }

  fun openStripeBackedAccount(
    accountEmail: String? = null,
    businessType: String? = null,
    companyName: String? = null,
    country: String? = null,
    accountHolderName: String? = null,
    defaultCurrency: String? = null,
    replaceExistingAccount: Boolean = false,
    removeOldDestinations: Boolean = true,
    deleteRemote: Boolean = false,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val result = repository.requestStripeConnectRedirect(
        accountEmail = accountEmail,
        businessType = businessType,
        companyName = companyName,
        country = country,
        accountHolderName = accountHolderName,
        defaultCurrency = defaultCurrency,
        replaceExistingAccount = replaceExistingAccount,
        removeOldDestinations = removeOldDestinations,
        deleteRemote = deleteRemote,
      )
      _isBusy.value = false
      result
        .onSuccess { response ->
          _pendingStripeRedirectUrl.value = response.redirectUrl
          val targetLabel = response.companyName ?: response.accountEmail ?: response.stripeAccountId
          _actionMessage.value = if (response.replacedAccountId != null) {
            "Replaced old Stripe account · Opening $targetLabel"
          } else {
            "Redirecting to Stripe Connect ($targetLabel)"
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Unable to launch Stripe redirect"
        }
    }
  }

  fun removeStripeAccountAndDestinations(
    removeDestinations: Boolean = true,
    deleteRemote: Boolean = false,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val result = repository.removeOldStripeAccount(
        removeDestinations = removeDestinations,
        deleteRemote = deleteRemote,
      )
      _isBusy.value = false
      result
        .onSuccess { removedCount ->
          _actionMessage.value = if (removedCount > 0) {
            "Old Stripe account removed ($removedCount linked destination(s) cleared)"
          } else {
            "Old Stripe account disconnected"
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Unable to remove old Stripe account"
        }
    }
  }

  fun settlePendingTransaction(
    transactionId: String,
    newStatus: TransactionStatus,
    remotePayoutId: String? = null,
  ) =
    runAction("Transaction marked ${newStatus.label.lowercase()}") {
      repository.settleOrCancelPendingTransaction(
        transactionId = transactionId,
        newStatus = newStatus,
        remotePayoutId = remotePayoutId,
      )
    }

  fun reconcilePendingTransaction(tx: BankTransaction) =
    runAction("Transaction status reconciled") {
      repository.reconcileTransaction(tx).map { _ -> }
    }

  fun syncRemoteBalance() =
    runAction("Synced balance from billing backend") {
      repository.syncRemoteBalance()
    }

  fun clearLocalCacheOnSignOut() {
    viewModelScope.launch {
      repository.clearLocalSensitiveCache(currentUserId)
    }
  }

  fun updateTransactionNote(transactionId: String, note: String) =
    runAction("Transaction note saved") {
      repository.updateTransactionNote(transactionId, note)
    }

  fun updateTransactionNoteAndVat(
    transactionId: String,
    note: String,
    vatCategoryOverride: String?,
  ) = runAction(
    if (vatCategoryOverride == null) "Saved note (VAT set to Auto)" else "Saved note & VAT override",
  ) {
    repository.updateTransactionNoteAndVat(
      transactionId = transactionId,
      note = note,
      vatCategoryOverride = vatCategoryOverride,
      updateVat = true,
    )
  }

  fun updateTransactionReconciliationLink(
    transactionId: String,
    ingTransactionId: String?,
  ) = runAction(
    if (ingTransactionId != null) "Confirmed ING reconciliation match" else "Unlinked ING match",
  ) {
    repository.updateTransactionReconciliationLink(
      transactionId = transactionId,
      ingTransactionId = ingTransactionId,
    )
  }

  fun updateTransactionReceiptAttachment(
    transactionId: String,
    receiptAttachmentId: String?,
    receiptFileName: String?,
  ) = runAction(
    if (receiptAttachmentId != null) "Receipt photo attached" else "Receipt photo removed",
  ) {
    repository.updateTransactionReceiptAttachment(
      transactionId = transactionId,
      receiptAttachmentId = receiptAttachmentId,
      receiptFileName = receiptFileName,
    )
  }

  fun deleteTransaction(transactionId: String) =
    runAction("Transaction removed from history") {
      repository.deleteTransaction(transactionId)
    }

  fun createScheduledTransfer(
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    frequency: ScheduleFrequency,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock? = null,
    destination: PayoutDestination? = null,
    beneficiaryName: String? = null,
    category: String = "Recurring",
    note: String? = null,
    firstRunEpochMs: Long,
    requiresApproval: Boolean = true,
    autoExecuteEnabled: Boolean = false,
  ) = runAction("Scheduled \"${title.trim()}\" (${frequency.label})") {
    repository.createScheduledTransfer(
      title = title,
      txType = txType,
      amountCents = amountCents,
      currency = currency,
      frequency = frequency,
      sourceBlock = sourceBlock,
      targetBlock = targetBlock,
      destination = destination,
      beneficiaryName = beneficiaryName,
      category = category,
      note = note,
      firstRunEpochMs = firstRunEpochMs,
      requiresApproval = requiresApproval,
      autoExecuteEnabled = autoExecuteEnabled,
    )
  }

  fun updateScheduledTransfer(
    scheduleId: String,
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    frequency: ScheduleFrequency,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock? = null,
    destination: PayoutDestination? = null,
    beneficiaryName: String? = null,
    category: String = "Recurring",
    note: String? = null,
    nextRunEpochMs: Long,
    status: ScheduleStatus,
    requiresApproval: Boolean,
    autoExecuteEnabled: Boolean,
  ) = runAction("Updated schedule \"${title.trim()}\"") {
    repository.updateScheduledTransfer(
      scheduleId = scheduleId,
      title = title,
      txType = txType,
      amountCents = amountCents,
      currency = currency,
      frequency = frequency,
      sourceBlock = sourceBlock,
      targetBlock = targetBlock,
      destination = destination,
      beneficiaryName = beneficiaryName,
      category = category,
      note = note,
      nextRunEpochMs = nextRunEpochMs,
      status = status,
      requiresApproval = requiresApproval,
      autoExecuteEnabled = autoExecuteEnabled,
    )
  }

  fun skipNextScheduledOccurrence(schedule: ScheduledTransfer) {
    viewModelScope.launch {
      _isBusy.value = true
      repository.skipNextScheduledOccurrence(schedule)
        .onSuccess {
          _actionMessage.value = "Skipped next run for \"${schedule.title}\""
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Could not skip scheduled transfer"
        }
      _isBusy.value = false
    }
  }

  fun importSingleIngTransaction(ingTx: IngTransaction, fallbackCurrency: CurrencyCode) {
    val accountId = _ingReportingState.value.selectedAccountId ?: return
    val mapped = ingTx.toBankTransaction(accountId, fallbackCurrency)
    viewModelScope.launch {
      _isBusy.value = true
      repository.importIngTransactionsToLedger(listOf(mapped))
        .onSuccess { count ->
          _actionMessage.value = if (count > 0) {
            "Imported \"${mapped.title}\" into vault ledger"
          } else {
            "Transaction is already present in vault ledger"
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Could not import ING transaction"
        }
      _isBusy.value = false
    }
  }

  private val autoExecutedAttemptKeys = mutableSetOf<String>()

  fun runDueAutoSchedulesIfNeeded(
    schedules: List<ScheduledTransfer>,
    blocks: List<BankingBlock>,
    destinations: List<PayoutDestination>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ) {
    val due = ScheduleAutomation.findDueAutoExecutableSchedules(schedules, nowEpochMs)
      .filter { sched -> "${sched.id}@${sched.nextRunEpochMs}" !in autoExecutedAttemptKeys }
    if (due.isEmpty()) return
    due.forEach { autoExecutedAttemptKeys += "${it.id}@${it.nextRunEpochMs}" }
    viewModelScope.launch {
      var completedCount = 0
      var queuedCount = 0
      due.forEach { sched ->
        repository.runScheduledTransferNow(sched, blocks, destinations, nowEpochMs)
          .onSuccess { status ->
            if (status == TransactionStatus.PENDING) queuedCount++ else completedCount++
          }
          .onFailure { err ->
            Log.w(TAG, "Auto-execute schedule ${sched.id} failed", err)
          }
      }
      if (completedCount > 0 || queuedCount > 0) {
        _actionMessage.value = buildString {
          append("Auto-processed due schedules: ")
          val parts = buildList {
            if (completedCount > 0) add("$completedCount executed")
            if (queuedCount > 0) add("$queuedCount queued for approval")
          }
          append(parts.joinToString(", "))
        }
      }
    }
  }

  fun toggleScheduledTransferStatus(schedule: ScheduledTransfer) {
    val next = if (schedule.statusEnum == ScheduleStatus.ACTIVE) {
      ScheduleStatus.PAUSED
    } else {
      ScheduleStatus.ACTIVE
    }
    runAction("Schedule \"${schedule.title}\" ${next.label.lowercase()}") {
      repository.toggleScheduledTransferStatus(schedule.id, next)
    }
  }

  fun deleteScheduledTransfer(schedule: ScheduledTransfer) =
    runAction("Removed schedule \"${schedule.title}\"") {
      repository.deleteScheduledTransfer(schedule.id)
    }

  fun runScheduledTransferNow(
    schedule: ScheduledTransfer,
    blocks: List<BankingBlock>,
    destinations: List<PayoutDestination>,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.runScheduledTransferNow(schedule, blocks, destinations)
      _isBusy.value = false
      res
        .onSuccess { status ->
          _actionMessage.value = if (status == TransactionStatus.PENDING) {
            "\"${schedule.title}\" sent to Payout Approval Queue"
          } else {
            "Executed scheduled ${schedule.txTypeEnum.label.lowercase()}: \"${schedule.title}\""
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Could not execute scheduled transfer"
        }
    }
  }

  fun createBeneficiary(
    name: String,
    relationship: BeneficiaryRelationship,
    bankName: String,
    railType: PayoutRailType,
    accountLast4: String,
    routingHint: String?,
    currency: CurrencyCode,
    destinationId: String? = null,
    defaultAmountCents: Long? = null,
    trusted: Boolean = false,
    notes: String? = null,
    iban: String? = null,
    bic: String? = null,
  ) = runAction("Saved beneficiary \"${name.trim()}\"") {
    repository.createBeneficiary(
      name = name,
      relationship = relationship,
      bankName = bankName,
      railType = railType,
      accountLast4 = accountLast4,
      routingHint = routingHint,
      currency = currency,
      destinationId = destinationId,
      defaultAmountCents = defaultAmountCents,
      trusted = trusted,
      notes = notes,
      iban = iban,
      bic = bic,
    )
  }

  fun toggleBeneficiaryTrusted(beneficiary: Beneficiary) =
    runAction(
      if (!beneficiary.trusted) {
        "\"${beneficiary.name}\" marked trusted"
      } else {
        "\"${beneficiary.name}\" unmarked trusted"
      },
    ) {
      repository.toggleBeneficiaryTrusted(beneficiary.id, !beneficiary.trusted)
    }

  fun deleteBeneficiary(beneficiary: Beneficiary) =
    runAction("Removed beneficiary \"${beneficiary.name}\"") {
      repository.deleteBeneficiary(beneficiary.id)
    }

  fun batchApprovePayouts(transactions: List<BankTransaction>) {
    if (transactions.isEmpty()) return
    viewModelScope.launch {
      _isBusy.value = true
      var approvedCount = 0
      var firstError: String? = null
      for (tx in transactions) {
        val result = repository.settleOrCancelPendingTransaction(
          transactionId = tx.id,
          newStatus = TransactionStatus.COMPLETED,
          remotePayoutId = tx.remotePayoutId,
        )
        if (result.isSuccess) {
          approvedCount++
        } else if (firstError == null) {
          firstError = result.exceptionOrNull()?.localizedMessage
        }
      }
      _isBusy.value = false
      _actionMessage.value = when {
        firstError == null -> "Approved $approvedCount payout(s)"
        approvedCount > 0 -> "Approved $approvedCount payout(s); error: $firstError"
        else -> firstError
      }
    }
  }

  fun saveUserProfile(
    displayName: String,
    email: String?,
    businessEntity: String?,
    preferredCurrency: CurrencyCode,
    spatialModeDefault: SpatialModePreference,
    spatialGridEnabled: Boolean,
    biometricGateEnabled: Boolean,
    payoutAlertsEnabled: Boolean,
    autoApproveSmallPayouts: Boolean,
    dailyPayoutLimitCents: Long,
  ) = runAction("Account settings saved") {
    repository.saveUserProfile(
      displayName = displayName,
      email = email,
      businessEntity = businessEntity,
      preferredCurrency = preferredCurrency,
      spatialModeDefault = spatialModeDefault,
      spatialGridEnabled = spatialGridEnabled,
      biometricGateEnabled = biometricGateEnabled,
      payoutAlertsEnabled = payoutAlertsEnabled,
      autoApproveSmallPayouts = autoApproveSmallPayouts,
      dailyPayoutLimitCents = dailyPayoutLimitCents,
    )
  }

  // --- ING Real-time Account Reporting API v8.1.1 ---

  fun selectIngAccount(accountId: String) {
    _ingReportingState.value = _ingReportingState.value.copy(
      selectedAccountId = accountId,
      balances = emptyList(),
      standardTransactions = emptyList(),
      extendedTransactions = emptyList(),
      cardTransactions = emptyList(),
      lastStatement = null,
      errorMessage = null,
    )
  }

  fun syncIngSpecAndAccounts() {
    if (!_ingReportingState.value.isProxyConfigured) {
      _ingReportingState.value = _ingReportingState.value.copy(
        errorMessage = "Configure OISTARS_BACKEND_URL and server ING credentials to connect live accounts.",
      )
      return
    }
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      val specResult = repository.fetchIngSpecStatus()
      val updatedSpec = specResult.getOrNull() ?: _ingReportingState.value.specStatus
      val oauthResult = repository.fetchIngOAuthStatus()
      val updatedOAuth = oauthResult.getOrNull() ?: _ingReportingState.value.oauthStatus
      val accountsResult = repository.listIngAccounts()
      accountsResult
        .onSuccess { resp ->
          val nextSelected = _ingReportingState.value.selectedAccountId
            ?.takeIf { id -> resp.accounts.any { it.resourceId == id } }
            ?: resp.accounts.firstOrNull()?.resourceId
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            specStatus = updatedSpec,
            oauthStatus = updatedOAuth,
            accounts = resp.accounts,
            selectedAccountId = nextSelected,
            lastMeta = resp.meta,
          )
          _actionMessage.value = "Loaded ${resp.accounts.size} ING account(s)"
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            specStatus = updatedSpec,
            oauthStatus = updatedOAuth,
            errorMessage = err.localizedMessage ?: "Failed to load ING accounts",
          )
        }
    }
  }

  fun startIngOAuthConnect(redirectUri: String? = null) {
    if (!_ingReportingState.value.isProxyConfigured) {
      _ingReportingState.value = _ingReportingState.value.copy(
        errorMessage = "Set OISTARS_BACKEND_URL and server ING OAuth2 secrets before connecting.",
      )
      return
    }
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.startIngOAuthAuthorize(redirectUri = redirectUri)
        .onSuccess { auth ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            pendingOAuthAuthorize = auth,
          )
          _actionMessage.value = "ING authorization URL ready — complete consent and paste callback code"
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Unable to start ING OAuth2 authorization",
          )
        }
    }
  }

  fun completeIngOAuthExchange(code: String, state: String, redirectUri: String? = null) {
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.exchangeIngOAuthCode(code = code, state = state, redirectUri = redirectUri)
        .onSuccess { status ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            oauthStatus = status,
            pendingOAuthAuthorize = null,
          )
          _actionMessage.value = "ING OAuth2 connected securely"
          syncIngSpecAndAccounts()
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to exchange ING authorization code",
          )
        }
    }
  }

  fun refreshIngOAuthToken() {
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.refreshIngOAuthToken()
        .onSuccess { status ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            oauthStatus = status,
          )
          _actionMessage.value = "ING OAuth2 token refreshed"
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to refresh ING token",
          )
        }
    }
  }

  fun disconnectIngOAuth() {
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.disconnectIngOAuth()
        .onSuccess { status ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            oauthStatus = status,
            pendingOAuthAuthorize = null,
            lastReconciliation = null,
          )
          _actionMessage.value = "ING OAuth2 disconnected"
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to disconnect ING OAuth2",
          )
        }
    }
  }

  fun clearPendingIngOAuth() {
    _ingReportingState.value = _ingReportingState.value.copy(pendingOAuthAuthorize = null)
  }

  fun reconcileIngAccount(
    ledgerTransactions: List<BankTransaction> = emptyList(),
    accountId: String? = _ingReportingState.value.selectedAccountId,
  ) {
    val targetId = accountId ?: return
    val currency = _ingReportingState.value.accounts.firstOrNull { it.resourceId == targetId }?.currency
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isReconciling = true, errorMessage = null)
      repository.reconcileIngAccount(
        accountId = targetId,
        currency = currency,
        ledgerTransactions = ledgerTransactions,
      )
        .onSuccess { summary ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isReconciling = false,
            lastReconciliation = summary,
          )
          _actionMessage.value = if (summary.discrepancyCents == 0L) {
            "Reconciled: ${summary.matchedCount} matched, balanced"
          } else {
            "Reconciled: ${summary.matchedCount} matched, ${summary.unmatchedIngCount} unmatched ING"
          }
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isReconciling = false,
            errorMessage = err.localizedMessage ?: "ING reconciliation failed",
          )
        }
    }
  }

  fun loadIngBalancesAndTransactions(
    accountId: String? = _ingReportingState.value.selectedAccountId,
    ledgerTransactions: List<BankTransaction> = emptyList(),
  ) {
    val targetId = accountId ?: return
    val currency = _ingReportingState.value.accounts.firstOrNull { it.resourceId == targetId }?.currency
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(
        isLoading = true,
        errorMessage = null,
        selectedAccountId = targetId,
      )
      val balResult = repository.fetchIngBalances(targetId, currency)
      val stdResult = repository.fetchIngTransactionsStandard(targetId, currency = currency)
      val extResult = repository.fetchIngTransactionsExtended(targetId, currency = currency)
      val firstError = balResult.exceptionOrNull() ?: stdResult.exceptionOrNull() ?: extResult.exceptionOrNull()
      _ingReportingState.value = _ingReportingState.value.copy(
        isLoading = false,
        balances = balResult.getOrNull()?.balances ?: _ingReportingState.value.balances,
        standardTransactions = stdResult.getOrNull()?.let { it.booked + it.pending + it.info }
          ?: _ingReportingState.value.standardTransactions,
        extendedTransactions = extResult.getOrNull()?.let { it.booked + it.pending + it.info }
          ?: _ingReportingState.value.extendedTransactions,
        lastMeta = extResult.getOrNull()?.meta ?: stdResult.getOrNull()?.meta ?: balResult.getOrNull()?.meta,
        errorMessage = firstError?.localizedMessage,
      )
      if (firstError == null && ledgerTransactions.isNotEmpty()) {
        reconcileIngAccount(ledgerTransactions = ledgerTransactions, accountId = targetId)
      }
    }
  }

  fun loadIngCardTransactions(accountId: String? = _ingReportingState.value.selectedAccountId) {
    val targetId = accountId ?: return
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.fetchIngCardTransactions(targetId)
        .onSuccess { resp ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            cardTransactions = resp.booked + resp.pending,
            lastMeta = resp.meta,
          )
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to load ING card transactions",
          )
        }
    }
  }

  fun loadIngStatement(
    format: IngStatementFormat,
    bookDate: String,
    accountId: String? = _ingReportingState.value.selectedAccountId,
  ) {
    val targetId = accountId ?: return
    viewModelScope.launch {
      _ingReportingState.value = _ingReportingState.value.copy(isLoading = true, errorMessage = null)
      repository.fetchIngStatementMessages(targetId, format, bookDate)
        .onSuccess { resp ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            lastStatement = resp,
            lastMeta = resp.meta,
          )
          _actionMessage.value = if (resp.noContent) {
            "No ${format.label} messages for $bookDate"
          } else {
            "Loaded ${format.label} for $bookDate"
          }
        }
        .onFailure { err ->
          _ingReportingState.value = _ingReportingState.value.copy(
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Failed to fetch statement messages",
          )
        }
    }
  }

  fun importIngTransactions(fallbackCurrency: CurrencyCode) {
    val state = _ingReportingState.value
    val accountId = state.selectedAccountId ?: return
    val mapped = if (state.extendedTransactions.isNotEmpty()) {
      state.extendedTransactions.map { it.toBankTransaction(accountId, fallbackCurrency) }
    } else {
      state.standardTransactions.map { it.toBankTransaction(accountId, fallbackCurrency) }
    }
    if (mapped.isEmpty()) {
      _actionMessage.value = "No ING transactions loaded to import"
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      repository.importIngTransactionsToLedger(mapped)
        .onSuccess { count ->
          _actionMessage.value = if (count > 0) {
            "Imported $count ING transaction(s) into ledger"
          } else {
            "All loaded ING transactions are already in your ledger"
          }
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Could not import ING transactions"
        }
      _isBusy.value = false
    }
  }

  fun refreshFxRates(
    baseCurrency: CurrencyCode = (userProfileState.value as? UiState.Success)?.data?.currencyEnum ?: CurrencyCode.EUR,
    extraCurrencies: Collection<String> = emptyList(),
  ) {
    if (_fxRatesState.value.isLoading) return
    val baseCode = baseCurrency.name
    val targets = (FxRatesClient.DEFAULT_TARGET_CURRENCIES + extraCurrencies)
      .map { it.trim().uppercase(java.util.Locale.US) }
      .filter { it.length == 3 && it != baseCode }
      .distinct()
    viewModelScope.launch {
      _fxRatesState.value = _fxRatesState.value.copy(
        baseCurrency = baseCode,
        isLoading = true,
        isLoadingHistory = true,
        errorMessage = null,
      )
      fxRatesClient.fetchLatestRates(baseCurrency = baseCode, targetCurrencies = targets)
        .onSuccess { snapshot ->
          _fxRatesState.value = _fxRatesState.value.copy(
            baseCurrency = baseCode,
            snapshot = snapshot,
            isLoading = false,
            errorMessage = null,
          )
        }
        .onFailure { err ->
          _fxRatesState.value = _fxRatesState.value.copy(
            baseCurrency = baseCode,
            isLoading = false,
            errorMessage = err.localizedMessage ?: "Live FX rates unavailable",
          )
        }

      // Fetch 7d and 30d ECB historical time-series for sparklines
      val h7 = fxRatesClient.fetchHistoricalRates(
        baseCurrency = baseCode,
        days = 7,
        targetCurrencies = targets,
      ).getOrNull()
      val h30 = fxRatesClient.fetchHistoricalRates(
        baseCurrency = baseCode,
        days = 30,
        targetCurrencies = targets,
      ).getOrNull()
      _fxRatesState.value = _fxRatesState.value.copy(
        history7d = h7 ?: _fxRatesState.value.history7d,
        history30d = h30 ?: _fxRatesState.value.history30d,
        isLoadingHistory = false,
      )
    }
  }

  private fun runAction(
    successMessage: String,
    block: suspend () -> Result<Unit>,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val result = block()
      _isBusy.value = false
      result
        .onSuccess { _actionMessage.value = successMessage }
        .onFailure { error ->
          _actionMessage.value = error.localizedMessage ?: "Operation could not be completed"
        }
    }
  }

  private companion object {
    const val TAG = "OistarsVM"
    const val STOP_TIMEOUT_MILLIS = 5000L
  }
}
