package com.example.ui.state

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.OistarsRepository
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.SpatialModePreference
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.VerificationStatus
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
) : ViewModel() {

  private val _selectedSection = MutableStateFlow(AppSection.SPATIAL_VAULT)
  val selectedSection: StateFlow<AppSection> = _selectedSection.asStateFlow()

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

  val payoutDestinationsState: StateFlow<UiState<List<PayoutDestination>>> =
    repository
      .observePayoutDestinations(currentUserId)
      .asUiState("Failed to observe payout destinations")

  val transactionsState: StateFlow<UiState<List<BankTransaction>>> =
    repository
      .observeTransactions(currentUserId)
      .asUiState("Failed to observe transaction history")

  init {
    viewModelScope.launch {
      repository.ensureUserProfileExists(
        displayName = initialDisplayName,
        email = initialEmail,
      )
      repository.ensureDefaultIngPayoutDestination()
    }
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
    )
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
    )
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
    )
  }

  val isBackendConfigured: Boolean get() = repository.isBackendConfigured()
  val isStripeRedirectAvailable: Boolean get() = repository.isStripeRedirectConfigured()
  val isCertificatePinningActive: Boolean get() = repository.isCertificatePinningActive()

  fun clearPendingStripeRedirect() {
    _pendingStripeRedirectUrl.value = null
  }

  fun openStripeBackedAccount(accountEmail: String? = null) {
    viewModelScope.launch {
      _isBusy.value = true
      val result = repository.requestStripeConnectRedirect(accountEmail)
      _isBusy.value = false
      result
        .onSuccess { response ->
          _pendingStripeRedirectUrl.value = response.redirectUrl
          val targetLabel = response.accountEmail ?: response.stripeAccountId
          _actionMessage.value = "Redirecting to Stripe Connect ($targetLabel)"
        }
        .onFailure { err ->
          _actionMessage.value = err.localizedMessage ?: "Unable to launch Stripe redirect"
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
      repository.reconcileTransaction(tx).map { Unit }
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

  fun deleteTransaction(transactionId: String) =
    runAction("Transaction removed from history") {
      repository.deleteTransaction(transactionId)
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
