package com.example

import com.example.data.export.AccountantExportPacker
import com.example.data.export.QuarterKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.StripeAnalyticsResponse
import com.example.data.network.StripeChargeItem
import com.example.ui.components.GlobalSearchCategory
import com.example.ui.components.buildGlobalSearchResults
import com.example.ui.xr.FlowNodeKind
import com.example.ui.xr.buildFlowGraphModel
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Date
import java.util.zip.ZipInputStream

class AccountantExportAndSearchTest {

  @Test
  fun accountantExportPacker_bundlesCsvVatReportManifestAndReceiptsSafely() {
    val tempReceipt = File.createTempFile("receipt_test_", ".jpg").apply {
      writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
      deleteOnExit()
    }
    val q4EpochMs = 1_760_000_000_000L // Oct 2025 (Q4)
    val quarter = QuarterKey.fromEpochMs(q4EpochMs)

    val tx1 = BankTransaction(
      id = "../evil/tx_1",
      title = "=SUM(A1:A2) Webshop Order",
      txType = TransactionType.DEPOSIT.name,
      amountCents = 12_100L,
      currency = CurrencyCode.EUR.name,
      category = "Revenue",
      status = TransactionStatus.COMPLETED.name,
      referenceCode = "OBX/../../991",
      receiptAttachmentId = "rcpt_1",
      createdAt = Timestamp(Date(q4EpochMs)),
    )
    val tx2 = BankTransaction(
      id = "tx_missing_receipt",
      title = "Cloud SaaS Hosting",
      txType = TransactionType.PAYOUT.name,
      amountCents = 5_000L,
      currency = CurrencyCode.EUR.name,
      category = "SaaS",
      status = TransactionStatus.COMPLETED.name,
      referenceCode = "OBX-1002",
      receiptAttachmentId = "rcpt_missing",
      createdAt = Timestamp(Date(q4EpochMs)),
    )

    val (zipBytes, stats) = AccountantExportPacker.buildPackBytes(
      transactions = listOf(tx1, tx2),
      quarter = quarter,
      currency = CurrencyCode.EUR,
      companyName = "Oistars Webshopbrands Inc.",
      receiptFilesByTxId = mapOf(tx1.id to tempReceipt),
      nowEpochMs = q4EpochMs,
    )

    assertEquals(2, stats.transactionCount)
    assertEquals(1, stats.receiptCount)
    assertEquals(1, stats.missingReceiptCount)
    assertTrue(stats.totalBytes > 0L)

    val entries = linkedMapOf<String, String>()
    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        assertFalse("ZIP entry must not contain path traversal: ${entry.name}", entry.name.contains(".."))
        entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
        entry = zis.nextEntry
      }
    }

    val slug = "${quarter.year}_Q${quarter.quarter}"
    assertTrue(entries.containsKey("01_ledger_$slug.csv"))
    assertTrue(entries.containsKey("02_vat_summary_$slug.csv"))
    assertTrue(entries.containsKey("03_vat_report_$slug.txt"))
    assertTrue(entries.containsKey("04_manifest.json"))
    assertTrue(entries.keys.any { it.startsWith("receipts/") && it.endsWith(".jpg") })

    // Formula-injection check inside ledger CSV
    val ledgerCsv = entries.getValue("01_ledger_$slug.csv")
    assertTrue(ledgerCsv.contains("'=SUM(A1:A2) Webshop Order"))

    // Company name present in report and manifest
    assertTrue(entries.getValue("03_vat_report_$slug.txt").contains("Oistars Webshopbrands Inc."))
    assertTrue(entries.getValue("04_manifest.json").contains("\"receiptCount\": 1"))
  }

  @Test
  fun flowGraphModel_aggregatesStripeRevenueFeesAndPayoutRails() {
    val block = BankingBlock(id = "blk_1", blockName = "Operating", balanceCents = 250_000L, currency = "EUR")
    val dest = PayoutDestination(
      id = "dest_1",
      label = "ING Business",
      railType = PayoutRailType.SEPA.name,
      accountLast4 = "4321",
      currency = "EUR",
    )
    val payoutTx = BankTransaction(
      id = "tx_p1",
      title = "Supplier settlement",
      txType = TransactionType.PAYOUT.name,
      amountCents = 40_000L,
      currency = "EUR",
      destinationId = "dest_1",
      status = TransactionStatus.COMPLETED.name,
    )
    val stripe = StripeAnalyticsResponse(
      connectedAccountConfigured = true,
      connectedAccountId = "acct_oistars123",
      currency = "eur",
      available = emptyList(),
      pending = emptyList(),
      grossRevenueCents = 100_000L,
      totalFeesCents = 2_900L,
      totalRefundedCents = 0L,
      netRevenueCents = 97_100L,
      totalPayoutsCents = 20_000L,
      chargeCount = 4,
      succeededChargeCount = 4,
      effectiveFeePercent = 2.9,
      charges = emptyList(),
      payouts = emptyList(),
    )

    val model = buildFlowGraphModel(
      blocks = listOf(block),
      destinations = listOf(dest),
      transactions = listOf(payoutTx),
      defaultCurrency = "EUR",
      stripeAnalytics = stripe,
    )

    assertTrue(model.nodes.any { it.kind == FlowNodeKind.REVENUE_SOURCE && it.isLiveStripe })
    assertTrue(model.nodes.any { it.kind == FlowNodeKind.VAULT_CORE })
    assertTrue(model.nodes.any { it.kind == FlowNodeKind.PAYOUT_RAIL && it.destinationId == "dest_1" })
    assertTrue(model.nodes.any { it.kind == FlowNodeKind.FEE_SINK && it.feeCents == 2_900L })
    assertEquals(100_000L, model.totalInflowCents)
    assertEquals(60_000L, model.totalOutflowCents)
    assertEquals(2_900L, model.totalFeeCents)
    assertEquals(37_100L, model.netFlowCents)
  }

  @Test
  fun globalSearch_matchesAcrossAllEntitiesAndFiltersByCategory() {
    val blocks = listOf(BankingBlock(id = "b1", blockName = "Oistars Reserve", balanceCents = 500_000L, currency = "EUR"))
    val txs = listOf(BankTransaction(id = "t1", title = "Shopify Payout Batch", referenceCode = "OBX-777", category = "Sales"))
    val dests = listOf(PayoutDestination(id = "d1", label = "ING NL Main", railType = PayoutRailType.SEPA.name, accountLast4 = "8899", currency = "EUR"))
    val schedules = listOf(ScheduledTransfer(id = "s1", title = "Monthly VAT Reserve", amountCents = 150_000L, currency = "EUR"))
    val bens = listOf(Beneficiary(id = "ben1", name = "Acme Fulfillment", bankName = "ING", accountLast4 = "1122"))
    val charges = listOf(
      StripeChargeItem(
        id = "ch_999",
        amountCents = 19_900L,
        amountRefundedCents = 0L,
        feeCents = 580L,
        netCents = 19_320L,
        currency = "eur",
        status = "succeeded",
        paid = true,
        refunded = false,
        description = "Oistars Webshop Order #999",
        paymentMethodType = "ideal",
        createdEpochSeconds = 1_760_000_000L,
      ),
    )

    val allOistars = buildGlobalSearchResults(
      query = "Oistars",
      categoryFilter = GlobalSearchCategory.ALL,
      blocks = blocks,
      transactions = txs,
      destinations = dests,
      schedules = schedules,
      beneficiaries = bens,
      stripeCharges = charges,
    )
    assertEquals(2, allOistars.size)

    val onlyStripe = buildGlobalSearchResults(
      query = "ideal",
      categoryFilter = GlobalSearchCategory.STRIPE,
      blocks = blocks,
      transactions = txs,
      destinations = dests,
      schedules = schedules,
      beneficiaries = bens,
      stripeCharges = charges,
    )
    assertEquals(1, onlyStripe.size)
    assertEquals(GlobalSearchCategory.STRIPE, onlyStripe.first().category)

    val onlyPayouts = buildGlobalSearchResults(
      query = "ING",
      categoryFilter = GlobalSearchCategory.PAYOUTS,
      blocks = blocks,
      transactions = txs,
      destinations = dests,
      schedules = schedules,
      beneficiaries = bens,
      stripeCharges = charges,
    )
    assertEquals(2, onlyPayouts.size) // destination + beneficiary
  }
}
