package com.example.security

import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class StatementMonthOption(
  val year: Int,
  val month: Int, // 0-indexed Calendar month (0 = January .. 11 = December)
  val label: String,
  val fileSlug: String,
  val txCount: Int,
)

data class MonthlyStatementSummary(
  val month: StatementMonthOption,
  val accountHolder: String,
  val businessEntity: String,
  val accountEmail: String,
  val currency: CurrencyCode,
  val transactions: List<BankTransaction>,
  val blocks: List<BankingBlock>,
  val totalInflowCents: Long,
  val totalOutflowCents: Long,
  val totalTransferCents: Long,
  val netFlowCents: Long,
  val totalVaultBalanceCents: Long,
  val integritySha256: String,
)

/**
 * Generates standards-compliant ISO 32000-1 (PDF 1.6) monthly transaction statements
 * encrypted with the Standard Security Handler (/V 4 /R 4 /CFM /AESV2 — AES-128-CBC).
 *
 * All PDF content streams and document metadata strings are encrypted in memory before
 * streaming directly to the Storage Access Framework output stream so unencrypted PDFs
 * are never persisted to device storage.
 */
object EncryptedPdfStatementGenerator {

  private const val PAGE_WIDTH = 595
  private const val PAGE_HEIGHT = 842
  private const val MARGIN_X = 40
  private const val DEFAULT_PERMISSIONS = -1028 // Print + copy allowed, edits locked

  private val PDF_PADDING = byteArrayOf(
    0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
    0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
    0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
    0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A,
  )

  private val AES_SALT = byteArrayOf(0x73, 0x41, 0x6C, 0x54) // "sAlT"

  fun availableMonths(
    transactions: List<BankTransaction>,
    nowEpochMs: Long = System.currentTimeMillis(),
    trailingCount: Int = 6,
  ): List<StatementMonthOption> {
    val labelFmt = SimpleDateFormat("MMM yyyy", Locale.US)
    val monthCounts = mutableMapOf<Pair<Int, Int>, Int>()
    val cal = Calendar.getInstance()

    transactions.forEach { tx ->
      cal.timeInMillis = tx.createdAt?.toDate()?.time ?: nowEpochMs
      val key = cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
      monthCounts[key] = (monthCounts[key] ?: 0) + 1
    }

    val keys = linkedSetOf<Pair<Int, Int>>()
    for (offset in 0 until trailingCount) {
      val c = Calendar.getInstance().apply {
        timeInMillis = nowEpochMs
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, -offset)
      }
      keys += c.get(Calendar.YEAR) to c.get(Calendar.MONTH)
    }
    monthCounts.keys
      .sortedWith(compareByDescending<Pair<Int, Int>> { it.first }.thenByDescending { it.second })
      .forEach { keys += it }

