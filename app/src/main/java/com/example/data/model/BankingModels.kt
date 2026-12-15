package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.util.Locale
import kotlin.random.Random

enum class CurrencyCode(val symbol: String, val displayLabel: String) {
  USD("$", "USD — US Dollar"),
  EUR("€", "EUR — Euro"),
  GBP("£", "GBP — British Pound");

  companion object {
    fun fromRaw(raw: String?): CurrencyCode =
      entries.firstOrNull { it.name == raw } ?: USD
  }
}

enum class BlockType(val label: String) {
  TREASURY("Treasury Core"),
  OPERATING("Operating Float"),
  PAYOUT_RESERVE("Payout Reserve"),
  YIELD("Yield Vault"),
  ESCROW("Escrow Lock");

  companion object {
    fun fromRaw(raw: String?): BlockType =
      entries.firstOrNull { it.name == raw } ?: OPERATING
  }
}

enum class BlockStatus(val label: String) {
  ACTIVE("Active"),
  LOCKED("Locked"),
  ARCHIVED("Archived");

  companion object {
    fun fromRaw(raw: String?): BlockStatus =
      entries.firstOrNull { it.name == raw } ?: ACTIVE
  }
}

enum class AccentColorKey(val label: String, val color: Color) {
  CYAN("Electric Cyan", ElectricCyan),
  GOLD("Vault Gold", VaultGold),
  EMERALD("Emerald Yield", EmeraldYield),
  VIOLET("Escrow Violet", VioletEscrow),
  CORAL("Coral Pulse", CoralAlert);

  companion object {
    fun fromRaw(raw: String?): AccentColorKey =
      entries.firstOrNull { it.name == raw } ?: CYAN
  }
}

enum class PayoutRailType(val label: String, val settlementEta: String) {
  ACH("ACH Bank Transfer", "1–2 business days"),
  WIRE("FedWire / SWIFT", "Same-day settlement"),
  SEPA("SEPA Instant", "Under 30 seconds"),
  STRIPE("Stripe Connect Payout", "Instant / 1–2 days"),
  INSTANT_CARD("Instant Debit Rail", "Real-time"),
  XR_LEDGER("XR Spatial Clearing", "Instant finality");

  companion object {
    fun fromRaw(raw: String?): PayoutRailType =
      entries.firstOrNull { it.name == raw } ?: ACH
  }
}

enum class VerificationStatus(val label: String) {
  VERIFIED("Verified"),
  PENDING("Pending Micro-Deposit");

  companion object {
    fun fromRaw(raw: String?): VerificationStatus =
      entries.firstOrNull { it.name == raw } ?: VERIFIED
  }
}

enum class TransactionType(val label: String) {
  PAYOUT("Payout"),
  DEPOSIT("Deposit"),
  BLOCK_TRANSFER("Block Transfer"),
  BILLING_SETTLEMENT("Billing Settlement");

  companion object {
    fun fromRaw(raw: String?): TransactionType =
      entries.firstOrNull { it.name == raw } ?: PAYOUT
  }
}

enum class TransactionStatus(val label: String) {
  PENDING("Pending"),
  COMPLETED("Completed"),
  CANCELLED("Cancelled");

  companion object {
    fun fromRaw(raw: String?): TransactionStatus =
      entries.firstOrNull { it.name == raw } ?: PENDING
  }
}

enum class SpatialModePreference(val label: String, val subtitle: String) {
  FULL_SPACE("Full Space XR", "Multi-panel spatial environment with Orbiters"),
  HOME_SPACE("Home Space", "Side-by-side spatial window"),
  OPENXR_HYBRID("OpenXR Hybrid", "3D depth blocks + spatial telemetry overlay");

  companion object {
    fun fromRaw(raw: String?): SpatialModePreference =
      entries.firstOrNull { it.name == raw } ?: FULL_SPACE
  }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val displayName: String = "",
  val email: String? = null,
  val businessEntity: String? = null,
  val preferredCurrency: String = CurrencyCode.USD.name,
  val spatialModeDefault: String = SpatialModePreference.FULL_SPACE.name,
  val spatialGridEnabled: Boolean = true,
  val biometricGateEnabled: Boolean = true,
  val payoutAlertsEnabled: Boolean = true,
  val autoApproveSmallPayouts: Boolean = false,
  val dailyPayoutLimitCents: Long = 2_500_000L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(preferredCurrency)
  val spatialModeEnum: SpatialModePreference get() = SpatialModePreference.fromRaw(spatialModeDefault)
}

