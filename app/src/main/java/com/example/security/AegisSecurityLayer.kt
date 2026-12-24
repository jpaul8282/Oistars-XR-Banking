package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import com.example.auth.BiometricAuthManager
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.PayoutDestination
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.VerificationStatus
import com.example.data.network.FxRatesSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

enum class AegisDecision(val label: String) {
  ALLOW("Allowed"),
  CHALLENGE("Step-Up Required"),
  BLOCK("Blocked by AEGIS"),
}

enum class AegisPostureLevel(val label: String) {
  FORTRESS("AEGIS FORTRESS"),
  GUARDED("AEGIS GUARDED"),
  ELEVATED_RISK("AEGIS ELEVATED"),
}

data class AegisControlCheck(
  val name: String,
  val passed: Boolean,
  val detail: String,
)

data class AegisPosture(
  val score: Int,
  val level: AegisPostureLevel,
  val checks: List<AegisControlCheck>,
)

data class AegisVerdict(
  val decision: AegisDecision,
  val riskScore: Int,
  val reasons: List<String>,
  val actionId: String = UUID.randomUUID().toString(),
)

data class AegisSecurityEvent(
  val id: String,
  val timestampMs: Long,
  val actionType: String,
  val decision: AegisDecision,
  val riskScore: Int,
  val summary: String,
  val chainHash: String,
)

/**
 * AEGIS (Adaptive Executive Guard & Intelligence Security) Layer for Oistars XR.
 *
 * Enforces runtime privacy/DLP shielding, transaction anomaly & velocity evaluation,
 * device integrity posture scoring, and tamper-evident SHA-256 chained audit logging
 * without ever transmitting or logging sensitive credentials or PII.
 */
object AegisSecurityLayer {

  private const val MAX_AUDIT_EVENTS = 25
  private const val BURST_WINDOW_MS = 5 * 60 * 1000L
  private const val DAY_WINDOW_MS = 24 * 60 * 60 * 1000L
  const val LARGE_FX_TRANSFER_EUR_CENTS = 50_000L // €500.00 equivalent

  private val unsafeMarkupOrScriptPattern = Regex(
    """<\s*script|javascript:|data:text/html|\bon\w+\s*=|http://(?!10\.0\.2\.2|localhost|127\.0\.0\.1)""",
    RegexOption.IGNORE_CASE,
  )

  private val _events = MutableStateFlow<List<AegisSecurityEvent>>(emptyList())
  val events: StateFlow<List<AegisSecurityEvent>> = _events.asStateFlow()

  private var lastChainHash: String = "0".repeat(64)

  fun assessDeviceIntegrity(
    context: Context,
    biometricGateEnabled: Boolean,
    isBackendConfigured: Boolean,
    isCertificatePinningActive: Boolean,
  ): AegisPosture {
    val appInfo = context.applicationContext.applicationInfo
    val backupDisabled = (appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) == 0
    val biometricReady = BiometricAuthManager.checkCapability(context).isAvailable

    val checks = listOf(
      AegisControlCheck(
        name = "Biometric Hardware Gate",
        passed = biometricGateEnabled && biometricReady,
        detail = if (biometricGateEnabled && biometricReady) {
          "BiometricPrompt strong lock active"
        } else if (!biometricGateEnabled) {
          "Biometric vault gate disabled in settings"
        } else {
          "No device screen lock or biometric enrolled"
        },
      ),
      AegisControlCheck(
        name = "Cloud Backup Isolation",
        passed = backupDisabled,
        detail = if (backupDisabled) "allowBackup=false enforced" else "Backup flag active",
      ),
      AegisControlCheck(
        name = "DLP & Credential Shield",
        passed = true,
        detail = "PAN, IBAN, Stripe secret & XSS guards active",
      ),
      AegisControlCheck(
        name = "Keystore AES-256-GCM",
        passed = true,
        detail = "Hardware-backed Keystore cipher protects Room receipts",
      ),
      AegisControlCheck(
        name = "Gateway Transport Pinning",
        passed = !isBackendConfigured || isCertificatePinningActive,
        detail = when {
          !isBackendConfigured -> "Local Firestore owner-only transport active"
          isCertificatePinningActive -> "SHA-256 rotation pins enforced over HTTPS"
          else -> "HTTPS active; configure rotation pins for strict pinning"
        },
      ),
    )

    val score = buildScore(checks)
    val level = when {
      score >= 90 -> AegisPostureLevel.FORTRESS
      score >= 70 -> AegisPostureLevel.GUARDED
      else -> AegisPostureLevel.ELEVATED_RISK
    }
    return AegisPosture(score = score, level = level, checks = checks)
  }

  private fun buildScore(checks: List<AegisControlCheck>): Int {
    if (checks.isEmpty()) return 0
    val passedCount = checks.count { it.passed }
    return ((passedCount * 100.0) / checks.size).toInt().coerceIn(0, 100)
  }

