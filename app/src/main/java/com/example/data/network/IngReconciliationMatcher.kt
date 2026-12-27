package com.example.data.network

import com.example.data.model.BankTransaction
import com.example.data.model.TransactionType
import java.util.Locale
import kotlin.math.abs

enum class ReconciliationMatchKind(val label: String) {
  REFERENCE_EXACT("Exact Reference"),
  AMOUNT_AND_DATE("Amount + Same Day"),
  AMOUNT_NEAR_DATE("Amount (±3 Days)"),
}

data class IngReconciliationCandidate(
  val ingTx: IngTransaction,
  val ledgerTx: BankTransaction,
  val confidencePercent: Int,
  val kind: ReconciliationMatchKind,
  val reason: String,
)

data class IngReconciliationPlan(
  val confirmedMatches: List<Pair<IngTransaction, BankTransaction>>,
  val suggestedMatches: List<IngReconciliationCandidate>,
  val unmatchedIng: List<IngTransaction>,
  val unmatchedLedger: List<BankTransaction>,
) {
  val totalMatchedCount: Int get() = confirmedMatches.size
  val hasReviewItems: Boolean get() = suggestedMatches.isNotEmpty() || unmatchedIng.isNotEmpty()
}

/**
 * Deterministic side-by-side matcher between ING Open Banking feed transactions
 * and local Oistars Vault ledger entries.
 */
object IngReconciliationMatcher {
  private const val DAY_MS = 86_400_000L
  private const val NEAR_WINDOW_DAYS = 3L