@Keep
@IgnoreExtraProperties
data class BankingBlock(
  @DocumentId val id: String = "",
  val blockName: String = "",
  val blockType: String = BlockType.OPERATING.name,
  val balanceCents: Long = 0L,
  val allocatedLimitCents: Long = 0L,
  val currency: String = CurrencyCode.USD.name,
  val accentColorKey: String = AccentColorKey.CYAN.name,
  val spatialOrder: Long = 0L,
  val spatialDepthDp: Long = 40L,
  val status: String = BlockStatus.ACTIVE.name,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val blockTypeEnum: BlockType get() = BlockType.fromRaw(blockType)
  val statusEnum: BlockStatus get() = BlockStatus.fromRaw(status)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
  val accentEnum: AccentColorKey get() = AccentColorKey.fromRaw(accentColorKey)
}

@Keep
@IgnoreExtraProperties
data class PayoutDestination(
  @DocumentId val id: String = "",
  val label: String = "",
  val institutionName: String = "",
  val railType: String = PayoutRailType.ACH.name,
  val accountLast4: String = "0000",
  val routingHint: String? = null,
  val stripeExternalAccountId: String? = null,
  val currency: String = CurrencyCode.USD.name,
  val primaryDefault: Boolean = false,
  val verificationStatus: String = VerificationStatus.VERIFIED.name,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val railEnum: PayoutRailType get() = PayoutRailType.fromRaw(railType)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
  val verificationEnum: VerificationStatus get() = VerificationStatus.fromRaw(verificationStatus)
  val isStripeLinked: Boolean get() = railEnum == PayoutRailType.STRIPE || !stripeExternalAccountId.isNullOrBlank()
}

@Keep
@IgnoreExtraProperties
data class BankTransaction(
  @DocumentId val id: String = "",
  val title: String = "",
  val txType: String = TransactionType.PAYOUT.name,
  val amountCents: Long = 0L,
  val currency: String = CurrencyCode.USD.name,
  val sourceBlockId: String? = null,
  val sourceBlockName: String? = null,
  val destinationId: String? = null,
  val destinationLabel: String? = null,
  val category: String = "General",
  val note: String? = null,
  val status: String = TransactionStatus.COMPLETED.name,
  val referenceCode: String = "",
  val remotePayoutId: String? = null,
  val idempotencyKey: String? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val txTypeEnum: TransactionType get() = TransactionType.fromRaw(txType)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
  val statusEnum: TransactionStatus get() = TransactionStatus.fromRaw(status)
}

object SensitiveInputValidator {
  private val panPattern = Regex("""(?:\d[ -]*?){13,19}""")
  private val ibanPattern = Regex("""\b[A-Z]{2}\d{2}[A-Z0-9]{11,30}\b""")
  private val stripeSecretPattern = Regex("""\b(?:sk|rk|whsec)_(?:live|test)_[A-Za-z0-9]+\b""")
  private val stripeExternalAccountPattern = Regex("""^(?:ba|card|acct)_[A-Za-z0-9_]{6,58}$""")
  private val stripeBankTokenPattern = Regex("""^(?:btok|tok)_[A-Za-z0-9_]{6,58}$""")

  fun containsDisallowedSensitiveData(input: String?): Boolean {
    if (input.isNullOrBlank()) return false
    val normalized = input.trim().uppercase(Locale.US)
    return panPattern.containsMatchIn(input) ||
      ibanPattern.containsMatchIn(normalized) ||
      stripeSecretPattern.containsMatchIn(input)
  }

  fun isValidStripeExternalAccountId(input: String?): Boolean =
    !input.isNullOrBlank() && stripeExternalAccountPattern.matches(input.trim())

  fun isValidStripeBankToken(input: String?): Boolean =
    !input.isNullOrBlank() && stripeBankTokenPattern.matches(input.trim())
}

fun formatCents(cents: Long, currencyCode: CurrencyCode = CurrencyCode.USD): String {
  val locale = when (currencyCode) {
    CurrencyCode.USD -> Locale.US
    CurrencyCode.EUR -> Locale.GERMANY
    CurrencyCode.GBP -> Locale.UK
  }
  val formatter = NumberFormat.getCurrencyInstance(locale)
  return formatter.format(cents / 100.0)
}

fun generateReferenceCode(): String {
  val digits = Random.nextInt(10000, 99999)
  return "OBX-$digits"
}