    return keys
      .sortedWith(compareByDescending<Pair<Int, Int>> { it.first }.thenByDescending { it.second })
      .map { (year, month) ->
        val c = Calendar.getInstance().apply {
          set(Calendar.YEAR, year)
          set(Calendar.MONTH, month)
          set(Calendar.DAY_OF_MONTH, 1)
        }
        StatementMonthOption(
          year = year,
          month = month,
          label = labelFmt.format(c.time),
          fileSlug = String.format(Locale.US, "%04d-%02d", year, month + 1),
          txCount = monthCounts[year to month] ?: 0,
        )
      }
  }

  fun buildMonthlySummary(
    monthOption: StatementMonthOption,
    accountHolder: String,
    businessEntity: String?,
    accountEmail: String?,
    currency: CurrencyCode,
    transactions: List<BankTransaction>,
    blocks: List<BankingBlock>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): MonthlyStatementSummary {
    val cal = Calendar.getInstance()
    val monthlyTxs = transactions
      .filter { tx ->
        cal.timeInMillis = tx.createdAt?.toDate()?.time ?: nowEpochMs
        cal.get(Calendar.YEAR) == monthOption.year && cal.get(Calendar.MONTH) == monthOption.month
      }
      .sortedByDescending { it.createdAt?.toDate()?.time ?: nowEpochMs }

    val inflow = monthlyTxs
      .filter { it.txTypeEnum == TransactionType.DEPOSIT && it.statusEnum != TransactionStatus.CANCELLED }
      .sumOf { it.amountCents }
    val outflow = monthlyTxs
      .filter {
        (it.txTypeEnum == TransactionType.PAYOUT || it.txTypeEnum == TransactionType.BILLING_SETTLEMENT) &&
          it.statusEnum != TransactionStatus.CANCELLED
      }
      .sumOf { it.amountCents }
    val transfers = monthlyTxs
      .filter { it.txTypeEnum == TransactionType.BLOCK_TRANSFER && it.statusEnum != TransactionStatus.CANCELLED }
      .sumOf { it.amountCents }
    val vaultBalance = blocks.sumOf { it.balanceCents }

    val canonicalDigestInput = buildString {
      append(monthOption.fileSlug).append('|')
      append(accountHolder).append('|')
      append(inflow).append('|').append(outflow).append('|').append(vaultBalance)
      monthlyTxs.forEach { tx ->
        append('|').append(tx.referenceCode).append(':').append(tx.amountCents).append(':').append(tx.status)
      }
    }
    val sha = sha256Hex(canonicalDigestInput)

    return MonthlyStatementSummary(
      month = monthOption,
      accountHolder = accountHolder.ifBlank { "Oistars Member" },
      businessEntity = businessEntity?.takeIf { it.isNotBlank() } ?: "Oistars Spatial Treasury",
      accountEmail = accountEmail?.takeIf { it.isNotBlank() } ?: "Verified Google Account",
      currency = currency,
      transactions = monthlyTxs,
      blocks = blocks,
      totalInflowCents = inflow,
      totalOutflowCents = outflow,
      totalTransferCents = transfers,
      netFlowCents = inflow - outflow,
      totalVaultBalanceCents = vaultBalance,
      integritySha256 = sha,
    )
  }

  fun writeEncryptedStatementPdf(
    summary: MonthlyStatementSummary,
    userPassword: String,
    output: OutputStream,
    generatedEpochMs: Long = System.currentTimeMillis(),
  ) {
    val pdfBytes = generateEncryptedStatementBytes(
      summary = summary,
      userPassword = userPassword,
      generatedEpochMs = generatedEpochMs,
    )
    output.write(pdfBytes)
    output.flush()
  }

  fun generateEncryptedStatementBytes(
    summary: MonthlyStatementSummary,
    userPassword: String,
    generatedEpochMs: Long = System.currentTimeMillis(),
  ): ByteArray {
    require(userPassword.length >= 6) {
      "Statement encryption password must be at least 6 characters."
    }

    val random = SecureRandom()
    val ownerPassword = ByteArray(32).also { random.nextBytes(it) }
    val fileId = ByteArray(16).also { random.nextBytes(it) }
    val userPassBytes = userPassword.toByteArray(Charsets.UTF_8)

    val oValue = computeOValue(ownerPassword, userPassBytes)
    val encKey = computeEncryptionKey(userPassBytes, oValue, DEFAULT_PERMISSIONS, fileId)
    val uValue = computeUValue(encKey, fileId)

    val pageStreams = buildStatementPageStreams(summary, generatedEpochMs)
    val pageCount = pageStreams.size

    // PDF object layout:
    // 1: Catalog
    // 2: Pages
    // 3: Font /F1 (Helvetica)
    // 4: Font /F2 (Helvetica-Bold)
    // 5: Font /F3 (Courier)
    // 6: Info
    // 7: Encrypt
    // For each page i in 0 until pageCount:
    //   obj (8 + i*2): Page
    //   obj (9 + i*2): Content stream (AES-128 encrypted)

    val infoObjNum = 6
    val encryptObjNum = 7
    val firstPageObjNum = 8
    val totalObjects = 7 + pageCount * 2

    val out = ByteArrayOutputStream()
    out.write("%PDF-1.6\n%\u00E2\u00E3\u00CF\u00D3\n".toByteArray(Charsets.ISO_8859_1))

    val offsets = LongArray(totalObjects + 1)

    fun startObject(num: Int) {
      offsets[num] = out.size().toLong()
      out.write("$num 0 obj\n".toByteArray(Charsets.US_ASCII))
    }

    fun endObject() {
      out.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
    }

    val kidsRefs = (0 until pageCount).joinToString(" ") { idx -> "${firstPageObjNum + idx * 2} 0 R" }

    // 1: Catalog
    startObject(1)
    out.write("<< /Type /Catalog /Pages 2 0 R >>".toByteArray(Charsets.US_ASCII))
    endObject()

    // 2: Pages
    startObject(2)
    out.write("<< /Type /Pages /Kids [ $kidsRefs ] /Count $pageCount >>".toByteArray(Charsets.US_ASCII))
    endObject()

    // 3..5: Standard Base-14 Fonts with WinAnsiEncoding
    startObject(3)
    out.write("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>".toByteArray(Charsets.US_ASCII))
    endObject()

    startObject(4)
    out.write("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>".toByteArray(Charsets.US_ASCII))
    endObject()

    startObject(5)
    out.write("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>".toByteArray(Charsets.US_ASCII))
    endObject()

    // 6: Info (strings encrypted via Algorithm 1 AES-128-CBC)
    startObject(infoObjNum)
    val encTitle = encryptAesV2(infoObjNum, 0, encKey, "Oistars XR Statement ${summary.month.label}".toByteArray(Charsets.UTF_8), random).toHexString()
    val encAuthor = encryptAesV2(infoObjNum, 0, encKey, summary.businessEntity.toByteArray(Charsets.UTF_8), random).toHexString()
    val encSubject = encryptAesV2(infoObjNum, 0, encKey, "Encrypted Monthly Financial Ledger".toByteArray(Charsets.UTF_8), random).toHexString()
    val encCreator = encryptAesV2(infoObjNum, 0, encKey, "Oistars XR AEGIS PDF Engine".toByteArray(Charsets.UTF_8), random).toHexString()
    out.write(
      "<< /Title <$encTitle> /Author <$encAuthor> /Subject <$encSubject> /Creator <$encCreator> >>"
        .toByteArray(Charsets.US_ASCII),
    )
    endObject()

    // 7: Encrypt dictionary (never encrypted itself)
    startObject(encryptObjNum)
    out.write(
      (
        "<< /Filter /Standard /V 4 /R 4 /Length 128 " +
          "/CF << /StdCF << /AuthEvent /DocOpen /CFM /AESV2 /Length 16 >> >> " +
          "/StmF /StdCF /StrF /StdCF " +
          "/O <${oValue.toHexString()}> /U <${uValue.toHexString()}> /P $DEFAULT_PERMISSIONS >>"
        ).toByteArray(Charsets.US_ASCII),
    )
    endObject()

    // Pages + Encrypted Content Streams
    pageStreams.forEachIndexed { idx, plainStream ->
      val pageObjNum = firstPageObjNum + idx * 2
      val contentObjNum = pageObjNum + 1

      startObject(pageObjNum)
      out.write(
        (
          "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT] " +
            "/Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> " +
            "/Contents $contentObjNum 0 R >>"
          ).toByteArray(Charsets.US_ASCII),
      )
      endObject()

      val encryptedStream = encryptAesV2(contentObjNum, 0, encKey, plainStream, random)
      startObject(contentObjNum)
      out.write("<< /Length ${encryptedStream.size} >>\nstream\n".toByteArray(Charsets.US_ASCII))
      out.write(encryptedStream)
      out.write("\nendstream".toByteArray(Charsets.US_ASCII))
      endObject()
    }

    val xrefOffset = out.size().toLong()
    out.write("xref\n0 ${totalObjects + 1}\n".toByteArray(Charsets.US_ASCII))
    out.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
    for (i in 1..totalObjects) {
      out.write(String.format(Locale.US, "%010d 00000 n \n", offsets[i]).toByteArray(Charsets.US_ASCII))
    }

    val fileIdHex = fileId.toHexString()
    out.write(
      (
        "trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R /Info $infoObjNum 0 R " +
          "/Encrypt $encryptObjNum 0 R /ID [<$fileIdHex><$fileIdHex>] >>\n" +
          "startxref\n$xrefOffset\n%%EOF\n"
        ).toByteArray(Charsets.US_ASCII),
    )

    return out.toByteArray()
  }

  private fun buildStatementPageStreams(
    summary: MonthlyStatementSummary,
    generatedEpochMs: Long,
  ): List<ByteArray> {
    val utcFmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    val rowDateFmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)

    val pages = mutableListOf<ByteArray>()
    val firstPageRows = 22
    val continuationRows = 36

    val chunks = if (summary.transactions.isEmpty()) {
      listOf(emptyList())
    } else {
      val list = mutableListOf<List<BankTransaction>>()
      val first = summary.transactions.take(firstPageRows)
      list += first
      var remaining = summary.transactions.drop(firstPageRows)
      while (remaining.isNotEmpty()) {
        list += remaining.take(continuationRows)
        remaining = remaining.drop(continuationRows)
      }
      list
    }

    val totalPages = chunks.size

    chunks.forEachIndexed { pageIndex, pageTxs ->
      val ops = StringBuilder()

      // Header Banner
      ops.append("0.055 0.082 0.145 rg 0 ${PAGE_HEIGHT - 88} $PAGE_WIDTH 88 re f\n")
      ops.append("0.133 0.827 0.933 rg 0 ${PAGE_HEIGHT - 91} $PAGE_WIDTH 3 re f\n")
      drawText(ops, "/F2", 16, 1f, 1f, 1f, MARGIN_X, PAGE_HEIGHT - 36, "OISTARS XR - MONTHLY ENCRYPTED STATEMENT")
      drawText(
        ops,
        "/F1",
        9.5f,
        0.75f,
        0.86f,
        0.96f,
        MARGIN_X,
        PAGE_HEIGHT - 56,
        "Period: ${summary.month.label}   |   Generated: ${utcFmt.format(Date(generatedEpochMs))}   |   AES-128 Protected",
      )
      drawText(
        ops,
        "/F3",
        8f,
        0.55f,
        0.88f,
        0.95f,
        MARGIN_X,
        PAGE_HEIGHT - 74,
        "AEGIS Checksum: SHA-256 ${summary.integritySha256.take(32)}...",
      )

      var cursorY = PAGE_HEIGHT - 118

      if (pageIndex == 0) {
        // Account Identity Block
        drawText(ops, "/F2", 10, 0.1f, 0.12f, 0.18f, MARGIN_X, cursorY, "Account Holder: ${summary.accountHolder}")
        drawText(ops, "/F1", 9.5f, 0.28f, 0.32f, 0.40f, 320, cursorY, "Currency: ${summary.currency.name}")
        cursorY -= 16
        drawText(ops, "/F1", 9.5f, 0.28f, 0.32f, 0.40f, MARGIN_X, cursorY, "Entity: ${summary.businessEntity}")
        drawText(ops, "/F1", 9.5f, 0.28f, 0.32f, 0.40f, 320, cursorY, "Account: ${summary.accountEmail}")
        cursorY -= 26

        // Summary KPI Cards
        val boxW = 122
        val boxH = 44
        val gap = 9
        val kpis = listOf(
          "TOTAL INFLOWS" to formatStatementMoney(summary.totalInflowCents, summary.currency),
          "TOTAL OUTFLOWS" to formatStatementMoney(summary.totalOutflowCents, summary.currency),
          "NET MOVEMENT" to formatStatementMoney(summary.netFlowCents, summary.currency),
          "VAULT BALANCE" to formatStatementMoney(summary.totalVaultBalanceCents, summary.currency),
        )
        kpis.forEachIndexed { idx, (label, value) ->
          val bx = MARGIN_X + idx * (boxW + gap)
          val by = cursorY - boxH
          ops.append("0.95 0.97 0.99 rg $bx $by $boxW $boxH re f\n")
          ops.append("0.80 0.85 0.91 RG 0.8 w $bx $by $boxW $boxH re S\n")
          drawText(ops, "/F2", 7.5f, 0.35f, 0.42f, 0.52f, bx + 8, by + 28, label)
          drawText(ops, "/F2", 10.5f, 0.06f, 0.10f, 0.18f, bx + 8, by + 11, value)
        }
        cursorY -= (boxH + 22)

        // Banking Blocks Snapshot (compact 1-line summary)
        if (summary.blocks.isNotEmpty()) {
          val blocksSummary = summary.blocks.take(4).joinToString("  |  ") { blk ->
            "${blk.blockName.take(16)}: ${formatStatementMoney(blk.balanceCents, blk.currencyEnum)}"
          }
          drawText(ops, "/F2", 9, 0.1f, 0.14f, 0.22f, MARGIN_X, cursorY, "Active Banking Blocks (${summary.blocks.size}):")
          cursorY -= 13
          drawText(ops, "/F1", 8.5f, 0.28f, 0.33f, 0.42f, MARGIN_X, cursorY, blocksSummary.take(96))
          cursorY -= 22
        }
      }

      // Ledger Table Header
      drawText(
        ops,
        "/F2",
        10.5f,
        0.08f,
        0.12f,
        0.20f,
        MARGIN_X,
        cursorY,
        "Transaction Ledger - ${summary.month.label} (${summary.transactions.size} entries)",
      )
      cursorY -= 16

      ops.append("0.91 0.94 0.98 rg $MARGIN_X ${cursorY - 5} ${PAGE_WIDTH - MARGIN_X * 2} 18 re f\n")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, MARGIN_X + 4, cursorY, "DATE")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, 118, cursorY, "REF")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, 178, cursorY, "TYPE")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, 245, cursorY, "DESCRIPTION / RAIL")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, 430, cursorY, "STATUS")
      drawText(ops, "/F2", 8, 0.15f, 0.20f, 0.28f, 488, cursorY, "AMOUNT")
      cursorY -= 20

      if (pageTxs.isEmpty()) {
        drawText(
          ops,
          "/F1",
          9.5f,
          0.35f,
          0.40f,
          0.48f,
          MARGIN_X + 4,
          cursorY,
          "No financial movements recorded during ${summary.month.label}.",
        )
      } else {
        pageTxs.forEachIndexed { rowIdx, tx ->
          if (rowIdx % 2 == 1) {
            ops.append("0.97 0.98 0.995 rg $MARGIN_X ${cursorY - 4} ${PAGE_WIDTH - MARGIN_X * 2} 15 re f\n")
          }
          val dateStr = rowDateFmt.format(tx.createdAt?.toDate() ?: Date(generatedEpochMs))
          val refStr = tx.referenceCode.ifBlank { "-" }.take(10)
          val typeStr = when (tx.txTypeEnum) {
            TransactionType.DEPOSIT -> "DEPOSIT"
            TransactionType.PAYOUT -> "PAYOUT"
            TransactionType.BLOCK_TRANSFER -> "TRANSFER"
            TransactionType.BILLING_SETTLEMENT -> "SETTLE"
          }
          val desc = buildString {
            append(tx.title.take(28))
            if (!tx.destinationLabel.isNullOrBlank()) {
              append(" -> ").append(tx.destinationLabel.take(14))
            }
          }.take(40)
          val sign = when (tx.txTypeEnum) {
            TransactionType.DEPOSIT -> "+"
            TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT -> "-"
            TransactionType.BLOCK_TRANSFER -> ""
          }
          val amtStr = "$sign${formatStatementMoney(tx.amountCents, tx.currencyEnum)}"

          drawText(ops, "/F3", 7.5f, 0.25f, 0.30f, 0.38f, MARGIN_X + 4, cursorY, dateStr)
          drawText(ops, "/F3", 7.5f, 0.25f, 0.30f, 0.38f, 118, cursorY, refStr)
          drawText(ops, "/F2", 7.5f, 0.15f, 0.22f, 0.34f, 178, cursorY, typeStr)
          drawText(ops, "/F1", 8f, 0.10f, 0.14f, 0.20f, 245, cursorY, desc)
          drawText(ops, "/F1", 7.5f, 0.25f, 0.30f, 0.38f, 430, cursorY, tx.statusEnum.name)
          drawText(ops, "/F3", 8f, 0.08f, 0.12f, 0.20f, 488, cursorY, amtStr)
          cursorY -= 16
        }
      }

      // Footer
      ops.append("0.82 0.86 0.92 RG 0.6 w $MARGIN_X 44 m ${PAGE_WIDTH - MARGIN_X} 44 l S\n")
      drawText(
        ops,
        "/F1",
        8,
        0.40f,
        0.45f,
        0.55f,
        MARGIN_X,
        30,
        "Oistars XR Encrypted Statement | AEGIS Runtime Protected | Page ${pageIndex + 1} of $totalPages",
      )

      pages += ops.toString().toByteArray(Charsets.ISO_8859_1)
    }

    return pages
  }

  private fun drawText(
    sb: StringBuilder,
    font: String,
    size: Number,
    r: Float,
    g: Float,
    b: Float,
    x: Int,
    y: Int,
    text: String,
  ) {
    sb.append(String.format(Locale.US, "BT %s %s Tf %.3f %.3f %.3f rg %d %d Td (%s) Tj ET\n", font, size, r, g, b, x, y, escapePdfString(text)))
  }

  private fun escapePdfString(raw: String): String {
    val sanitized = raw
      .replace("€", "EUR ")
      .replace("£", "GBP ")
      .replace("•", "*")
      .replace("→", "->")
      .replace("—", "-")
      .replace("–", "-")
    val out = StringBuilder(sanitized.length)
    for (ch in sanitized) {
      when (ch) {
        '\\' -> out.append("\\\\")
        '(' -> out.append("\\(")
        ')' -> out.append("\\)")
        '\r', '\n', '\t' -> out.append(' ')
        else -> if (ch.code in 32..126) out.append(ch) else out.append('?')
      }
    }
    return out.toString()
  }

  private fun formatStatementMoney(cents: Long, currency: CurrencyCode): String {
    val negative = cents < 0
    val absDollars = kotlin.math.abs(cents) / 100.0
    val nf = NumberFormat.getNumberInstance(Locale.US).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
    val prefix = when (currency) {
      CurrencyCode.USD -> "$"
      CurrencyCode.EUR -> "EUR "
      CurrencyCode.GBP -> "GBP "
    }
    return (if (negative) "-" else "") + prefix + nf.format(absDollars)
  }

  internal fun padPassword(passBytes: ByteArray): ByteArray {
    val out = ByteArray(32)
    val copyLen = minOf(passBytes.size, 32)
    System.arraycopy(passBytes, 0, out, 0, copyLen)
    if (copyLen < 32) {
      System.arraycopy(PDF_PADDING, 0, out, copyLen, 32 - copyLen)
    }
    return out
  }

  internal fun computeOValue(ownerPass: ByteArray, userPass: ByteArray): ByteArray {
    val paddedOwner = padPassword(ownerPass)
    var md5 = md5Digest(paddedOwner)
    repeat(50) {
      md5 = md5Digest(md5)
    }
    var result = padPassword(userPass)
    for (i in 0 until 20) {
      val iterKey = ByteArray(16) { idx -> (md5[idx].toInt() xor i).toByte() }
      result = rc4(iterKey, result)
    }
    return result
  }

  internal fun computeEncryptionKey(
    userPass: ByteArray,
    oValue: ByteArray,
    permissions: Int,
    fileId: ByteArray,
  ): ByteArray {
    val digest = MessageDigest.getInstance("MD5")
    digest.update(padPassword(userPass))
    digest.update(oValue)
    digest.update(
      byteArrayOf(
        (permissions and 0xFF).toByte(),
        ((permissions ushr 8) and 0xFF).toByte(),
        ((permissions ushr 16) and 0xFF).toByte(),
        ((permissions ushr 24) and 0xFF).toByte(),
      ),
    )
    digest.update(fileId)
    var key = digest.digest()
    repeat(50) {
      key = md5Digest(key)
    }
    return key.copyOf(16)
  }

  internal fun computeUValue(encKey: ByteArray, fileId: ByteArray): ByteArray {
    val digest = MessageDigest.getInstance("MD5")
    digest.update(PDF_PADDING)
    digest.update(fileId)
    var enc = digest.digest()
    for (i in 0 until 20) {
      val iterKey = ByteArray(16) { idx -> (encKey[idx].toInt() xor i).toByte() }
      enc = rc4(iterKey, enc)
    }
    return enc + ByteArray(16) // 32 bytes total per ISO 32000-1 Algorithm 5
  }

  internal fun deriveObjectKeyAesV2(encKey: ByteArray, objNum: Int, genNum: Int): ByteArray {
    val digest = MessageDigest.getInstance("MD5")
    digest.update(encKey)
    digest.update(
      byteArrayOf(
        (objNum and 0xFF).toByte(),
        ((objNum ushr 8) and 0xFF).toByte(),
        ((objNum ushr 16) and 0xFF).toByte(),
        (genNum and 0xFF).toByte(),
        ((genNum ushr 8) and 0xFF).toByte(),
      ),
    )
    digest.update(AES_SALT)
    return digest.digest().copyOf(16)
  }

  private fun encryptAesV2(
    objNum: Int,
    genNum: Int,
    encKey: ByteArray,
    plaintext: ByteArray,
    random: SecureRandom,
  ): ByteArray {
    val objKey = deriveObjectKeyAesV2(encKey, objNum, genNum)
    val iv = ByteArray(16).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(objKey, "AES"), IvParameterSpec(iv))
    val ciphertext = cipher.doFinal(plaintext)
    return iv + ciphertext
  }

  private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
    val s = IntArray(256) { it }
    var j = 0
    for (i in 0 until 256) {
      j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
      val tmp = s[i]
      s[i] = s[j]
      s[j] = tmp
    }
    val out = ByteArray(data.size)
    var i = 0
    j = 0
    for (k in data.indices) {
      i = (i + 1) and 0xFF
      j = (j + s[i]) and 0xFF
      val tmp = s[i]
      s[i] = s[j]
      s[j] = tmp
      val rnd = s[(s[i] + s[j]) and 0xFF]
      out[k] = (data[k].toInt() xor rnd).toByte()
    }
    return out
  }

  private fun md5Digest(input: ByteArray): ByteArray =
    MessageDigest.getInstance("MD5").digest(input)

  private fun sha256Hex(input: String): String =
    MessageDigest.getInstance("SHA-256")
      .digest(input.toByteArray(Charsets.UTF_8))
      .joinToString("") { b -> "%02x".format(Locale.US, b) }

  private fun ByteArray.toHexString(): String =
    joinToString("") { b -> "%02x".format(Locale.US, b) }
}
