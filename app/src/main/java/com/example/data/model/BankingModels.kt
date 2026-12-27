package com.example.data.model

import java.math.BigInteger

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
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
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
  SEPA("SEPA / IBAN Instant", "Under 30 seconds"),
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
  val monthlySpendingCapCents: Long? = null,
  val alertThresholdPercent: Long = 80L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val blockTypeEnum: BlockType get() = BlockType.fromRaw(blockType)
  val statusEnum: BlockStatus get() = BlockStatus.fromRaw(status)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
  val accentEnum: AccentColorKey get() = AccentColorKey.fromRaw(accentColorKey)
}

enum class SpendingCapStatus(val label: String) {
  NO_CAP("No Cap"),
  HEALTHY("On Track"),
  WARNING("Near Cap"),
  EXCEEDED("Cap Exceeded"),
}

data class BlockSpendingHealth(
  val blockId: String,
  val blockName: String,
  val currency: CurrencyCode,
  val spentThisMonthCents: Long,
  val capCents: Long?,
  val thresholdPercent: Int,
  val utilizationFraction: Float,
  val utilizationPercent: Int,
  val status: SpendingCapStatus,
)

fun computeBlockSpendingHealth(
  block: BankingBlock,
  transactions: List<BankTransaction>,
  nowMs: Long = System.currentTimeMillis(),
): BlockSpendingHealth {
  val cap = block.monthlySpendingCapCents?.takeIf { it > 0L }
  val threshold = block.alertThresholdPercent.toInt().coerceIn(50, 100)
  val monthBounds = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
    timeInMillis = nowMs
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
  }
  val monthStartMs = monthBounds.timeInMillis
  monthBounds.add(Calendar.MONTH, 1)
  val monthEndMs = monthBounds.timeInMillis

  val spentThisMonthCents = transactions
    .filter { tx ->
      val isSpend = tx.txTypeEnum == TransactionType.PAYOUT ||
        tx.txTypeEnum == TransactionType.BILLING_SETTLEMENT
      val isActive = tx.statusEnum != TransactionStatus.CANCELLED
      val matchesBlock = tx.sourceBlockId == block.id ||
        (tx.sourceBlockId.isNullOrBlank() && tx.sourceBlockName == block.blockName)
      val txMs = tx.createdAt?.toDate()?.time
      val inCurrentMonth = txMs == null || (txMs in monthStartMs until monthEndMs)
      isSpend && isActive && matchesBlock && inCurrentMonth
    }
    .sumOf { it.amountCents }

  if (cap == null) {
    return BlockSpendingHealth(
      blockId = block.id,
      blockName = block.blockName,
      currency = block.currencyEnum,
      spentThisMonthCents = spentThisMonthCents,
      capCents = null,
      thresholdPercent = threshold,
      utilizationFraction = 0f,
      utilizationPercent = 0,
      status = SpendingCapStatus.NO_CAP,
    )
  }

  val rawPercent = (spentThisMonthCents.toDouble() / cap.toDouble()) * 100.0
  val status = when {
    spentThisMonthCents >= cap -> SpendingCapStatus.EXCEEDED
    rawPercent >= threshold -> SpendingCapStatus.WARNING
    else -> SpendingCapStatus.HEALTHY
  }
  return BlockSpendingHealth(
    blockId = block.id,
    blockName = block.blockName,
    currency = block.currencyEnum,
    spentThisMonthCents = spentThisMonthCents,
    capCents = cap,
    thresholdPercent = threshold,
    utilizationFraction = (spentThisMonthCents.toFloat() / cap.toFloat()).coerceIn(0f, 1f),
    utilizationPercent = rawPercent.toInt().coerceAtLeast(0),
    status = status,
  )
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
  val vatCategoryOverride: String? = null,
  val reconciledIngTxId: String? = null,
  val reconciledAtEpochMs: Long? = null,
  val receiptAttachmentId: String? = null,
  val receiptFileName: String? = null,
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

@Keep
data class IbanDetails(
  val accountHolderName: String,
  val iban: String,
  val bic: String? = null,
)

object IbanValidator {
  private val ibanFormatRegex = Regex("""^[A-Z]{2}\d{2}[A-Z0-9]{11,30}$""")
  private val bicFormatRegex = Regex("""^[A-Z]{4}[A-Z0-9]{4,7}$""")
  private val mod97 = BigInteger.valueOf(97L)

  fun normalizeIban(raw: String): String =
    raw.filterNot { it.isWhitespace() }.uppercase(Locale.US)

  fun normalizeBic(raw: String): String =
    raw.filterNot { it.isWhitespace() }.uppercase(Locale.US)

