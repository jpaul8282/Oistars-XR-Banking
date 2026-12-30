package com.example.data.export

import android.content.Context
import com.example.data.local.ReceiptStorageManager
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.formatCents
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportPackStats(
  val transactionCount: Int,
  val receiptCount: Int,
  val missingReceiptCount: Int,
  val quarterLabel: String,
  val totalBytes: Long,
)

/**
 * Packs an accountant-ready quarterly ZIP archive containing:
 * - 01_ledger_<quarter>.csv (formula-injection escaped via CsvStatementExporter)
 * - 02_vat_summary_<quarter>.csv
 * - 03_vat_report_<quarter>.txt
 * - 04_manifest.json
 * - receipts/<safeRef>_<safeTxId>.jpg for each scoped transaction with an attached receipt file
 */
object AccountantExportPacker {

  private val SAFE_ENTRY_REGEX = Regex("[^A-Za-z0-9._-]")

  /** Produces a strict single-segment ZIP filename safe against path traversal / zip-slip. */
  fun sanitizeEntrySegment(raw: String, fallback: String = "item"): String {
    val cleaned = raw
      .replace("..", "_")
      .replace('/', '_')
      .replace('\\', '_')
      .replace(SAFE_ENTRY_REGEX, "_")
      .trim('.', '_', ' ')
      .take(48)
    return cleaned.ifEmpty { fallback }
  }

  fun suggestZipFileName(quarter: QuarterKey): String {
    val slug = sanitizeEntrySegment("${quarter.year}_Q${quarter.quarter}", "quarter")
    return "oistars_accountant_pack_$slug.zip"
  }

  fun buildVatSummaryCsv(summary: QuarterlyVatSummary, currency: CurrencyCode): String {
    val header = listOf(
      "Quarter",
      "VatCategory",
      "RatePercent",
      "TransactionCount",
      "GrossAmount",
      "EstimatedVat",
      "Currency",
    ).joinToString(",")
    return buildString {
      appendLine(header)
      summary.breakdowns.forEach { item ->
        val row = listOf(
          summary.quarter.label,
          item.category.label,
          item.category.ratePercent.toString(),
          item.transactionCount.toString(),
          formatDecimalCents(item.grossCents),
          formatDecimalCents(item.estimatedVatCents),
          currency.name,
        ).joinToString(",") { CsvStatementExporter.escapeCsvCell(it) }
        appendLine(row)
      }
      val totalRow = listOf(
        summary.quarter.label,
        "TOTAL",
        "",
        summary.totalTransactions.toString(),
        formatDecimalCents(summary.totalGrossCents),
        formatDecimalCents(summary.totalEstimatedVatCents),
        currency.name,
      ).joinToString(",") { CsvStatementExporter.escapeCsvCell(it) }
      appendLine(totalRow)
    }
  }

  fun buildVatReportText(
    summary: QuarterlyVatSummary,
    currency: CurrencyCode,
    companyName: String,
    receiptCount: Int,
    missingReceiptCount: Int,
    generatedUtc: String,
  ): String = buildString {
    appendLine("===================================================")
    appendLine("$companyName — Quarterly VAT Report")
    appendLine("Quarter: ${summary.quarter.label}")
    appendLine("Generated (UTC): $generatedUtc")
    appendLine("===================================================")
    appendLine()
    appendLine("Total Transactions : ${summary.totalTransactions}")
    appendLine("Manual Overrides   : ${summary.overrideCount}")
    appendLine("Gross Volume       : ${formatCents(summary.totalGrossCents, currency)}")
    appendLine("Estimated VAT      : ${formatCents(summary.totalEstimatedVatCents, currency)}")
    appendLine("Receipts Attached  : $receiptCount")
    if (missingReceiptCount > 0) {
      appendLine("Missing Receipts   : $missingReceiptCount")
    }
    appendLine()
    appendLine("Category Breakdown:")
    summary.breakdowns.forEach { item ->
      appendLine(
        "  - %-16s | %2d%% | %3d tx | Gross: %12s | VAT: %12s".format(
          Locale.US,
          item.category.label,
          item.category.ratePercent,
          item.transactionCount,
          formatCents(item.grossCents, currency),
          formatCents(item.estimatedVatCents, currency),
        ),
      )
    }
    appendLine()
    appendLine("Notes:")
    appendLine("  * VAT values are estimated from gross amounts using rate/(100+rate).")
    appendLine("  * CSV files neutralize leading formula trigger characters (=, +, -, @).")
    appendLine("  * Confirm all reverse-charge and exempt entries with your tax advisor.")
  }

