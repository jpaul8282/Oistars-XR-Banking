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
}

object VatClassifier {
  fun inferVatCategory(tx: BankTransaction): VatCategory {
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