  fun isValidIban(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val clean = normalizeIban(raw)
    if (clean.length !in 15..34 || !ibanFormatRegex.matches(clean)) return false
    val rearranged = clean.substring(4) + clean.substring(0, 4)
    val numeric = buildString(rearranged.length * 2) {
      for (ch in rearranged) {
        when (ch) {
          in '0'..'9' -> append(ch)
          in 'A'..'Z' -> append((ch - 'A') + 10)
          else -> return false
        }
      }
    }
    return BigInteger(numeric).mod(mod97) == BigInteger.ONE
  }

  fun isValidBic(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val clean = normalizeBic(raw)
    return clean.length in 8..11 && bicFormatRegex.matches(clean)
  }

  fun formatIban(raw: String): String {
    val clean = normalizeIban(raw)
    return clean.chunked(4).joinToString(" ")
  }

  fun maskIban(raw: String): String {
    val clean = normalizeIban(raw)
    if (clean.length < 8) return "•••• ${clean.takeLast(4)}"
    return "${clean.take(4)} •••• •••• ${clean.takeLast(4)}"
  }

  fun buildMaskedRoutingHint(iban: String, bic: String?): String {
    val cleanIban = normalizeIban(iban)
    val cleanBic = bic?.let(::normalizeBic)?.takeIf { it.isNotEmpty() }
    val prefix = cleanIban.take(4)
    val last4 = cleanIban.takeLast(4)
    return if (cleanBic != null) {
      "$prefix••$last4 · BIC $cleanBic".take(32)
    } else {
      "IBAN $prefix••••$last4".take(32)
    }
  }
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

enum class ScheduleFrequency(val label: String, val intervalDays: Int) {
  DAILY("Daily", 1),
  WEEKLY("Weekly", 7),
  BIWEEKLY("Bi-Weekly", 14),
  MONTHLY("Monthly", 30);

  fun nextRunAfter(epochMs: Long): Long {
    val dayMs = 86_400_000L
    return epochMs + intervalDays * dayMs
  }

  companion object {
    fun fromRaw(raw: String?): ScheduleFrequency =
      entries.firstOrNull { it.name == raw } ?: MONTHLY
  }
}

enum class ScheduleStatus(val label: String) {
  ACTIVE("Active"),
  PAUSED("Paused");

  companion object {
    fun fromRaw(raw: String?): ScheduleStatus =
      entries.firstOrNull { it.name == raw } ?: ACTIVE
  }
}

enum class BeneficiaryRelationship(val label: String) {
  VENDOR("Vendor"),
  CONTRACTOR("Contractor"),
  INDIVIDUAL("Individual"),
  SELF("Own Account"),
  OTHER("Other");

  companion object {
    fun fromRaw(raw: String?): BeneficiaryRelationship =
      entries.firstOrNull { it.name == raw } ?: VENDOR
  }
}

@Keep
@IgnoreExtraProperties
data class ScheduledTransfer(
  @DocumentId val id: String = "",
  val title: String = "",
  val txType: String = TransactionType.PAYOUT.name,
  val amountCents: Long = 0L,
  val currency: String = CurrencyCode.USD.name,
  val frequency: String = ScheduleFrequency.MONTHLY.name,
  val sourceBlockId: String? = null,
  val sourceBlockName: String? = null,
  val targetBlockId: String? = null,
  val targetBlockName: String? = null,
  val destinationId: String? = null,
  val destinationLabel: String? = null,
  val beneficiaryName: String? = null,
  val category: String = "Recurring",
  val note: String? = null,
  val nextRunEpochMs: Long = 0L,
  val lastRunEpochMs: Long? = null,
  val status: String = ScheduleStatus.ACTIVE.name,
  val requiresApproval: Boolean = true,
  val autoExecuteEnabled: Boolean = false,
  val skippedCount: Long = 0L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val txTypeEnum: TransactionType get() = TransactionType.fromRaw(txType)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
  val frequencyEnum: ScheduleFrequency get() = ScheduleFrequency.fromRaw(frequency)
  val statusEnum: ScheduleStatus get() = ScheduleStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class Beneficiary(
  @DocumentId val id: String = "",
  val name: String = "",
  val relationship: String = BeneficiaryRelationship.VENDOR.name,
  val bankName: String = "",
  val railType: String = PayoutRailType.SEPA.name,
  val accountLast4: String = "0000",
  val routingHint: String? = null,
  val currency: String = CurrencyCode.EUR.name,
  val destinationId: String? = null,
  val defaultAmountCents: Long? = null,
  val trusted: Boolean = false,
  val notes: String? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val relationshipEnum: BeneficiaryRelationship get() = BeneficiaryRelationship.fromRaw(relationship)
  val railEnum: PayoutRailType get() = PayoutRailType.fromRaw(railType)
  val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
}

