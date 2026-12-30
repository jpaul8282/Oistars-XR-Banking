package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.local.CachedBalanceSnapshotEntity
import com.example.data.local.CachedPayoutAuditEntity
import com.example.data.local.IbanVaultStore
import com.example.data.local.KeystoreCryptoManager
import com.example.data.local.LocalCacheDao
import com.example.data.local.OistarsLocalDatabase
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.BeneficiaryRelationship
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduleAutomation
import com.example.data.model.ScheduleFrequency
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.SpatialModePreference
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.VerificationStatus
import com.example.data.model.generateReferenceCode
import com.example.data.network.BillingBackendClient
import com.example.data.network.IngAccountsResponse
import com.example.data.network.IngBackendSpecStatus
import com.example.data.network.IngBalancesResponse
import com.example.data.network.IngCardTransactionsResponse
import com.example.data.network.IngLedgerEntryPayload
import com.example.data.network.IngOAuthAuthorizeResponse
import com.example.data.network.IngOAuthStatus
import com.example.data.network.IngOpenBankingClient
import com.example.data.network.IngReconciliationSummary
import com.example.data.network.IngStatementFormat
import com.example.data.network.IngStatementMessagesResponse
import com.example.data.network.IngTransactionsResponse
import com.example.data.network.IngTransactionsResponseV2
import com.example.data.network.StripeAnalyticsResponse
import com.example.data.network.StripeRedirectResponse
import com.example.data.network.StripeWebhookEventsResponse
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

data class StripeSyncResult(
  val syncedCount: Int,
  val connectedAccountConfigured: Boolean,
)

class OistarsRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth,
  private val billingClient: BillingBackendClient? = null,
  private val ingClient: IngOpenBankingClient? = null,
  private val localCacheDao: LocalCacheDao? = null,
  private val cryptoManager: KeystoreCryptoManager? = null,
  private val appContext: Context? = null,
) {
  constructor(
    context: Context,
  ) : this(
    db = FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id),
    ),
    auth = Firebase.auth,
    billingClient = BillingBackendClient(),
    ingClient = IngOpenBankingClient(),
    localCacheDao = OistarsLocalDatabase.getInstance(context.applicationContext).localCacheDao(),
    cryptoManager = KeystoreCryptoManager(),
    appContext = context.applicationContext,
  )

  fun isBackendConfigured(): Boolean = billingClient?.isConfigured() == true

  fun isIngProxyConfigured(): Boolean = ingClient?.isBackendProxyConfigured() == true

  fun isStripeRedirectConfigured(): Boolean = billingClient?.isStripeRedirectAvailable() == true

  fun isCertificatePinningActive(): Boolean = billingClient?.isCertificatePinningActive() == true

  suspend fun clearLocalSensitiveCache(userId: String) {
    localCacheDao?.clearPayoutAuditsForUser(userId)
    localCacheDao?.clearBalanceSnapshotsForUser(userId)
    appContext?.let { IbanVaultStore.clearForUser(it, userId) }
  }

  fun loadIbanDetailsMap(userId: String, destinationIds: Collection<String>): Map<String, IbanDetails> {
    val ctx = appContext ?: return emptyMap()
    val crypto = cryptoManager
    return if (crypto != null) {
      IbanVaultStore.loadAllForUser(ctx, userId, destinationIds, crypto)
    } else {
      IbanVaultStore.loadAllForUser(ctx, userId, destinationIds)
    }
  }

  private fun requireUserId(): String =
    auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

  private fun <T> Flow<T>.withFirestoreErrorLogging(
    uid: String,
    operationType: OperationType,
    path: String,
  ): Flow<T> = catch { error ->
    val firestoreError =
      generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    if (firestoreError == null && error is CancellationException) throw error
    val exceptionToLog = firestoreError ?: (error as? Exception)
    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
      handleFirestoreError(exceptionToLog, operationType, path)
    }
    throw error
  }

  fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid"
    emitAll(
      db.collection("users")
        .document(uid)
        .snapshots()
        .map { snapshot ->
          if (snapshot.exists()) {
            snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          } else {
            null
          }
        }
        .withFirestoreErrorLogging(uid, OperationType.GET, path),
    )
  }

  fun observeBankingBlocks(userId: String): Flow<List<BankingBlock>> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid/banking_blocks"
    emitAll(
      db.collection("users")
        .document(uid)
        .collection("banking_blocks")
        .orderBy("spatialOrder", Query.Direction.ASCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(BankingBlock::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .withFirestoreErrorLogging(uid, OperationType.LIST, path),
    )
  }

  fun observePayoutDestinations(userId: String): Flow<List<PayoutDestination>> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid/payout_destinations"
    emitAll(
      db.collection("users")
        .document(uid)
        .collection("payout_destinations")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            PayoutDestination::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .withFirestoreErrorLogging(uid, OperationType.LIST, path),
    )
  }

  fun observeTransactions(userId: String): Flow<List<BankTransaction>> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid/transactions"
    emitAll(
      db.collection("users")
        .document(uid)
        .collection("transactions")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(BankTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .withFirestoreErrorLogging(uid, OperationType.LIST, path),
    )
  }

  suspend fun ensureUserProfileExists(
    displayName: String,
    email: String?,
  ): Result<Unit> {
    var docPath = "users/unauthenticated"
    return try {
      val uid = requireUserId()
      val docRef = db.collection("users").document(uid)
      docPath = docRef.path
      val existing = docRef.get().await()
      if (!existing.exists()) {
        val safeName = displayName.trim().ifBlank { "Oistars Member" }.take(60)
        val payload =
          mapOf(
            "userId" to uid,
            "displayName" to safeName,
            "email" to email?.trim()?.take(120)?.takeIf { it.isNotEmpty() },
            "businessEntity" to DEFAULT_STRIPE_COMPANY_NAME,
            "preferredCurrency" to CurrencyCode.USD.name,
            "spatialModeDefault" to SpatialModePreference.FULL_SPACE.name,
            "spatialGridEnabled" to true,
            "biometricGateEnabled" to true,
            "payoutAlertsEnabled" to true,
            "autoApproveSmallPayouts" to false,
            "dailyPayoutLimitCents" to 2_500_000L,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ).filterValues { it != null }
        docRef.set(payload).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun saveUserProfile(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated"
    return try {
      val uid = requireUserId()
      val cleanName = displayName.trim().take(60)
      require(cleanName.isNotEmpty()) { "Display name cannot be empty." }
      require(dailyPayoutLimitCents in 1_000L..10_000_000_00L) {
        "Daily payout limit must be between $10 and $100,000,000."
      }
      val docRef = db.collection("users").document(uid)
      docPath = docRef.path
      val existing = docRef.get().await()
      val cleanEntity = businessEntity?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
      val cleanEmail = email?.trim()?.take(120)?.takeIf { it.isNotEmpty() }

      if (!existing.exists()) {
        val createPayload =
          mapOf(
            "userId" to uid,
            "displayName" to cleanName,
            "email" to cleanEmail,
            "businessEntity" to cleanEntity,
            "preferredCurrency" to preferredCurrency.name,
            "spatialModeDefault" to spatialModeDefault.name,
            "spatialGridEnabled" to spatialGridEnabled,
            "biometricGateEnabled" to biometricGateEnabled,
            "payoutAlertsEnabled" to payoutAlertsEnabled,
            "autoApproveSmallPayouts" to autoApproveSmallPayouts,
            "dailyPayoutLimitCents" to dailyPayoutLimitCents,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ).filterValues { it != null }
        docRef.set(createPayload).await()
      } else {
        val updatePayload =
          mutableMapOf<String, Any>(
            "displayName" to cleanName,
            "preferredCurrency" to preferredCurrency.name,
            "spatialModeDefault" to spatialModeDefault.name,
            "spatialGridEnabled" to spatialGridEnabled,
            "biometricGateEnabled" to biometricGateEnabled,
            "payoutAlertsEnabled" to payoutAlertsEnabled,
            "autoApproveSmallPayouts" to autoApproveSmallPayouts,
            "dailyPayoutLimitCents" to dailyPayoutLimitCents,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        if (cleanEmail != null) updatePayload["email"] = cleanEmail
        if (cleanEntity != null) updatePayload["businessEntity"] = cleanEntity
        docRef.update(updatePayload).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updateScheduledTransfer(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/scheduled_transfers/$scheduleId"
    return try {
      val uid = requireUserId()
      require(scheduleId.isNotBlank()) { "Schedule ID is required." }
      val cleanTitle = title.trim().take(80)
      val cleanCategory = category.trim().ifBlank { "Recurring" }.take(40)
      val cleanNote = note?.trim()?.take(200)?.takeIf { it.isNotEmpty() }
      val cleanBeneficiary = beneficiaryName?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
      require(cleanTitle.isNotEmpty()) { "Schedule title is required." }
      require(amountCents in 1L..100_000_000_00L) { "Amount must be greater than zero." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanTitle) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanNote) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanBeneficiary),
      ) {
        "Sensitive PAN, CVC, IBAN, or secret keys cannot be stored in schedules."
      }
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document(scheduleId)
      docPath = docRef.path
      val updates = mapOf<String, Any?>(
        "title" to cleanTitle,
        "txType" to txType.name,
        "amountCents" to amountCents,
        "currency" to currency.name,
        "frequency" to frequency.name,
        "sourceBlockId" to sourceBlock?.id?.takeIf { it.isNotBlank() },
        "sourceBlockName" to sourceBlock?.blockName?.take(60)?.takeIf { it.isNotBlank() },
        "targetBlockId" to targetBlock?.id?.takeIf { it.isNotBlank() },
        "targetBlockName" to targetBlock?.blockName?.take(60)?.takeIf { it.isNotBlank() },
        "destinationId" to destination?.id?.takeIf { it.isNotBlank() },
        "destinationLabel" to destination?.label?.take(60)?.takeIf { it.isNotBlank() },
        "beneficiaryName" to cleanBeneficiary,
        "category" to cleanCategory,
        "note" to cleanNote,
        "nextRunEpochMs" to nextRunEpochMs.coerceAtLeast(1_000_000_000_000L),
        "status" to status.name,
        "requiresApproval" to requiresApproval,
        "autoExecuteEnabled" to autoExecuteEnabled,
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      docRef.update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun skipNextScheduledOccurrence(
    schedule: ScheduledTransfer,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Long> {
    var docPath = "users/unauthenticated/scheduled_transfers/${schedule.id}"
    return try {
      val uid = requireUserId()
      require(schedule.id.isNotBlank()) { "Schedule ID is required." }
      val nextRun = ScheduleAutomation.computeNextRunAfterSkip(schedule, nowEpochMs)
      val nextSkipped = (schedule.skippedCount + 1L).coerceAtMost(100_000L)
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document(schedule.id)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "nextRunEpochMs" to nextRun,
          "skippedCount" to nextSkipped,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(nextRun)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updateTransactionReconciliationLink(
    transactionId: String,
    ingTransactionId: String?,
    reconciledAtEpochMs: Long? = if (ingTransactionId != null) System.currentTimeMillis() else null,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      val cleanIngId = ingTransactionId?.trim()?.take(128)?.takeIf { it.isNotEmpty() }
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "reconciledIngTxId" to cleanIngId,
          "reconciledAtEpochMs" to if (cleanIngId != null) reconciledAtEpochMs else null,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updateTransactionReceiptAttachment(
    transactionId: String,
    receiptAttachmentId: String?,
    receiptFileName: String?,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      val cleanId = receiptAttachmentId?.trim()?.take(128)?.takeIf { it.isNotEmpty() }
      val cleanName = receiptFileName?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "receiptAttachmentId" to cleanId,
          "receiptFileName" to if (cleanId != null) cleanName else null,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun createBankingBlock(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks"
    return try {
      val uid = requireUserId()
      val cleanName = blockName.trim().take(60)
      require(cleanName.isNotEmpty()) { "Block name is required." }
      require(initialBalanceCents in 0L..100_000_000_00L) { "Initial balance out of range." }
      require(allocatedLimitCents in 0L..100_000_000_00L) { "Allocated limit out of range." }
      val safeCap = monthlySpendingCapCents?.takeIf { it > 0L }?.coerceAtMost(100_000_000_00L)
      val safeThreshold = alertThresholdPercent.coerceIn(50L, 100L)
      val safeOrder = spatialOrder.coerceIn(0L, 1000L)
      val safeDepth = spatialDepthDp.coerceIn(0L, 400L)

      val docRef = db.collection("users").document(uid).collection("banking_blocks").document()
      docPath = docRef.path
      val payload =
        mutableMapOf<String, Any?>(
          "blockName" to cleanName,
          "blockType" to blockType.name,
          "balanceCents" to initialBalanceCents,
          "allocatedLimitCents" to allocatedLimitCents,
          "currency" to currency.name,
          "accentColorKey" to accentColorKey.name,
          "spatialOrder" to safeOrder,
          "spatialDepthDp" to safeDepth,
          "status" to BlockStatus.ACTIVE.name,
          "alertThresholdPercent" to safeThreshold,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      if (safeCap != null) {
        payload["monthlySpendingCapCents"] = safeCap
      }
      docRef.set(payload.filterValues { it != null }).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updateBankingBlock(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks/$blockId"
    return try {
      val uid = requireUserId()
      require(blockId.isNotBlank()) { "Block ID is required." }
      val cleanName = blockName.trim().take(60)
      require(cleanName.isNotEmpty()) { "Block name is required." }
      require(allocatedLimitCents in 0L..100_000_000_00L) { "Allocated limit out of range." }
      val safeCap = monthlySpendingCapCents?.takeIf { it > 0L }?.coerceAtMost(100_000_000_00L)
      val safeThreshold = alertThresholdPercent.coerceIn(50L, 100L)

      val docRef = db.collection("users").document(uid).collection("banking_blocks").document(blockId)
      docPath = docRef.path
      docRef.update(
        mapOf<String, Any?>(
          "blockName" to cleanName,
          "blockType" to blockType.name,
          "allocatedLimitCents" to allocatedLimitCents,
          "currency" to currency.name,
          "accentColorKey" to accentColorKey.name,
          "spatialOrder" to spatialOrder.coerceIn(0L, 1000L),
          "spatialDepthDp" to spatialDepthDp.coerceIn(0L, 400L),
          "status" to status.name,
          "monthlySpendingCapCents" to safeCap,
          "alertThresholdPercent" to safeThreshold,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteBankingBlock(blockId: String): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks/$blockId"
    return try {
      val uid = requireUserId()
      require(blockId.isNotBlank()) { "Block ID is required." }
      val docRef = db.collection("users").document(uid).collection("banking_blocks").document(blockId)
      docPath = docRef.path
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  suspend fun createPayoutDestination(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations"
    return try {
      val uid = requireUserId()
      var cleanLabel = label.trim().take(60)
      var cleanInstitution = institutionName.trim().take(60)
      val cleanIban = iban?.let(IbanValidator::normalizeIban)?.takeIf { it.isNotEmpty() }
      val cleanBic = bic?.let(IbanValidator::normalizeBic)?.takeIf { it.isNotEmpty() }
      if (cleanIban != null) {
        require(IbanValidator.isValidIban(cleanIban)) {
          "Enter a valid IBAN (e.g., NL43INGB0006372146)."
        }
      }
      if (cleanBic != null) {
        require(IbanValidator.isValidBic(cleanBic)) {
          "BIC/SWIFT must be 8 to 11 alphanumeric characters."
        }
      }
      var cleanLast4 = cleanIban?.takeLast(4)
        ?: accountLast4.trim().filter { it.isLetterOrDigit() }.takeLast(4)
      var cleanHint = if (cleanIban != null) {
        IbanValidator.buildMaskedRoutingHint(cleanIban, cleanBic)
      } else {
        routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
      }
      var resolvedCurrency = currency
      var resolvedStripeExtId = stripeExternalAccountId?.trim()?.takeIf { it.isNotEmpty() }
      val cleanBankToken = stripeBankToken?.trim()?.takeIf { it.isNotEmpty() }

      require(cleanLabel.length >= 2) { "Destination label must be at least 2 characters." }
      require(cleanInstitution.length >= 2) { "Institution name must be at least 2 characters." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanLabel) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanInstitution) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanHint) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(resolvedStripeExtId) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanBankToken),
      ) {
        "Do not store full PAN, CVC, IBAN, or secret keys in plaintext fields. Enter IBAN in the encrypted IBAN field."
      }

      if (cleanBankToken != null) {
        require(SensitiveInputValidator.isValidStripeBankToken(cleanBankToken)) {
          "Stripe bank token must start with btok_ or tok_."
        }
        val backend = billingClient?.takeIf { it.isConfigured() }
          ?: throw IllegalStateException(
            "Configure STRIPE_BACKED_URL or OISTARS_BACKEND_URL to attach a tokenized Stripe external account (btok_*).",
          )
        val linked = backend.linkStripeDestination(
          externalAccountToken = cleanBankToken,
          label = cleanLabel,
          currency = resolvedCurrency.name,
          primaryDefault = primaryDefault,
        ).getOrThrow()
        resolvedStripeExtId = linked.stripeExternalAccountId
        cleanInstitution = linked.institutionName.take(60).ifBlank { cleanInstitution }
        cleanLast4 = linked.last4.filter { it.isLetterOrDigit() }.takeLast(4).padStart(4, '0')
        cleanHint = linked.routingHint?.take(32) ?: cleanHint
        resolvedCurrency = CurrencyCode.fromRaw(linked.currency)
      } else if (resolvedStripeExtId != null) {
        require(SensitiveInputValidator.isValidStripeExternalAccountId(resolvedStripeExtId)) {
          "Stripe external account ID must start with ba_, card_, or acct_."
        }
      } else if (railType == PayoutRailType.STRIPE) {
        throw IllegalArgumentException(
          "Stripe destination requires an account ID (ba_*, card_*, acct_*) or bank token (btok_*).",
        )
      }

      require(cleanLast4.length == 4) { "Account last 4 must be 4 alphanumeric characters." }

      val collRef = db.collection("users").document(uid).collection("payout_destinations")
      val newDocRef = collRef.document()
      docPath = newDocRef.path

      if (cleanBankToken == null &&
        billingClient?.isConfigured() == true &&
        (railType == PayoutRailType.STRIPE || resolvedStripeExtId != null) &&
        resolvedStripeExtId != null
      ) {
        billingClient.linkStripeDestination(
          destinationId = newDocRef.id,
          stripeExternalAccountId = resolvedStripeExtId,
          label = cleanLabel,
          institutionName = cleanInstitution,
          last4 = cleanLast4,
          routingHint = cleanHint,
          currency = resolvedCurrency.name,
          primaryDefault = primaryDefault,
        ).getOrThrow()
      }

      val batch = db.batch()
      if (primaryDefault) {
        val existingDocs = collRef.get().await()
        for (doc in existingDocs.documents) {
          if (doc.getBoolean("primaryDefault") == true) {
            batch.update(
              doc.reference,
              mapOf("primaryDefault" to false, "updatedAt" to FieldValue.serverTimestamp()),
            )
          }
        }
      }

      val payload =
        mapOf(
          "label" to cleanLabel,
          "institutionName" to cleanInstitution,
          "railType" to railType.name,
          "accountLast4" to cleanLast4,
          "routingHint" to cleanHint,
          "stripeExternalAccountId" to resolvedStripeExtId,
          "currency" to resolvedCurrency.name,
          "primaryDefault" to primaryDefault,
          "verificationStatus" to VerificationStatus.VERIFIED.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ).filterValues { it != null }

      batch.set(newDocRef, payload)
      batch.commit().await()
      if (cleanIban != null) {
        saveEncryptedIbanDetails(
          uid = uid,
          destinationId = newDocRef.id,
          details = IbanDetails(
            accountHolderName = accountHolderName?.trim()?.take(80).takeUnless { it.isNullOrBlank() } ?: cleanLabel,
            iban = cleanIban,
            bic = cleanBic,
          ),
        )
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun syncStripePayoutDestinations(): Result<StripeSyncResult> {
    var docPath = "users/unauthenticated/payout_destinations"
    return try {
      val uid = requireUserId()
      val backend = billingClient?.takeIf { it.isConfigured() }
        ?: throw IllegalStateException("Authenticated billing backend URL is not configured.")
      val synced = backend.listStripeDestinations().getOrThrow()
      val collRef = db.collection("users").document(uid).collection("payout_destinations")
      docPath = collRef.path
      if (synced.destinations.isEmpty()) {
        return Result.success(
          StripeSyncResult(
            syncedCount = 0,
            connectedAccountConfigured = synced.connectedAccountConfigured,
          ),
        )
      }
      val sanitizedIds = synced.destinations.map { dest ->
        dest.destinationId
          .replace(Regex("[^a-zA-Z0-9_-]"), "_")
          .take(128)
          .ifBlank { "stripe_${UUID.randomUUID().toString().replace("-", "")}" }
      }
      val hasSyncedPrimary = synced.destinations.any { it.primaryDefault }
      val existingDocsSnapshot = collRef.get().await()
      val existingDocsById = existingDocsSnapshot.documents.associateBy { it.id }

      val batch = db.batch()
      if (hasSyncedPrimary) {
        val syncedIdSet = sanitizedIds.toSet()
        for (doc in existingDocsSnapshot.documents) {
          if (doc.id !in syncedIdSet && doc.getBoolean("primaryDefault") == true) {
            batch.update(
              doc.reference,
              mapOf("primaryDefault" to false, "updatedAt" to FieldValue.serverTimestamp()),
            )
          }
        }
      }

      var primaryAssigned = false
      synced.destinations.forEachIndexed { idx, dest ->
        val safeDocId = sanitizedIds[idx]
        val docRef = collRef.document(safeDocId)
        val isPrimary = dest.primaryDefault && !primaryAssigned
        if (isPrimary) primaryAssigned = true

        val baseFields = mutableMapOf<String, Any>(
          "label" to dest.label.trim().take(60).ifBlank { "Stripe Payout Account" },
          "institutionName" to dest.institutionName.trim().take(60).ifBlank { "Stripe Treasury" },
          "railType" to PayoutRailType.STRIPE.name,
          "accountLast4" to dest.last4.filter { it.isLetterOrDigit() }.takeLast(4).padStart(4, '0'),
          "currency" to CurrencyCode.fromRaw(dest.currency).name,
          "primaryDefault" to isPrimary,
          "verificationStatus" to if (dest.verificationStatus == VerificationStatus.PENDING.name) {
            VerificationStatus.PENDING.name
          } else {
            VerificationStatus.VERIFIED.name
          },
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        val cleanHint = dest.routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
        if (cleanHint != null) {
          baseFields["routingHint"] = cleanHint
        }
        val cleanExtId = dest.stripeExternalAccountId
          ?.trim()
          ?.takeIf { SensitiveInputValidator.isValidStripeExternalAccountId(it) }
        if (cleanExtId != null) {
          baseFields["stripeExternalAccountId"] = cleanExtId
        }

        if (existingDocsById.containsKey(safeDocId)) {
          if (cleanHint == null) baseFields["routingHint"] = FieldValue.delete()
          if (cleanExtId == null) baseFields["stripeExternalAccountId"] = FieldValue.delete()
          batch.update(docRef, baseFields)
        } else {
          baseFields["createdAt"] = FieldValue.serverTimestamp()
          batch.set(docRef, baseFields)
        }
      }
      batch.commit().await()
      Result.success(
        StripeSyncResult(
          syncedCount = synced.destinations.size,
          connectedAccountConfigured = synced.connectedAccountConfigured,
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  suspend fun requestStripeConnectRedirect(
    accountEmail: String? = null,
    businessType: String? = null,
    companyName: String? = null,
    country: String? = null,
    accountHolderName: String? = null,
    defaultCurrency: String? = null,
    replaceExistingAccount: Boolean = false,
    removeOldDestinations: Boolean = true,
    deleteRemote: Boolean = false,
  ): Result<StripeRedirectResponse> {
    return try {
      requireUserId()
      val cleanEmail = accountEmail?.trim()?.takeIf { it.isNotEmpty() }
      if (cleanEmail != null) {
        require(cleanEmail.length <= 120 && EMAIL_REGEX.matches(cleanEmail)) {
          "Enter a valid Stripe account email address."
        }
        require(!SensitiveInputValidator.containsDisallowedSensitiveData(cleanEmail)) {
          "Email field cannot contain secret keys or payment credentials."
        }
      }
      val cleanCompanyName = companyName?.trim()?.takeIf { it.isNotEmpty() }
      if (cleanCompanyName != null) {
        require(cleanCompanyName.length in 2..120) {
          "Company name must be between 2 and 120 characters."
        }
        require(!SensitiveInputValidator.containsDisallowedSensitiveData(cleanCompanyName)) {
          "Company name cannot contain secret keys or payment credentials."
        }
      }
      val cleanHolderName = accountHolderName?.trim()?.takeIf { it.isNotEmpty() }
      if (cleanHolderName != null) {
        require(cleanHolderName.length in 2..80) {
          "Account holder name must be between 2 and 80 characters."
        }
        require(!SensitiveInputValidator.containsDisallowedSensitiveData(cleanHolderName)) {
          "Account holder name cannot contain secret keys or payment credentials."
        }
      }
      val cleanBusinessType = businessType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
      if (cleanBusinessType != null) {
        require(cleanBusinessType == "individual" || cleanBusinessType == "company") {
          "Stripe businessType must be individual or company."
        }
      }
      val cleanCountry = country?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
      if (cleanCountry != null) {
        require(Regex("^[A-Z]{2}$").matches(cleanCountry)) {
          "Country must be a 2-letter ISO code."
        }
      }
      val cleanCurrency = defaultCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
      val backend = billingClient?.takeIf { it.isStripeRedirectAvailable() }
        ?: throw IllegalStateException(
          "Configure STRIPE_BACKED_URL or OISTARS_BACKEND_URL in AI Studio Secrets to launch Stripe Connect.",
        )
      backend.requestStripeRedirectLink(
        accountEmail = cleanEmail,
        businessType = cleanBusinessType,
        companyName = cleanCompanyName,
        country = cleanCountry,
        accountHolderName = cleanHolderName,
        defaultCurrency = cleanCurrency,
        replaceExistingAccount = replaceExistingAccount,
        removeOldDestinations = removeOldDestinations,
        deleteRemote = deleteRemote,
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Disconnects the previous Stripe Connect account (when the authenticated billing backend is
   * configured) and removes all Stripe-rail payout destinations from the user's Firestore vault
   * while preserving SEPA/ING and ACH rails.
   */
  suspend fun removeOldStripeAccount(
    removeDestinations: Boolean = true,
    deleteRemote: Boolean = false,
  ): Result<Int> {
    var docPath = "users/unauthenticated/payout_destinations"
    return try {
      val uid = requireUserId()
      var backendRemoved = 0
      if (billingClient?.isConfigured() == true) {
        val disconnect = billingClient.disconnectStripeAccount(
          removeDestinations = removeDestinations,
          deleteRemote = deleteRemote,
        ).getOrThrow()
        backendRemoved = disconnect.removedDestinationsCount
      }
      var localRemoved = 0
      if (removeDestinations) {
        val collRef = db.collection("users").document(uid).collection("payout_destinations")
        docPath = collRef.path
        val snap = collRef.get().await()
        val batch = db.batch()
        for (doc in snap.documents) {
          val rail = doc.getString("railType").orEmpty()
          val extId = doc.getString("stripeExternalAccountId").orEmpty()
          if (rail.equals(PayoutRailType.STRIPE.name, ignoreCase = true) || extId.isNotBlank()) {
            batch.delete(doc.reference)
            appContext?.let { IbanVaultStore.deleteIbanDetails(it, uid, doc.id) }
            localRemoved += 1
          }
        }
        if (localRemoved > 0) {
          batch.commit().await()
        }
      }
      Result.success(maxOf(localRemoved, backendRemoved))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  /**
   * Provisions or promotes Jürgen Paul Westerveld's ING Bank, Netherlands IBAN/SEPA destination
   * as the primary payout rail, keeping only masked last-4 (`2146`) and masked BIC routing hint
   * (`NL43••2146 · BIC INGBLA2XXX`) in Firestore while storing the full IBAN encrypted on-device.
   */
  suspend fun ensureDefaultIngPayoutDestination(): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$ING_DESTINATION_DOC_ID"
    return try {
      val uid = requireUserId()
      val prefs = appContext?.getSharedPreferences(RAIL_SEED_PREFS, Context.MODE_PRIVATE)
      val seedKey = "${ING_SEED_PREFIX}$uid"
      val defaultIbanDetails = IbanDetails(
        accountHolderName = DEFAULT_ING_HOLDER,
        iban = DEFAULT_ING_IBAN,
        bic = DEFAULT_ING_BIC,
      )
      if (prefs?.getBoolean(seedKey, false) == true) {
        saveEncryptedIbanDetails(uid, ING_DESTINATION_DOC_ID, defaultIbanDetails)
        return Result.success(Unit)
      }

      val collRef = db.collection("users").document(uid).collection("payout_destinations")
      val docRef = collRef.document(ING_DESTINATION_DOC_ID)
      docPath = docRef.path

      val existingDocs = collRef.get().await()
      val existingIngDoc = existingDocs.documents.firstOrNull { doc ->
        doc.id == ING_DESTINATION_DOC_ID ||
          (doc.getString("accountLast4") == "2146" &&
            doc.getString("institutionName")?.contains("ING", ignoreCase = true) == true)
      }
      val targetDocRef = existingIngDoc?.reference ?: docRef
      docPath = targetDocRef.path

      val batch = db.batch()
      for (doc in existingDocs.documents) {
        if (doc.id != targetDocRef.id && doc.getBoolean("primaryDefault") == true) {
          batch.update(
            doc.reference,
            mapOf(
              "primaryDefault" to false,
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
        }
      }

      val maskedHint = IbanValidator.buildMaskedRoutingHint(DEFAULT_ING_IBAN, DEFAULT_ING_BIC)
      val mutableFields = mapOf(
        "label" to "$DEFAULT_ING_HOLDER · ING IBAN",
        "institutionName" to "ING Bank, Netherlands",
        "railType" to PayoutRailType.SEPA.name,
        "accountLast4" to "2146",
        "routingHint" to maskedHint,
        "currency" to CurrencyCode.EUR.name,
        "primaryDefault" to true,
        "verificationStatus" to VerificationStatus.VERIFIED.name,
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (existingIngDoc != null) {
        batch.update(existingIngDoc.reference, mutableFields)
      } else {
        batch.set(
          docRef,
          mutableFields + ("createdAt" to FieldValue.serverTimestamp()),
        )
      }
      batch.commit().await()
      saveEncryptedIbanDetails(uid, targetDocRef.id, defaultIbanDetails)

      prefs?.edit()?.putBoolean(seedKey, true)?.apply()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  suspend fun setPrimaryPayoutDestination(destinationId: String): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$destinationId"
    return try {
      val uid = requireUserId()
      require(destinationId.isNotBlank()) { "Destination ID is required." }
      val collRef = db.collection("users").document(uid).collection("payout_destinations")
      docPath = collRef.document(destinationId).path

      val existingDocs = collRef.get().await()
      val batch = db.batch()
      for (doc in existingDocs.documents) {
        val shouldBePrimary = doc.id == destinationId
        val currentlyPrimary = doc.getBoolean("primaryDefault") == true
        if (shouldBePrimary != currentlyPrimary) {
          batch.update(
            doc.reference,
            mapOf("primaryDefault" to shouldBePrimary, "updatedAt" to FieldValue.serverTimestamp()),
          )
        }
      }
      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updatePayoutDestination(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$destinationId"
    return try {
      val uid = requireUserId()
      require(destinationId.isNotBlank()) { "Destination ID is required." }
      val cleanLabel = label.trim().take(60)
      val cleanInstitution = institutionName.trim().take(60)
      val cleanIban = iban?.let(IbanValidator::normalizeIban)?.takeIf { it.isNotEmpty() }
      val cleanBic = bic?.let(IbanValidator::normalizeBic)?.takeIf { it.isNotEmpty() }
      if (cleanIban != null) {
        require(IbanValidator.isValidIban(cleanIban)) {
          "Enter a valid IBAN (e.g., NL43INGB0006372146)."
        }
      }
      if (cleanBic != null) {
        require(IbanValidator.isValidBic(cleanBic)) {
          "BIC/SWIFT must be 8 to 11 alphanumeric characters."
        }
      }
      val cleanLast4 = cleanIban?.takeLast(4)
        ?: accountLast4.trim().filter { it.isLetterOrDigit() }.takeLast(4)
      val cleanHint = if (cleanIban != null) {
        IbanValidator.buildMaskedRoutingHint(cleanIban, cleanBic)
      } else {
        routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
      }
      val cleanStripeExtId = stripeExternalAccountId?.trim()?.takeIf { it.isNotEmpty() }
      require(cleanLabel.length >= 2) { "Destination label must be at least 2 characters." }
      require(cleanInstitution.length >= 2) { "Institution name must be at least 2 characters." }
      require(cleanLast4.length == 4) { "Account last 4 must be 4 alphanumeric characters." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanLabel) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanInstitution) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanHint) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanStripeExtId),
      ) {
        "Do not store full PAN, CVC, IBAN, or secret keys in plaintext fields."
      }
      if (cleanStripeExtId != null) {
        require(SensitiveInputValidator.isValidStripeExternalAccountId(cleanStripeExtId)) {
          "Stripe external account ID must start with ba_, card_, or acct_."
        }
      } else if (railType == PayoutRailType.STRIPE) {
        throw IllegalArgumentException(
          "Stripe destination requires an account ID (ba_*, card_*, or acct_*).",
        )
      }

      if (billingClient?.isConfigured() == true &&
        (railType == PayoutRailType.STRIPE || cleanStripeExtId != null) &&
        cleanStripeExtId != null
      ) {
        billingClient.linkStripeDestination(
          destinationId = destinationId,
          stripeExternalAccountId = cleanStripeExtId,
          label = cleanLabel,
          institutionName = cleanInstitution,
          last4 = cleanLast4,
          routingHint = cleanHint,
          currency = currency.name,
          primaryDefault = false,
        ).getOrThrow()
      }

      val docRef = db.collection("users").document(uid).collection("payout_destinations").document(destinationId)
      docPath = docRef.path
      val updates =
        mutableMapOf<String, Any>(
          "label" to cleanLabel,
          "institutionName" to cleanInstitution,
          "railType" to railType.name,
          "accountLast4" to cleanLast4,
          "currency" to currency.name,
          "verificationStatus" to verificationStatus.name,
          "updatedAt" to FieldValue.serverTimestamp(),
          "routingHint" to (cleanHint ?: FieldValue.delete()),
          "stripeExternalAccountId" to (cleanStripeExtId ?: FieldValue.delete()),
        )
      docRef.update(updates).await()
      if (cleanIban != null) {
        saveEncryptedIbanDetails(
          uid = uid,
          destinationId = destinationId,
          details = IbanDetails(
            accountHolderName = accountHolderName?.trim()?.take(80).takeUnless { it.isNullOrBlank() } ?: cleanLabel,
            iban = cleanIban,
            bic = cleanBic,
          ),
        )
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deletePayoutDestination(destinationId: String): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$destinationId"
    return try {
      val uid = requireUserId()
      require(destinationId.isNotBlank()) { "Destination ID is required." }
      val docRef = db.collection("users").document(uid).collection("payout_destinations").document(destinationId)
      docPath = docRef.path
      docRef.delete().await()
      appContext?.let { IbanVaultStore.deleteIbanDetails(it, uid, destinationId) }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  suspend fun executeFinancialTransaction(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/transactions"
    return try {
      val uid = requireUserId()
      val cleanTitle = title.trim().take(80)
      val cleanCategory = category.trim().ifBlank { txType.label }.take(40)
      require(cleanTitle.isNotEmpty()) { "Transaction title is required." }
      require(amountCents in 1L..100_000_000_00L) { "Amount must be greater than zero." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanTitle) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(note),
      ) {
        "Sensitive PAN, CVC, IBAN, or secret keys cannot be stored in transaction fields."
      }
      val aegisVerdict = AegisSecurityLayer.evaluateTransaction(
        title = cleanTitle,
        txType = txType,
        amountCents = amountCents,
        sourceBlock = sourceBlock,
        targetBlock = targetBlock,
        destination = destination,
        note = note,
        recentTransactions = emptyList(),
        dailyPayoutLimitCents = Long.MAX_VALUE,
      )
      require(aegisVerdict.decision != AegisDecision.BLOCK) {
        aegisVerdict.reasons.firstOrNull() ?: "Transaction blocked by AEGIS security policy."
      }

      val idempotencyKey = UUID.randomUUID().toString()
      var resolvedStatus = status
      var remotePayoutId: String? = null

      // When authenticated billing backend is configured, route Stripe PaymentIntent / Payout
      // creation through the backend so secret keys stay strictly on the server.
      if (billingClient?.isConfigured() == true) {
        when {
          txType == TransactionType.DEPOSIT -> {
            val piResult = billingClient.createPaymentIntent(
              amountCents = amountCents,
              currency = currency.name,
              description = cleanTitle,
              idempotencyKey = idempotencyKey,
            ).getOrThrow()
            remotePayoutId = piResult.paymentIntentId
            if (piResult.status != "succeeded") {
              resolvedStatus = TransactionStatus.PENDING
            }
          }
          (txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) &&
            destination != null &&
            destination.isStripeLinked -> {
            val initialAttempt = billingClient.createPayout(
              amountCents = amountCents,
              currency = currency.name,
              destinationId = destination.id,
              description = cleanTitle,
              idempotencyKey = idempotencyKey,
            )
            val payoutResult = if (
              initialAttempt.isFailure &&
              initialAttempt.exceptionOrNull()?.message?.contains("not found", ignoreCase = true) == true &&
              !destination.stripeExternalAccountId.isNullOrBlank()
            ) {
              billingClient.linkStripeDestination(
                destinationId = destination.id,
                stripeExternalAccountId = destination.stripeExternalAccountId,
                label = destination.label,
                institutionName = destination.institutionName,
                last4 = destination.accountLast4,
                routingHint = destination.routingHint,
                currency = destination.currencyEnum.name,
                primaryDefault = destination.primaryDefault,
              ).getOrThrow()
              billingClient.createPayout(
                amountCents = amountCents,
                currency = currency.name,
                destinationId = destination.id,
                description = cleanTitle,
                idempotencyKey = UUID.randomUUID().toString(),
              ).getOrThrow()
            } else {
              initialAttempt.getOrThrow()
            }
            remotePayoutId = payoutResult.payoutId
            resolvedStatus = when (payoutResult.status) {
              "paid" -> TransactionStatus.COMPLETED
              "canceled", "failed" -> TransactionStatus.CANCELLED
              else -> TransactionStatus.PENDING
            }
          }
        }
      }

      val userDoc = db.collection("users").document(uid)
      val txRef = userDoc.collection("transactions").document()
      docPath = txRef.path

      val batch = db.batch()

      when (txType) {
        TransactionType.DEPOSIT -> {
          if (sourceBlock != null) {
            val blockRef = userDoc.collection("banking_blocks").document(sourceBlock.id)
            val newBalance = (sourceBlock.balanceCents + amountCents).coerceAtMost(100_000_000_00L)
            batch.update(
              blockRef,
              mapOf("balanceCents" to newBalance, "updatedAt" to FieldValue.serverTimestamp()),
            )
          }
        }

        TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT -> {
          if (sourceBlock != null) {
            require(sourceBlock.statusEnum != BlockStatus.LOCKED) {
              "${sourceBlock.blockName} is locked and cannot authorize outgoing payouts."
            }
            require(sourceBlock.balanceCents >= amountCents) {
              "Insufficient funds in ${sourceBlock.blockName}."
            }
            val blockRef = userDoc.collection("banking_blocks").document(sourceBlock.id)
            val newBalance = sourceBlock.balanceCents - amountCents
            batch.update(
              blockRef,
              mapOf("balanceCents" to newBalance, "updatedAt" to FieldValue.serverTimestamp()),
            )
          }
        }

        TransactionType.BLOCK_TRANSFER -> {
          require(sourceBlock != null && targetBlock != null) {
            "Both source and target banking blocks are required for a transfer."
          }
          require(sourceBlock.id != targetBlock.id) {
            "Choose two different banking blocks for a transfer."
          }
          require(sourceBlock.statusEnum != BlockStatus.LOCKED) {
            "${sourceBlock.blockName} is locked."
          }
          require(sourceBlock.balanceCents >= amountCents) {
            "Insufficient funds in ${sourceBlock.blockName}."
          }
          val isCrossCurrency = sourceBlock.currencyEnum != targetBlock.currencyEnum
          val creditCents = if (isCrossCurrency) {
            require(targetAmountCents != null && targetAmountCents > 0L) {
              "Live FX conversion amount is required to transfer from ${sourceBlock.currencyEnum.name} to ${targetBlock.currencyEnum.name}."
            }
            targetAmountCents
          } else {
            amountCents
          }
          val srcRef = userDoc.collection("banking_blocks").document(sourceBlock.id)
          val dstRef = userDoc.collection("banking_blocks").document(targetBlock.id)
          batch.update(
            srcRef,
            mapOf(
              "balanceCents" to (sourceBlock.balanceCents - amountCents),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
          batch.update(
            dstRef,
            mapOf(
              "balanceCents" to (targetBlock.balanceCents + creditCents).coerceAtMost(100_000_000_00L),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
        }
      }

      val destId = destination?.id ?: targetBlock?.id
      val destLabel = destination?.label ?: targetBlock?.blockName

      val refCode = generateReferenceCode()
      val txPayload =
        mapOf(
          "title" to cleanTitle,
          "txType" to txType.name,
          "amountCents" to amountCents,
          "currency" to currency.name,
          "sourceBlockId" to sourceBlock?.id?.takeIf { it.isNotBlank() },
          "sourceBlockName" to sourceBlock?.blockName?.take(60)?.takeIf { it.isNotBlank() },
          "destinationId" to destId?.takeIf { it.isNotBlank() },
          "destinationLabel" to destLabel?.take(60)?.takeIf { it.isNotBlank() },
          "category" to cleanCategory,
          "note" to note?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
          "status" to resolvedStatus.name,
          "referenceCode" to refCode,
          "remotePayoutId" to remotePayoutId,
          "idempotencyKey" to idempotencyKey,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ).filterValues { it != null }

      batch.set(txRef, txPayload)
      batch.commit().await()

      // Store Keystore-encrypted local audit receipt for offline verification
      cacheEncryptedAuditReceipt(
        txId = txRef.id,
        uid = uid,
        amountCents = amountCents,
        currency = currency.name,
        summary = "$cleanTitle (${txType.label})",
        reference = remotePayoutId ?: refCode,
        status = resolvedStatus.name,
        idempotencyKey = idempotencyKey,
      )

      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  private suspend fun cacheEncryptedAuditReceipt(
    txId: String,
    uid: String,
    amountCents: Long,
    currency: String,
    summary: String,
    reference: String,
    status: String,
    idempotencyKey: String?,
  ) {
    val dao = localCacheDao ?: return
    val crypto = cryptoManager ?: return
    runCatching {
      dao.upsertPayoutAudit(
        CachedPayoutAuditEntity(
          id = txId,
          userId = uid,
          amountCents = amountCents,
          currency = currency,
          encryptedSummary = crypto.encrypt(summary),
          encryptedReference = crypto.encrypt(reference),
          status = status,
          createdAtEpochMs = System.currentTimeMillis(),
          idempotencyKey = idempotencyKey,
          remoteStatus = status,
          reconciledAtEpochMs = System.currentTimeMillis(),
        ),
      )
    }
  }

  suspend fun reconcileTransaction(transaction: BankTransaction): Result<TransactionStatus> {
    var docPath = "users/unauthenticated/transactions/${transaction.id}"
    return try {
      val uid = requireUserId()
      val payoutId = transaction.remotePayoutId
      require(!payoutId.isNullOrBlank()) { "Transaction has no remote Stripe payout reference." }
      val backend = billingClient?.takeIf { it.isConfigured() }
        ?: throw IllegalStateException("Authenticated billing backend URL is not configured.")
      val remote = backend.reconcilePayout(payoutId).getOrThrow()
      val mapped = when (remote.status) {
        "paid" -> TransactionStatus.COMPLETED
        "canceled", "failed" -> TransactionStatus.CANCELLED
        else -> TransactionStatus.PENDING
      }
      if (mapped != transaction.statusEnum) {
        val docRef = db.collection("users").document(uid).collection("transactions").document(transaction.id)
        docPath = docRef.path
        docRef.update(
          mapOf("status" to mapped.name, "updatedAt" to FieldValue.serverTimestamp()),
        ).await()
      }
      localCacheDao?.updateReconciledStatus(
        id = transaction.id,
        remoteStatus = remote.status,
        status = mapped.name,
        reconciledAtEpochMs = System.currentTimeMillis(),
      )
      Result.success(mapped)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun syncRemoteBalance(): Result<Unit> {
    return try {
      val uid = requireUserId()
      val backend = billingClient?.takeIf { it.isConfigured() }
        ?: return Result.failure(IllegalStateException("Authenticated billing backend URL is not configured."))
      val remote = backend.fetchBalance().getOrThrow()
      val now = System.currentTimeMillis()
      val entities = remote.available.map { avail ->
        val pendingAmount = remote.pending.firstOrNull { it.currency == avail.currency }?.amountCents ?: 0L
        CachedBalanceSnapshotEntity(
          id = "${uid}_${avail.currency}",
          userId = uid,
          currency = avail.currency,
          availableCents = avail.amountCents,
          pendingCents = pendingAmount,
          updatedAtEpochMs = now,
        )
      }
      localCacheDao?.upsertBalanceSnapshots(entities)
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun fetchStripeAnalytics(limit: Int = 25): Result<StripeAnalyticsResponse> {
    return try {
      requireUserId()
      val backend = billingClient?.takeIf { it.isConfigured() }
        ?: return Result.failure(IllegalStateException("Authenticated billing backend URL is not configured."))
      backend.fetchStripeAnalytics(limit = limit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun fetchWebhookEvents(
    limit: Int = 30,
    type: String? = null,
  ): Result<StripeWebhookEventsResponse> {
    return try {
      requireUserId()
      val backend = billingClient?.takeIf { it.isConfigured() }
        ?: return Result.failure(IllegalStateException("Authenticated billing backend URL is not configured."))
      backend.fetchWebhookEvents(limit = limit, type = type)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun settleOrCancelPendingTransaction(
    transactionId: String,
    newStatus: TransactionStatus,
    note: String? = null,
    remotePayoutId: String? = null,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      require(newStatus == TransactionStatus.COMPLETED || newStatus == TransactionStatus.CANCELLED) {
        "Pending transactions can only be settled or cancelled."
      }
      if (newStatus == TransactionStatus.CANCELLED &&
        !remotePayoutId.isNullOrBlank() &&
        billingClient?.isConfigured() == true
      ) {
        billingClient.cancelPayout(remotePayoutId).getOrThrow()
      }
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      val updates =
        mutableMapOf<String, Any>(
          "status" to newStatus.name,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      note?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { updates["note"] = it }
      docRef.update(updates).await()
      localCacheDao?.updateReconciledStatus(
        id = transactionId,
        remoteStatus = newStatus.name,
        status = newStatus.name,
        reconciledAtEpochMs = System.currentTimeMillis(),
      )
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun updateTransactionNote(transactionId: String, note: String): Result<Unit> =
    updateTransactionNoteAndVat(transactionId = transactionId, note = note, vatCategoryOverride = null, updateVat = false)

  suspend fun updateTransactionNoteAndVat(
    transactionId: String,
    note: String,
    vatCategoryOverride: String?,
    updateVat: Boolean = true,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      val cleanNote = note.trim().take(200)
      val safeVat = vatCategoryOverride?.trim()?.uppercase()?.takeIf {
        it in setOf("STANDARD_21", "REDUCED_9", "ZERO_EXEMPT", "REVERSE_CHARGE", "NON_VAT")
      }
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      val updates = mutableMapOf<String, Any?>(
        "note" to cleanNote,
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (updateVat) {
        updates["vatCategoryOverride"] = safeVat
      }
      docRef.update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteTransaction(transactionId: String): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  suspend fun initializeStarterVault(): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks"
    return try {
      val uid = requireUserId()
      val userDoc = db.collection("users").document(uid)
      docPath = userDoc.path
      val batch = db.batch()

      val block1 = userDoc.collection("banking_blocks").document()
      val block2 = userDoc.collection("banking_blocks").document()
      val block3 = userDoc.collection("banking_blocks").document()

      batch.set(
        block1,
        mapOf(
          "blockName" to "Primary Treasury Block",
          "blockType" to BlockType.TREASURY.name,
          "balanceCents" to 4_250_000L,
          "allocatedLimitCents" to 10_000_000L,
          "currency" to CurrencyCode.USD.name,
          "accentColorKey" to AccentColorKey.CYAN.name,
          "spatialOrder" to 0L,
          "spatialDepthDp" to 30L,
          "status" to BlockStatus.ACTIVE.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        block2,
        mapOf(
          "blockName" to "Payout Clearing Reserve",
          "blockType" to BlockType.PAYOUT_RESERVE.name,
          "balanceCents" to 1_680_000L,
          "allocatedLimitCents" to 3_000_000L,
          "currency" to CurrencyCode.USD.name,
          "accentColorKey" to AccentColorKey.GOLD.name,
          "spatialOrder" to 1L,
          "spatialDepthDp" to 85L,
          "status" to BlockStatus.ACTIVE.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        block3,
        mapOf(
          "blockName" to "XR Liquidity Yield",
          "blockType" to BlockType.YIELD.name,
          "balanceCents" to 2_940_000L,
          "allocatedLimitCents" to 5_000_000L,
          "currency" to CurrencyCode.USD.name,
          "accentColorKey" to AccentColorKey.EMERALD.name,
          "spatialOrder" to 2L,
          "spatialDepthDp" to 140L,
          "status" to BlockStatus.ACTIVE.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      val dest1 = userDoc.collection("payout_destinations").document()
      val dest2 = userDoc.collection("payout_destinations").document()
      val dest3 = userDoc.collection("payout_destinations").document(ING_DESTINATION_DOC_ID)
      batch.set(
        dest1,
        mapOf(
          "label" to "Chase Commercial Checking",
          "institutionName" to "JPMorgan Chase",
          "railType" to PayoutRailType.ACH.name,
          "accountLast4" to "4829",
          "routingHint" to "•••• 0210",
          "currency" to CurrencyCode.USD.name,
          "primaryDefault" to false,
          "verificationStatus" to VerificationStatus.VERIFIED.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        dest2,
        mapOf(
          "label" to "Mercury Operating Wire",
          "institutionName" to "Mercury Financial",
          "railType" to PayoutRailType.WIRE.name,
          "accountLast4" to "9104",
          "routingHint" to "•••• 8812",
          "currency" to CurrencyCode.USD.name,
          "primaryDefault" to false,
          "verificationStatus" to VerificationStatus.VERIFIED.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        dest3,
        mapOf(
          "label" to "$DEFAULT_ING_HOLDER · ING IBAN",
          "institutionName" to "ING Bank, Netherlands",
          "railType" to PayoutRailType.SEPA.name,
          "accountLast4" to "2146",
          "routingHint" to IbanValidator.buildMaskedRoutingHint(DEFAULT_ING_IBAN, DEFAULT_ING_BIC),
          "currency" to CurrencyCode.EUR.name,
          "primaryDefault" to true,
          "verificationStatus" to VerificationStatus.VERIFIED.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      val tx1 = userDoc.collection("transactions").document()
      val tx2 = userDoc.collection("transactions").document()
      batch.set(
        tx1,
        mapOf(
          "title" to "Oistars Q4 Settlement",
          "txType" to TransactionType.PAYOUT.name,
          "amountCents" to 245_000L,
          "currency" to CurrencyCode.USD.name,
          "sourceBlockId" to block2.id,
          "sourceBlockName" to "Payout Clearing Reserve",
          "destinationId" to dest1.id,
          "destinationLabel" to "Chase Commercial Checking",
          "category" to "Vendor Settlement",
          "note" to "Scheduled OpenXR clearing batch",
          "status" to TransactionStatus.PENDING.name,
          "referenceCode" to generateReferenceCode(),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        tx2,
        mapOf(
          "title" to "Treasury Liquidity Funding",
          "txType" to TransactionType.DEPOSIT.name,
          "amountCents" to 1_250_000L,
          "currency" to CurrencyCode.USD.name,
          "sourceBlockId" to block1.id,
          "sourceBlockName" to "Primary Treasury Block",
          "category" to "Capital Inflow",
          "note" to "Initial workspace funding block",
          "status" to TransactionStatus.COMPLETED.name,
          "referenceCode" to generateReferenceCode(),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()
      saveEncryptedIbanDetails(
        uid = uid,
        destinationId = ING_DESTINATION_DOC_ID,
        details = IbanDetails(
          accountHolderName = DEFAULT_ING_HOLDER,
          iban = DEFAULT_ING_IBAN,
          bic = DEFAULT_ING_BIC,
        ),
      )
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  fun observeScheduledTransfers(userId: String): Flow<List<ScheduledTransfer>> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid/scheduled_transfers"
    emitAll(
      db.collection("users")
        .document(uid)
        .collection("scheduled_transfers")
        .orderBy("nextRunEpochMs", Query.Direction.ASCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            ScheduledTransfer::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .withFirestoreErrorLogging(uid, OperationType.LIST, path),
    )
  }

  suspend fun createScheduledTransfer(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/scheduled_transfers"
    return try {
      val uid = requireUserId()
      val cleanTitle = title.trim().take(80)
      val cleanCategory = category.trim().ifBlank { "Recurring" }.take(40)
      val cleanNote = note?.trim()?.take(200)?.takeIf { it.isNotEmpty() }
      val cleanBeneficiary = beneficiaryName?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
      require(cleanTitle.isNotEmpty()) { "Schedule title is required." }
      require(txType in setOf(TransactionType.PAYOUT, TransactionType.BLOCK_TRANSFER, TransactionType.DEPOSIT)) {
        "Invalid scheduled transaction type."
      }
      require(amountCents in 1L..100_000_000_00L) { "Amount must be greater than zero." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanTitle) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanNote) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanBeneficiary),
      ) {
        "Sensitive PAN, CVC, IBAN, or secret keys cannot be stored in schedules."
      }
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document()
      docPath = docRef.path
      val payload = mapOf(
        "title" to cleanTitle,
        "txType" to txType.name,
        "amountCents" to amountCents,
        "currency" to currency.name,
        "frequency" to frequency.name,
        "sourceBlockId" to sourceBlock?.id?.takeIf { it.isNotBlank() },
        "sourceBlockName" to sourceBlock?.blockName?.take(60)?.takeIf { it.isNotBlank() },
        "targetBlockId" to targetBlock?.id?.takeIf { it.isNotBlank() },
        "targetBlockName" to targetBlock?.blockName?.take(60)?.takeIf { it.isNotBlank() },
        "destinationId" to destination?.id?.takeIf { it.isNotBlank() },
        "destinationLabel" to destination?.label?.take(60)?.takeIf { it.isNotBlank() },
        "beneficiaryName" to cleanBeneficiary,
        "category" to cleanCategory,
        "note" to cleanNote,
        "nextRunEpochMs" to firstRunEpochMs.coerceAtLeast(1_000_000_000_000L),
        "status" to ScheduleStatus.ACTIVE.name,
        "requiresApproval" to requiresApproval,
        "autoExecuteEnabled" to autoExecuteEnabled,
        "skippedCount" to 0L,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      ).filterValues { it != null }
      docRef.set(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun toggleScheduledTransferStatus(
    scheduleId: String,
    newStatus: ScheduleStatus,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/scheduled_transfers/$scheduleId"
    return try {
      val uid = requireUserId()
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document(scheduleId)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "status" to newStatus.name,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteScheduledTransfer(scheduleId: String): Result<Unit> {
    var docPath = "users/unauthenticated/scheduled_transfers/$scheduleId"
    return try {
      val uid = requireUserId()
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document(scheduleId)
      docPath = docRef.path
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  suspend fun runScheduledTransferNow(
    schedule: ScheduledTransfer,
    blocks: List<BankingBlock>,
    destinations: List<PayoutDestination>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<TransactionStatus> {
    var docPath = "users/unauthenticated/scheduled_transfers/${schedule.id}"
    return try {
      val uid = requireUserId()
      val sourceBlock = schedule.sourceBlockId?.let { id -> blocks.firstOrNull { it.id == id } }
      val targetBlock = schedule.targetBlockId?.let { id -> blocks.firstOrNull { it.id == id } }
      val dest = schedule.destinationId?.let { id -> destinations.firstOrNull { it.id == id } }
      val desiredStatus = if (schedule.requiresApproval && schedule.txTypeEnum == TransactionType.PAYOUT) {
        TransactionStatus.PENDING
      } else {
        TransactionStatus.COMPLETED
      }
      val execResult = executeFinancialTransaction(
        title = schedule.title,
        txType = schedule.txTypeEnum,
        amountCents = schedule.amountCents,
        currency = schedule.currencyEnum,
        sourceBlock = sourceBlock,
        targetBlock = targetBlock,
        destination = dest,
        category = schedule.category,
        note = buildString {
          append("Scheduled ${schedule.frequencyEnum.label}")
          schedule.beneficiaryName?.let { append(" • To: $it") }
          schedule.note?.let { append(" • $it") }
        }.take(200),
        status = desiredStatus,
      )
      execResult.getOrThrow()

      val nextRun = schedule.frequencyEnum.nextRunAfter(maxOf(nowEpochMs, schedule.nextRunEpochMs))
      val docRef = db.collection("users").document(uid).collection("scheduled_transfers").document(schedule.id)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "lastRunEpochMs" to nowEpochMs,
          "nextRunEpochMs" to nextRun,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(desiredStatus)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  fun observeBeneficiaries(userId: String): Flow<List<Beneficiary>> = flow {
    val uid = requireUserId()
    check(uid == userId) { "Authenticated user mismatch." }
    val path = "users/$uid/beneficiaries"
    emitAll(
      db.collection("users")
        .document(uid)
        .collection("beneficiaries")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            Beneficiary::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .withFirestoreErrorLogging(uid, OperationType.LIST, path),
    )
  }

  suspend fun createBeneficiary(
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/beneficiaries"
    return try {
      val uid = requireUserId()
      val cleanName = name.trim().take(60)
      val cleanBank = bankName.trim().take(60)
      val cleanIban = iban?.let(IbanValidator::normalizeIban)?.takeIf { it.isNotEmpty() }
      val cleanBic = bic?.let(IbanValidator::normalizeBic)?.takeIf { it.isNotEmpty() }
      if (cleanIban != null) {
        require(IbanValidator.isValidIban(cleanIban)) { "Enter a valid IBAN." }
      }
      if (cleanBic != null) {
        require(IbanValidator.isValidBic(cleanBic)) { "BIC/SWIFT must be 8 to 11 alphanumeric characters." }
      }
      val cleanLast4 = cleanIban?.takeLast(4)
        ?: accountLast4.trim().filter { it.isLetterOrDigit() }.takeLast(4)
      val cleanHint = if (cleanIban != null) {
        IbanValidator.buildMaskedRoutingHint(cleanIban, cleanBic)
      } else {
        routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
      }
      val cleanNotes = notes?.trim()?.take(160)?.takeIf { it.isNotEmpty() }

      require(cleanName.length >= 2) { "Beneficiary name must be at least 2 characters." }
      require(cleanBank.length >= 2) { "Bank name must be at least 2 characters." }
      require(cleanLast4.length == 4) { "Account last 4 must be 4 alphanumeric characters." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanName) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanBank) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanHint) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanNotes),
      ) {
        "Do not store full PAN or IBAN in plaintext fields. Use the encrypted IBAN field."
      }
      if (defaultAmountCents != null) {
        require(defaultAmountCents in 1L..100_000_000_00L) { "Default amount out of range." }
      }

      val docRef = db.collection("users").document(uid).collection("beneficiaries").document()
      docPath = docRef.path
      val payload = mapOf(
        "name" to cleanName,
        "relationship" to relationship.name,
        "bankName" to cleanBank,
        "railType" to railType.name,
        "accountLast4" to cleanLast4,
        "routingHint" to cleanHint,
        "currency" to currency.name,
        "destinationId" to destinationId?.takeIf { it.isNotBlank() },
        "defaultAmountCents" to defaultAmountCents,
        "trusted" to trusted,
        "notes" to cleanNotes,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      ).filterValues { it != null }
      docRef.set(payload).await()
      if (cleanIban != null) {
        saveEncryptedIbanDetails(
          uid = uid,
          destinationId = "ben_${docRef.id}",
          details = IbanDetails(
            accountHolderName = cleanName,
            iban = cleanIban,
            bic = cleanBic,
          ),
        )
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun toggleBeneficiaryTrusted(beneficiaryId: String, trusted: Boolean): Result<Unit> {
    var docPath = "users/unauthenticated/beneficiaries/$beneficiaryId"
    return try {
      val uid = requireUserId()
      val docRef = db.collection("users").document(uid).collection("beneficiaries").document(beneficiaryId)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "trusted" to trusted,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteBeneficiary(beneficiaryId: String): Result<Unit> {
    var docPath = "users/unauthenticated/beneficiaries/$beneficiaryId"
    return try {
      val uid = requireUserId()
      val docRef = db.collection("users").document(uid).collection("beneficiaries").document(beneficiaryId)
      docPath = docRef.path
      docRef.delete().await()
      appContext?.let { IbanVaultStore.deleteIbanDetails(it, uid, "ben_$beneficiaryId") }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  private fun saveEncryptedIbanDetails(uid: String, destinationId: String, details: IbanDetails) {
    val ctx = appContext ?: return
    val crypto = cryptoManager
    if (crypto != null) {
      IbanVaultStore.saveIbanDetails(ctx, uid, destinationId, details, crypto)
    } else {
      IbanVaultStore.saveIbanDetails(ctx, uid, destinationId, details)
    }
  }

  // --- ING Real-time Account Reporting API v8.1.1 ---

  suspend fun fetchIngSpecStatus(): Result<IngBackendSpecStatus> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.fetchSpecStatus()
  }

  suspend fun listIngAccounts(): Result<IngAccountsResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.listAccounts()
  }

  suspend fun fetchIngBalances(
    accountId: String,
    currency: String? = null,
  ): Result<IngBalancesResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.getAccountBalances(accountId = accountId, currency = currency)
  }

  suspend fun fetchIngTransactionsStandard(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    currency: String? = null,
  ): Result<IngTransactionsResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.getTransactionsStandard(
      accountId = accountId,
      fromDateTime = fromDateTime,
      toDateTime = toDateTime,
      currency = currency,
      limit = 50,
    )
  }

  suspend fun fetchIngTransactionsExtended(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    currency: String? = null,
  ): Result<IngTransactionsResponseV2> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.getTransactionsExtended(
      accountId = accountId,
      fromDateTime = fromDateTime,
      toDateTime = toDateTime,
      currency = currency,
      limit = 50,
    )
  }

  suspend fun fetchIngCardTransactions(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
  ): Result<IngCardTransactionsResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.getCardTransactions(
      accountId = accountId,
      fromDateTime = fromDateTime,
      toDateTime = toDateTime,
      limit = 50,
    )
  }

  suspend fun fetchIngStatementMessages(
    accountId: String,
    format: IngStatementFormat,
    bookDate: String,
  ): Result<IngStatementMessagesResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.getStatementMessages(
      accountId = accountId,
      format = format,
      bookDate = bookDate,
    )
  }

  suspend fun fetchIngOAuthStatus(): Result<IngOAuthStatus> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.fetchOAuthStatus()
  }

  suspend fun startIngOAuthAuthorize(redirectUri: String? = null): Result<IngOAuthAuthorizeResponse> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.startOAuthAuthorize(redirectUri = redirectUri)
  }

  suspend fun exchangeIngOAuthCode(
    code: String,
    state: String,
    redirectUri: String? = null,
  ): Result<IngOAuthStatus> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.exchangeOAuthCode(code = code, state = state, redirectUri = redirectUri)
  }

  suspend fun refreshIngOAuthToken(): Result<IngOAuthStatus> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.refreshOAuthToken()
  }

  suspend fun disconnectIngOAuth(): Result<IngOAuthStatus> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    return client.disconnectOAuth()
  }

  suspend fun reconcileIngAccount(
    accountId: String,
    currency: String? = null,
    ledgerTransactions: List<BankTransaction> = emptyList(),
  ): Result<IngReconciliationSummary> {
    val client = ingClient ?: return Result.failure(IllegalStateException("ING Open Banking client unavailable."))
    val entries = ledgerTransactions
      .filter { it.statusEnum != TransactionStatus.CANCELLED }
      .take(500)
      .map { tx ->
        IngLedgerEntryPayload(
          id = tx.id,
          referenceCode = tx.referenceCode,
          remotePayoutId = tx.remotePayoutId,
          amountCents = tx.amountCents,
          txType = tx.txType,
          currency = tx.currency,
        )
      }
    return client.reconcileAccount(
      accountId = accountId,
      currency = currency,
      ledgerEntries = entries,
    )
  }

  suspend fun importIngTransactionsToLedger(items: List<BankTransaction>): Result<Int> {
    if (items.isEmpty()) return Result.success(0)
    var lastPath = "users/unauthenticated/transactions"
    return try {
      val uid = requireUserId()
      val txCollection = db.collection("users").document(uid).collection("transactions")
      var imported = 0
      items.forEach { tx ->
        val safeDocId = tx.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(60)
        val docRef = txCollection.document(safeDocId)
        lastPath = docRef.path
        val existing = docRef.get().await()
        if (!existing.exists()) {
          val data = hashMapOf<String, Any?>(
            "title" to tx.title.take(80),
            "txType" to tx.txType,
            "amountCents" to tx.amountCents.coerceAtLeast(1L),
            "currency" to tx.currency,
            "category" to tx.category.take(32),
            "referenceCode" to tx.referenceCode.take(24),
            "destinationLabel" to tx.destinationLabel?.take(60),
            "sourceBlockName" to tx.sourceBlockName?.take(48),
            "note" to tx.note?.take(160),
            "status" to tx.status,
            "createdAt" to (tx.createdAt ?: FieldValue.serverTimestamp()),
          )
          docRef.set(data.filterValues { it != null }).await()
          imported++
        }
      }
      Result.success(imported)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, lastPath)
      Result.failure(e)
    }
  }

  fun Timestamp?.fallbackDateMillis(): Long = this?.toDate()?.time ?: System.currentTimeMillis()

  companion object {
    const val DEFAULT_STRIPE_EMAIL = "joeyaleskantelt1@gmail.com"
    const val DEFAULT_STRIPE_BUSINESS_TYPE = "company"
    const val DEFAULT_STRIPE_COMPANY_NAME = "Oistars Webshopbrands Inc."
    private const val ING_DESTINATION_DOC_ID = "ing_bank_nv_2146"
    private const val DEFAULT_ING_HOLDER = "Jürgen Paul Westerveld"
    private const val DEFAULT_ING_IBAN = "NL43INGB0006372146"
    private const val DEFAULT_ING_BIC = "INGBLA2XXX"
    private const val RAIL_SEED_PREFS = "oistars_rail_seeds"
    private const val ING_SEED_PREFIX = "ing_nv_2146_iban_v3_seeded_"
    private val EMAIL_REGEX = Regex("^[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+$")
  }
}