  fun evaluateTransaction(
    title: String,
    txType: TransactionType,
    amountCents: Long,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock?,
    destination: PayoutDestination?,
    note: String?,
    recentTransactions: List<BankTransaction>,
    dailyPayoutLimitCents: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
    fxRatesSnapshot: FxRatesSnapshot? = null,
  ): AegisVerdict {
    val reasons = mutableListOf<String>()
    var riskScore = 5
    var hardBlock = false
    var forceChallenge = false

    // 1. Data-Loss Prevention & Injection Shield
    val textFields = listOfNotNull(title, note, destination?.label, destination?.routingHint)
    if (textFields.any { SensitiveInputValidator.containsDisallowedSensitiveData(it) }) {
      hardBlock = true
      riskScore += 95
      reasons += "Sensitive PAN, IBAN, or Stripe secret pattern blocked by AEGIS DLP."
    }
    if (textFields.any { unsafeMarkupOrScriptPattern.containsMatchIn(it) }) {
      hardBlock = true
      riskScore += 80
      reasons += "Unsafe script or unencrypted URL payload rejected by AEGIS."
    }

    // 2. Block Status & Balance Integrity Guard
    if (sourceBlock != null && sourceBlock.statusEnum == BlockStatus.LOCKED &&
      txType != TransactionType.DEPOSIT
    ) {
      hardBlock = true
      riskScore += 60
      reasons += "Source block \"${sourceBlock.blockName}\" is LOCKED against outflows."
    }
    if (targetBlock != null && targetBlock.statusEnum == BlockStatus.LOCKED) {
      hardBlock = true
      riskScore += 50
      reasons += "Target block \"${targetBlock.blockName}\" is LOCKED."
    }

    // 3. Outgoing Daily Cap & Concentration Anomaly
    val isOutflow = txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT
    if (isOutflow) {
      val outgoingLast24h = recentTransactions
        .filter { tx ->
          (tx.txTypeEnum == TransactionType.PAYOUT || tx.txTypeEnum == TransactionType.BILLING_SETTLEMENT) &&
            tx.statusEnum != TransactionStatus.CANCELLED &&
            (tx.createdAt?.toDate()?.time ?: nowEpochMs) >= (nowEpochMs - DAY_WINDOW_MS)
        }
        .sumOf { it.amountCents }

      if (dailyPayoutLimitCents > 0L && (outgoingLast24h + amountCents) > dailyPayoutLimitCents) {
        hardBlock = true
        riskScore += 75
        reasons += "24h cumulative outflows would exceed your configured daily payout limit."
      } else if (dailyPayoutLimitCents > 0L && amountCents >= (dailyPayoutLimitCents * 0.75)) {
        riskScore += 40
        reasons += "High-value outflow exceeds 75% of daily authorization cap."
      }

      // 4. Rapid-Fire Velocity Burst Anomaly
      val burstCount = recentTransactions.count { tx ->
        (tx.txTypeEnum == TransactionType.PAYOUT || tx.txTypeEnum == TransactionType.BILLING_SETTLEMENT) &&
          (tx.createdAt?.toDate()?.time ?: nowEpochMs) >= (nowEpochMs - BURST_WINDOW_MS)
      }
      if (burstCount >= 3) {
        riskScore += 35
        reasons += "Velocity spike detected ($burstCount outgoing payouts in 5 minutes)."
      }

      // 5. Unverified Destination Rail Check
      if (destination != null && destination.verificationEnum != VerificationStatus.VERIFIED) {
        riskScore += 30
        reasons += "Payout destination \"${destination.label}\" is pending verification."
      }
    }

    // 6. Cross-Currency FX Block Transfer Biometric Step-Up (> €500 equivalent)
    val isCrossCurrencyTransfer = txType == TransactionType.BLOCK_TRANSFER &&
      sourceBlock != null &&
      targetBlock != null &&
      sourceBlock.currencyEnum != targetBlock.currencyEnum
    if (isCrossCurrencyTransfer) {
      val srcCode = sourceBlock.currencyEnum.name
      val eurEquivalentCents = if (srcCode == "EUR") {
        amountCents
      } else {
        fxRatesSnapshot?.convertBetweenCents(amountCents, srcCode, "EUR")
      }
      if (eurEquivalentCents == null || eurEquivalentCents > LARGE_FX_TRANSFER_EUR_CENTS) {
        forceChallenge = true
        riskScore += 35
        reasons += if (eurEquivalentCents == null) {
          "Cross-currency FX transfer ($srcCode→${targetBlock.currencyEnum.name}) cannot verify €500 threshold — biometric step-up required."
        } else {
          val eurFormatted = String.format(Locale.US, "€%.2f", eurEquivalentCents / 100.0)
          "Cross-currency FX transfer ($eurFormatted) exceeds €500.00 threshold — biometric step-up required."
        }
      }
    }

    val boundedScore = riskScore.coerceIn(0, 100)
    val decision = when {
      hardBlock -> AegisDecision.BLOCK
      forceChallenge || boundedScore >= 35 || isOutflow -> AegisDecision.CHALLENGE
      else -> AegisDecision.ALLOW
    }
    if (reasons.isEmpty()) {
      reasons += "Passed AEGIS DLP, block status, and velocity checks."
    }

    return AegisVerdict(
      decision = decision,
      riskScore = boundedScore,
      reasons = reasons,
    )
  }

  @Synchronized
  fun recordVerdict(
    actionType: String,
    verdict: AegisVerdict,
    summary: String,
    timestampMs: Long = System.currentTimeMillis(),
  ): AegisSecurityEvent {
    val sanitizedSummary = summary.replace(Regex("[\r\n]+"), " ").take(90)
    val payloadToHash = "$lastChainHash|$timestampMs|$actionType|${verdict.decision.name}|${verdict.riskScore}|$sanitizedSummary"
    val nextHash = sha256Hex(payloadToHash)
    lastChainHash = nextHash

    val event = AegisSecurityEvent(
      id = verdict.actionId,
      timestampMs = timestampMs,
      actionType = actionType,
      decision = verdict.decision,
      riskScore = verdict.riskScore,
      summary = sanitizedSummary,
      chainHash = nextHash,
    )
    _events.value = (listOf(event) + _events.value).take(MAX_AUDIT_EVENTS)
    return event
  }

  @Synchronized
  fun clearEvents() {
    _events.value = emptyList()
    lastChainHash = "0".repeat(64)
  }

  internal fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(Locale.US, byte) }
  }
}
