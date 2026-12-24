package com.example.data.export

import com.example.data.model.BankTransaction
import com.example.data.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class VatCategory(
  val label: String,
  val ratePercent: Int,
) {
  STANDARD_21("VAT 21%", 21),
  REDUCED_9("VAT 9%", 9),
  ZERO_EXEMPT("0% Exempt", 0),
  REVERSE_CHARGE("Reverse Charge", 0),
  NON_VAT("Non-VAT", 0);

  /** Estimates included VAT cents from gross amountCents using rate/(100+rate). */
  fun estimateIncludedVatCents(grossCents: Long): Long {
    if (ratePercent <= 0 || grossCents <= 0L) return 0L
    val rate = BigDecimal.valueOf(ratePercent.toLong())
    val divisor = BigDecimal.valueOf(100L + ratePercent.toLong())
    return BigDecimal.valueOf(grossCents)
      .multiply(rate)
      .divide(divisor, 0, RoundingMode.HALF_UP)
      .longValueExact()
  }

  companion object {
    fun fromRaw(raw: String?): VatCategory? =
      raw?.trim()?.uppercase(Locale.US)?.let { name -> entries.firstOrNull { it.name == name } }
  }
}

data class QuarterKey(
  val year: Int,
  val quarter: Int,
) : Comparable<QuarterKey> {
  val label: String get() = "$year Q$quarter"

  override fun compareTo(other: QuarterKey): Int {
    val y = year.compareTo(other.year)
    return if (y != 0) y else quarter.compareTo(other.quarter)
  }

  companion object {
    fun fromEpochMs(epochMs: Long): QuarterKey {
      val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = epochMs
      }
      val year = cal.get(java.util.Calendar.YEAR)
      val quarter = (cal.get(java.util.Calendar.MONTH) / 3) + 1
      return QuarterKey(year, quarter)
    }
  }
}

data class VatCategorySummary(
  val category: VatCategory,
  val transactionCount: Int,
  val grossCents: Long,
  val estimatedVatCents: Long,
)

data class QuarterlyVatSummary(
  val quarter: QuarterKey,
  val totalTransactions: Int,
  val totalGrossCents: Long,
  val totalEstimatedVatCents: Long,
  val overrideCount: Int,
  val breakdowns: List<VatCategorySummary>,
)

object VatClassifier {
  fun isManuallyOverridden(tx: BankTransaction): Boolean =
    VatCategory.fromRaw(tx.vatCategoryOverride) != null

  fun inferVatCategory(tx: BankTransaction): VatCategory {
    VatCategory.fromRaw(tx.vatCategoryOverride)?.let { return it }
    if (tx.txTypeEnum == TransactionType.BLOCK_TRANSFER) return VatCategory.NON_VAT
    val haystack = "${tx.category} ${tx.title} ${tx.note.orEmpty()}".lowercase(Locale.US)
    return when {
      "non-vat" in haystack || "internal" in haystack || "deposit" in haystack && "retainer" !in haystack && "invoice" !in haystack && "revenue" !in haystack ->
        VatCategory.NON_VAT
      "reverse" in haystack || "rc " in haystack || "hosting" in haystack || "cloud" in haystack || "saas" in haystack || "aws" in haystack ->
        VatCategory.REVERSE_CHARGE
      "vat 9" in haystack || "9%" in haystack || "rail" in haystack || "transit" in haystack || "train" in haystack || "food" in haystack || "book" in haystack ->
        VatCategory.REDUCED_9
      "exempt" in haystack || "0%" in haystack || "tax" in haystack || "escrow" in haystack || "salary" in haystack || "payroll" in haystack ->
        VatCategory.ZERO_EXEMPT
      else -> VatCategory.STANDARD_21
    }
  }

  fun quarterFor(tx: BankTransaction, fallbackEpochMs: Long = System.currentTimeMillis()): QuarterKey {
    val epochMs = tx.createdAt?.toDate()?.time ?: fallbackEpochMs
    return QuarterKey.fromEpochMs(epochMs)
  }