  fun buildPlan(
    ingTransactions: List<IngTransaction>,
    ledgerTransactions: List<BankTransaction>,
    accountCurrency: String? = null,
  ): IngReconciliationPlan {
    val relevantLedger = if (accountCurrency.isNullOrBlank()) {
      ledgerTransactions
    } else {
      val norm = accountCurrency.trim().uppercase(Locale.US)
      ledgerTransactions.filter { it.currency.equals(norm, ignoreCase = true) }
    }.filter { it.txTypeEnum != TransactionType.BLOCK_TRANSFER }

    val usedIngIds = mutableSetOf<String>()
    val usedLedgerIds = mutableSetOf<String>()
    val confirmed = mutableListOf<Pair<IngTransaction, BankTransaction>>()

    // Pass 1: Explicit persisted link or deterministic imported ID or exact remote payout ref
    for (ingTx in ingTransactions) {
      val importedId = "ing_${ingTx.transactionId.take(40)}"
      val e2e = ingTx.endToEndId.takeIf { it.isNotBlank() && !it.equals("Not Provided", ignoreCase = true) }
      val match = relevantLedger.firstOrNull { tx ->
        tx.id !in usedLedgerIds && (
          tx.reconciledIngTxId == ingTx.transactionId ||
            tx.id == importedId ||
            (e2e != null && tx.remotePayoutId.equals(e2e, ignoreCase = true))
          )
      }
      if (match != null) {
        usedIngIds += ingTx.transactionId
        usedLedgerIds += match.id
        confirmed += ingTx to match
      }
    }

    // Pass 2: Rank candidate suggestions for remaining unmatched rows
    val candidates = mutableListOf<IngReconciliationCandidate>()
    for (ingTx in ingTransactions) {
      if (ingTx.transactionId in usedIngIds) continue
      val ingAmountCents = abs(ingTx.transactionAmount.toCents())
      val ingCurrency = ingTx.transactionAmount.currency.uppercase(Locale.US)
      val ingDateMs = parseIsoTimestampOrNull(ingTx.bookingDate ?: ingTx.executionDateTime)?.time
      val ingRefTokens = extractRefTokens(ingTx)

      for (ledgerTx in relevantLedger) {
        if (ledgerTx.id in usedLedgerIds) continue
        if (!sameDirection(ingTx, ledgerTx)) continue
        if (!ledgerTx.currency.equals(ingCurrency, ignoreCase = true)) continue

        val ledgerDateMs = ledgerTx.createdAt?.toDate()?.time
        val ledgerRefNorm = ledgerTx.referenceCode.trim().uppercase(Locale.US)
        val exactRef = ingRefTokens.any { token ->
          token.length >= 4 && (
            ledgerRefNorm.contains(token) ||
              (ledgerTx.note?.uppercase(Locale.US)?.contains(token) == true)
            )
        }

        if (exactRef && ledgerTx.amountCents == ingAmountCents) {
          candidates += IngReconciliationCandidate(
            ingTx = ingTx,
            ledgerTx = ledgerTx,
            confidencePercent = 99,
            kind = ReconciliationMatchKind.REFERENCE_EXACT,
            reason = "Reference & exact amount match",
          )
          continue
        }

        if (ledgerTx.amountCents == ingAmountCents && ingDateMs != null && ledgerDateMs != null) {
          val dayDiff = abs(ingDateMs - ledgerDateMs) / DAY_MS
          if (dayDiff == 0L) {
            candidates += IngReconciliationCandidate(
              ingTx = ingTx,
              ledgerTx = ledgerTx,
              confidencePercent = 92,
              kind = ReconciliationMatchKind.AMOUNT_AND_DATE,
              reason = "Same amount and booking day",
            )
          } else if (dayDiff <= NEAR_WINDOW_DAYS) {
            candidates += IngReconciliationCandidate(
              ingTx = ingTx,
              ledgerTx = ledgerTx,
              confidencePercent = (86 - (dayDiff * 4).toInt()).coerceAtLeast(70),
              kind = ReconciliationMatchKind.AMOUNT_NEAR_DATE,
              reason = "Exact amount within $dayDiff day(s)",
            )
          }
        }
      }
    }

    // Greedily pick best non-overlapping match pairs
    val selectedSuggestions = mutableListOf<IngReconciliationCandidate>()
    for (candidate in candidates.sortedByDescending { it.confidencePercent }) {
      if (candidate.ingTx.transactionId in usedIngIds || candidate.ledgerTx.id in usedLedgerIds) continue
      usedIngIds += candidate.ingTx.transactionId
      usedLedgerIds += candidate.ledgerTx.id
      selectedSuggestions += candidate
    }

    val unmatchedIng = ingTransactions.filter { it.transactionId !in usedIngIds }
    val unmatchedLedger = relevantLedger.filter { it.id !in usedLedgerIds }

    return IngReconciliationPlan(
      confirmedMatches = confirmed,
      suggestedMatches = selectedSuggestions,
      unmatchedIng = unmatchedIng,
      unmatchedLedger = unmatchedLedger,
    )
  }

  private fun sameDirection(ingTx: IngTransaction, ledgerTx: BankTransaction): Boolean {
    return if (ingTx.transactionAmount.isDebit) {
      ledgerTx.txTypeEnum == TransactionType.PAYOUT || ledgerTx.txTypeEnum == TransactionType.BILLING_SETTLEMENT
    } else {
      ledgerTx.txTypeEnum == TransactionType.DEPOSIT
    }
  }

  private fun extractRefTokens(ingTx: IngTransaction): Set<String> = buildSet {
    ingTx.endToEndId
      .takeIf { it.isNotBlank() && !it.equals("Not Provided", ignoreCase = true) }
      ?.let { add(it.trim().uppercase(Locale.US)) }
    ingTx.remittanceInformationStructured?.reference
      ?.takeIf { it.isNotBlank() }
      ?.let { add(it.trim().uppercase(Locale.US)) }
    ingTx.remittanceInformationUnstructured
      ?.let { Regex("""[A-Z0-9]{2,6}-[A-Z0-9]{4,}""").findAll(it.uppercase(Locale.US)) }
      ?.forEach { add(it.value) }
    add(ingTx.transactionId.trim().uppercase(Locale.US))
  }
}
