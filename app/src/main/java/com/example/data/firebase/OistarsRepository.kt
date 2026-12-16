package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.local.CachedBalanceSnapshotEntity
import com.example.data.local.CachedPayoutAuditEntity
import com.example.data.local.KeystoreCryptoManager
import com.example.data.local.LocalCacheDao
import com.example.data.local.OistarsLocalDatabase
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.SpatialModePreference
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.VerificationStatus
import com.example.data.model.generateReferenceCode
import com.example.data.network.BillingBackendClient
import com.example.data.network.StripeRedirectResponse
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
    localCacheDao = OistarsLocalDatabase.getInstance(context.applicationContext).localCacheDao(),
    cryptoManager = KeystoreCryptoManager(),
    appContext = context.applicationContext,
  )

  fun isBackendConfigured(): Boolean = billingClient?.isConfigured() == true

  fun isStripeRedirectConfigured(): Boolean = billingClient?.isStripeRedirectAvailable() == true

  fun isCertificatePinningActive(): Boolean = billingClient?.isCertificatePinningActive() == true

  suspend fun clearLocalSensitiveCache(userId: String) {
    localCacheDao?.clearPayoutAuditsForUser(userId)
    localCacheDao?.clearBalanceSnapshotsForUser(userId)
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
            "businessEntity" to "Oistars Workspace",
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

  suspend fun createBankingBlock(
    blockName: String,
    blockType: BlockType,
    initialBalanceCents: Long,
    allocatedLimitCents: Long,
    currency: CurrencyCode,
    accentColorKey: AccentColorKey,
    spatialOrder: Long,
    spatialDepthDp: Long,
  ): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks"
    return try {
      val uid = requireUserId()
      val cleanName = blockName.trim().take(60)
      require(cleanName.isNotEmpty()) { "Block name is required." }
      require(initialBalanceCents in 0L..100_000_000_00L) { "Initial balance out of range." }
      require(allocatedLimitCents in 0L..100_000_000_00L) { "Allocated limit out of range." }
      val safeOrder = spatialOrder.coerceIn(0L, 1000L)
      val safeDepth = spatialDepthDp.coerceIn(0L, 400L)

      val docRef = db.collection("users").document(uid).collection("banking_blocks").document()
      docPath = docRef.path
      val payload =
        mapOf(
          "blockName" to cleanName,
          "blockType" to blockType.name,
          "balanceCents" to initialBalanceCents,
          "allocatedLimitCents" to allocatedLimitCents,
          "currency" to currency.name,
          "accentColorKey" to accentColorKey.name,
          "spatialOrder" to safeOrder,
          "spatialDepthDp" to safeDepth,
          "status" to BlockStatus.ACTIVE.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      docRef.set(payload).await()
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/banking_blocks/$blockId"
    return try {
      val uid = requireUserId()
      require(blockId.isNotBlank()) { "Block ID is required." }
      val cleanName = blockName.trim().take(60)
      require(cleanName.isNotEmpty()) { "Block name is required." }
      require(allocatedLimitCents in 0L..100_000_000_00L) { "Allocated limit out of range." }

      val docRef = db.collection("users").document(uid).collection("banking_blocks").document(blockId)
      docPath = docRef.path
      docRef.update(
        mapOf(
          "blockName" to cleanName,
          "blockType" to blockType.name,
          "allocatedLimitCents" to allocatedLimitCents,
          "currency" to currency.name,
          "accentColorKey" to accentColorKey.name,
          "spatialOrder" to spatialOrder.coerceIn(0L, 1000L),
          "spatialDepthDp" to spatialDepthDp.coerceIn(0L, 400L),
          "status" to status.name,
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations"
    return try {
      val uid = requireUserId()
      var cleanLabel = label.trim().take(60)
      var cleanInstitution = institutionName.trim().take(60)
      var cleanLast4 = accountLast4.trim().filter { it.isLetterOrDigit() }.takeLast(4)
      var cleanHint = routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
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
        "Do not store full PAN, CVC, IBAN, or secret keys. Enter only last 4 digits and a tokenized Stripe ID."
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

  suspend fun requestStripeConnectRedirect(accountEmail: String?): Result<StripeRedirectResponse> {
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
      val backend = billingClient?.takeIf { it.isStripeRedirectAvailable() }
        ?: throw IllegalStateException(
          "Configure STRIPE_BACKED_URL or OISTARS_BACKEND_URL in AI Studio Secrets to launch Stripe Connect.",
        )
      backend.requestStripeRedirectLink(accountEmail = cleanEmail)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Provisions the ING Bank N.V. SEPA payout destination once per user account using only
   * masked last-4 digits (`2146`) and routing code (`Route INGBLA2`) so full IBANs are never persisted.
   */
  suspend fun ensureDefaultIngPayoutDestination(): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$ING_DESTINATION_DOC_ID"
    return try {
      val uid = requireUserId()
      val prefs = appContext?.getSharedPreferences(RAIL_SEED_PREFS, Context.MODE_PRIVATE)
      val seedKey = "${ING_SEED_PREFIX}$uid"
      if (prefs?.getBoolean(seedKey, false) == true) {
        return Result.success(Unit)
      }

      val collRef = db.collection("users").document(uid).collection("payout_destinations")
      val docRef = collRef.document(ING_DESTINATION_DOC_ID)
      docPath = docRef.path

      val existingDocs = collRef.get().await()
      val alreadyPresent = existingDocs.documents.any { doc ->
        doc.id == ING_DESTINATION_DOC_ID ||
          (doc.getString("accountLast4") == "2146" &&
            doc.getString("institutionName")?.contains("ING", ignoreCase = true) == true)
      }

      if (!alreadyPresent) {
        val payload = mapOf(
          "label" to "ING Bank N.V. SEPA",
          "institutionName" to "ING Bank N.V.",
          "railType" to PayoutRailType.SEPA.name,
          "accountLast4" to "2146",
          "routingHint" to "Route INGBLA2",
          "currency" to CurrencyCode.EUR.name,
          "primaryDefault" to existingDocs.isEmpty,
          "verificationStatus" to VerificationStatus.VERIFIED.name,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        docRef.set(payload).await()
      }

      prefs?.edit()?.putBoolean(seedKey, true)?.apply()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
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
  ): Result<Unit> {
    var docPath = "users/unauthenticated/payout_destinations/$destinationId"
    return try {
      val uid = requireUserId()
      require(destinationId.isNotBlank()) { "Destination ID is required." }
      val cleanLabel = label.trim().take(60)
      val cleanInstitution = institutionName.trim().take(60)
      val cleanLast4 = accountLast4.trim().filter { it.isLetterOrDigit() }.takeLast(4)
      val cleanStripeExtId = stripeExternalAccountId?.trim()?.takeIf { it.isNotEmpty() }
      require(cleanLabel.length >= 2) { "Destination label must be at least 2 characters." }
      require(cleanInstitution.length >= 2) { "Institution name must be at least 2 characters." }
      require(cleanLast4.length == 4) { "Account last 4 must be 4 alphanumeric characters." }
      require(
        !SensitiveInputValidator.containsDisallowedSensitiveData(cleanLabel) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanInstitution) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(routingHint) &&
          !SensitiveInputValidator.containsDisallowedSensitiveData(cleanStripeExtId),
      ) {
        "Do not store full PAN, CVC, IBAN, or secret keys. Enter only last 4 digits and a masked hint."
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
          routingHint = routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() },
          currency = currency.name,
          primaryDefault = false,
        ).getOrThrow()
      }

      val docRef = db.collection("users").document(uid).collection("payout_destinations").document(destinationId)
      docPath = docRef.path
      val cleanHint = routingHint?.trim()?.take(32)?.takeIf { it.isNotEmpty() }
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
              "balanceCents" to (targetBlock.balanceCents + amountCents).coerceAtMost(100_000_000_00L),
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

  suspend fun updateTransactionNote(transactionId: String, note: String): Result<Unit> {
    var docPath = "users/unauthenticated/transactions/$transactionId"
    return try {
      val uid = requireUserId()
      require(transactionId.isNotBlank()) { "Transaction ID is required." }
      val cleanNote = note.trim().take(200)
      val docRef = db.collection("users").document(uid).collection("transactions").document(transactionId)
      docPath = docRef.path
      docRef.update(
        mapOf("note" to cleanNote, "updatedAt" to FieldValue.serverTimestamp()),
      ).await()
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
          "primaryDefault" to true,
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
          "label" to "ING Bank N.V. SEPA",
          "institutionName" to "ING Bank N.V.",
          "railType" to PayoutRailType.SEPA.name,
          "accountLast4" to "2146",
          "routingHint" to "Route INGBLA2",
          "currency" to CurrencyCode.EUR.name,
          "primaryDefault" to false,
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
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  fun Timestamp?.fallbackDateMillis(): Long = this?.toDate()?.time ?: System.currentTimeMillis()

  private companion object {
    const val ING_DESTINATION_DOC_ID = "ing_bank_nv_2146"
    const val RAIL_SEED_PREFS = "oistars_rail_seeds"
    const val ING_SEED_PREFIX = "ing_nv_2146_seeded_"
    val EMAIL_REGEX = Regex("^[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+$")
  }
}