  fun availableQuarters(
    transactions: List<BankTransaction>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): List<QuarterKey> {
    val current = QuarterKey.fromEpochMs(nowEpochMs)
    return (transactions.map { quarterFor(it, nowEpochMs) } + current)
      .distinct()
      .sortedDescending()
  }

  fun buildQuarterlySummary(
    transactions: List<BankTransaction>,
    quarter: QuarterKey,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): QuarterlyVatSummary {
    val scoped = transactions.filter { quarterFor(it, nowEpochMs) == quarter }
    val grouped = linkedMapOf<VatCategory, MutableList<BankTransaction>>()
    VatCategory.entries.forEach { grouped[it] = mutableListOf() }
    scoped.forEach { tx ->
      val cat = inferVatCategory(tx)
      grouped.getOrPut(cat) { mutableListOf() }.add(tx)
    }
    val breakdowns = grouped.map { (cat, list) ->
      val gross = list.sumOf { it.amountCents }
      val vat = list.sumOf { cat.estimateIncludedVatCents(it.amountCents) }
      VatCategorySummary(
        category = cat,
        transactionCount = list.size,
        grossCents = gross,
        estimatedVatCents = vat,
      )
    }
    return QuarterlyVatSummary(
      quarter = quarter,
      totalTransactions = scoped.size,
      totalGrossCents = scoped.sumOf { it.amountCents },
      totalEstimatedVatCents = breakdowns.sumOf { it.estimatedVatCents },
      overrideCount = scoped.count { isManuallyOverridden(it) },
      breakdowns = breakdowns,
    )
  }
}

object CsvStatementExporter {
  private val CSV_HEADER = listOf(
    "DateUTC",
    "Reference",
    "Title",
    "Type",
    "Status",
    "Amount",
    "Currency",
    "VatCategory",
    "EstimatedVat",
    "Category",
    "SourceBlock",
    "Destination",
    "Note",
  ).joinToString(",")

  fun buildCsvContent(transactions: List<BankTransaction>): String {
    val dateFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    return buildString {
      appendLine(CSV_HEADER)
      transactions.forEach { tx ->
        val vatCat = VatClassifier.inferVatCategory(tx)
        val vatCents = vatCat.estimateIncludedVatCents(tx.amountCents)
        val dateStr = tx.createdAt?.toDate()?.let(dateFmt::format) ?: dateFmt.format(Date())
        val row = listOf(
          dateStr,
          tx.referenceCode,
          tx.title,
          tx.txTypeEnum.label,
          tx.statusEnum.label,
          formatDecimalCents(tx.amountCents),
          tx.currencyEnum.name,
          vatCat.label,
          formatDecimalCents(vatCents),
          tx.category,
          tx.sourceBlockName.orEmpty(),
          tx.destinationLabel.orEmpty(),
          tx.note.orEmpty(),
        ).joinToString(",") { escapeCsvCell(it) }
        appendLine(row)
      }
    }
  }

  /**
   * RFC-4180 CSV escaping with formula-injection neutralization:
   * prefixes dangerous spreadsheet trigger characters (=, +, -, @, TAB, CR) with a single quote.
   */
  internal fun escapeCsvCell(raw: String): String {
    val sanitized = if (raw.isNotEmpty() && raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
      "'$raw"
    } else {
      raw
    }
    val needsQuotes = sanitized.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    return if (needsQuotes) {
      "\"${sanitized.replace("\"", "\"\"")}\""
    } else {
      sanitized
    }
  }

  private fun formatDecimalCents(cents: Long): String {
    val abs = kotlin.math.abs(cents)
    val sign = if (cents < 0L) "-" else ""
    return "$sign${abs / 100L}.${"%02d".format(Locale.US, abs % 100L)}"
  }
}