  fun writePack(
    outputStream: OutputStream,
    transactions: List<BankTransaction>,
    quarter: QuarterKey,
    currency: CurrencyCode,
    companyName: String,
    receiptFilesByTxId: Map<String, File>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): ExportPackStats {
    val scoped = transactions.filter { VatClassifier.quarterFor(it, nowEpochMs) == quarter }
    val summary = VatClassifier.buildQuarterlySummary(scoped, quarter, nowEpochMs)
    val qSlug = sanitizeEntrySegment("${quarter.year}_Q${quarter.quarter}", "quarter")
    val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    val generatedUtc = utcFmt.format(Date(nowEpochMs))

    val includedReceipts = mutableListOf<Pair<String, File>>()
    var missingReceipts = 0
    scoped.forEach { tx ->
      val file = receiptFilesByTxId[tx.id]
      if (file != null && file.exists() && file.isFile) {
        val safeRef = sanitizeEntrySegment(tx.referenceCode, "tx")
        val safeId = sanitizeEntrySegment(tx.id, "id")
        val entryName = "receipts/${safeRef}_$safeId.jpg"
        includedReceipts += entryName to file
      } else if (!tx.receiptAttachmentId.isNullOrBlank()) {
        missingReceipts += 1
      }
    }

    val countingStream = CountingOutputStream(outputStream)
    ZipOutputStream(countingStream).use { zip ->
      // 1. Ledger CSV
      writeTextEntry(
        zip = zip,
        entryName = "01_ledger_$qSlug.csv",
        content = CsvStatementExporter.buildCsvContent(scoped),
      )
      // 2. VAT Summary CSV
      writeTextEntry(
        zip = zip,
        entryName = "02_vat_summary_$qSlug.csv",
        content = buildVatSummaryCsv(summary, currency),
      )
      // 3. Human-readable VAT Report
      writeTextEntry(
        zip = zip,
        entryName = "03_vat_report_$qSlug.txt",
        content = buildVatReportText(
          summary = summary,
          currency = currency,
          companyName = companyName,
          receiptCount = includedReceipts.size,
          missingReceiptCount = missingReceipts,
          generatedUtc = generatedUtc,
        ),
      )
      // 4. JSON Manifest
      val manifest = buildManifestJson(
        companyName = companyName,
        quarterLabel = quarter.label,
        generatedUtc = generatedUtc,
        transactionCount = scoped.size,
        receiptCount = includedReceipts.size,
        missingReceiptCount = missingReceipts,
        currencyCode = currency.name,
        totalGrossCents = summary.totalGrossCents,
        totalEstimatedVatCents = summary.totalEstimatedVatCents,
        receiptEntryNames = includedReceipts.map { it.first },
      )
      writeTextEntry(
        zip = zip,
        entryName = "04_manifest.json",
        content = manifest,
      )
      // 5. Receipt JPEGs
      includedReceipts.forEach { (entryName, file) ->
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
      }
    }

    return ExportPackStats(
      transactionCount = scoped.size,
      receiptCount = includedReceipts.size,
      missingReceiptCount = missingReceipts,
      quarterLabel = quarter.label,
      totalBytes = countingStream.bytesWritten,
    )
  }

  fun writePackForUser(
    context: Context,
    userId: String,
    outputStream: OutputStream,
    transactions: List<BankTransaction>,
    quarter: QuarterKey,
    currency: CurrencyCode,
    companyName: String,
  ): ExportPackStats {
    val receiptMap = mutableMapOf<String, File>()
    if (userId.isNotBlank()) {
      transactions.forEach { tx ->
        ReceiptStorageManager.existingReceiptFile(context, userId, tx.id)?.let { file ->
          receiptMap[tx.id] = file
        }
      }
    }
    return writePack(
      outputStream = outputStream,
      transactions = transactions,
      quarter = quarter,
      currency = currency,
      companyName = companyName,
      receiptFilesByTxId = receiptMap,
    )
  }

  /** Helper for unit tests to build an in-memory ZIP byte array. */
  fun buildPackBytes(
    transactions: List<BankTransaction>,
    quarter: QuarterKey,
    currency: CurrencyCode,
    companyName: String,
    receiptFilesByTxId: Map<String, File>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Pair<ByteArray, ExportPackStats> {
    val baos = ByteArrayOutputStream()
    val stats = writePack(
      outputStream = baos,
      transactions = transactions,
      quarter = quarter,
      currency = currency,
      companyName = companyName,
      receiptFilesByTxId = receiptFilesByTxId,
      nowEpochMs = nowEpochMs,
    )
    return baos.toByteArray() to stats
  }

  private fun writeTextEntry(zip: ZipOutputStream, entryName: String, content: String) {
    zip.putNextEntry(ZipEntry(entryName))
    zip.write(content.toByteArray(Charsets.UTF_8))
    zip.closeEntry()
  }

  private fun buildManifestJson(
    companyName: String,
    quarterLabel: String,
    generatedUtc: String,
    transactionCount: Int,
    receiptCount: Int,
    missingReceiptCount: Int,
    currencyCode: String,
    totalGrossCents: Long,
    totalEstimatedVatCents: Long,
    receiptEntryNames: List<String>,
  ): String {
    val receiptsJson = receiptEntryNames.joinToString(",\n    ") { "\"${escapeJson(it)}\"" }
    return """
      {
        "company": "${escapeJson(companyName)}",
        "quarter": "${escapeJson(quarterLabel)}",
        "generatedUtc": "${escapeJson(generatedUtc)}",
        "currency": "${escapeJson(currencyCode)}",
        "transactionCount": $transactionCount,
        "totalGrossCents": $totalGrossCents,
        "totalEstimatedVatCents": $totalEstimatedVatCents,
        "receiptCount": $receiptCount,
        "missingReceiptCount": $missingReceiptCount,
        "receiptFiles": [
          $receiptsJson
        ]
      }
    """.trimIndent()
  }

  private fun escapeJson(raw: String): String =
    raw.replace("\\", "\\\\")
      .replace("\"", "\\\"")
      .replace("\n", "\\n")
      .replace("\r", "\\r")
      .replace("\t", "\\t")

  private fun formatDecimalCents(cents: Long): String {
    val abs = kotlin.math.abs(cents)
    val sign = if (cents < 0L) "-" else ""
    return "$sign${abs / 100L}.${"%02d".format(Locale.US, abs % 100L)}"
  }

  private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
    var bytesWritten: Long = 0L
      private set

    override fun write(b: Int) {
      delegate.write(b)
      bytesWritten += 1
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
      delegate.write(b, off, len)
      bytesWritten += len
    }

    override fun flush() = delegate.flush()
    override fun close() = delegate.close()
  }
}
