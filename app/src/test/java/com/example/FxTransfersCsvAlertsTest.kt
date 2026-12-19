package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.CsvStatementExporter
import com.example.data.export.VatCategory
import com.example.data.export.VatClassifier
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduleFrequency
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.VerificationStatus
import com.example.data.network.FxRatesSnapshot
import com.example.notifications.FxAlertDirection
import com.example.notifications.FxRateAlert
import com.example.notifications.FxRateAlertStore
import com.example.notifications.TreasuryAlert
import com.example.notifications.TreasuryAlertKind
import com.example.notifications.TreasuryAlertsManager
import com.example.ui.screens.ExecuteTransactionDialog
import com.example.ui.screens.FxConverterDialog
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.screens.PayoutWorkspaceTab
import com.example.ui.screens.SpatialVaultScreen
import com.example.ui.screens.TransactionHistoryScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class FxTransfersCsvAlertsTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleFx = FxRatesSnapshot(
    baseCurrency = "EUR",
    rates = mapOf(
      "USD" to 1.10,
      "GBP" to 0.85,
      "JPY" to 160.0,
      "CHF" to 0.95,
    ),
    asOfDate = "2026-12-19",
  )

  private val eurBlock = BankingBlock(
    id = "blk_eur",
    blockName = "EU Ops",
    blockType = BlockType.OPERATING.name,
    balanceCents = 1_000_000L,
    allocatedLimitCents = 2_000_000L,
    currency = CurrencyCode.EUR.name,
    accentColorKey = AccentColorKey.CYAN.name,
    status = BlockStatus.ACTIVE.name,
    monthlySpendingCapCents = 100_000L,
    alertThresholdPercent = 80L,
  )

  private val usdBlock = BankingBlock(
    id = "blk_usd",
    blockName = "US Reserve",
    blockType = BlockType.PAYOUT_RESERVE.name,
    balanceCents = 500_000L,
    allocatedLimitCents = 1_000_000L,
    currency = CurrencyCode.USD.name,
    accentColorKey = AccentColorKey.EMERALD.name,
    status = BlockStatus.ACTIVE.name,
  )

  private val sampleDestination = PayoutDestination(
    id = "dest_1",
    label = "ING NL",
    institutionName = "ING Bank",
    railType = PayoutRailType.SEPA.name,
    accountLast4 = "2146",
    currency = CurrencyCode.EUR.name,
    verificationStatus = VerificationStatus.VERIFIED.name,
    primaryDefault = true,
  )

  @Test
  fun `VatClassifier and CsvStatementExporter classify VAT and neutralize formula injection`() {
    val txStandard = BankTransaction(
      id = "t1",
      title = "Design Studio Invoice",
      txType = TransactionType.PAYOUT.name,
      amountCents = 12_100L,
      currency = CurrencyCode.EUR.name,
      category = "Advisory",
      referenceCode = "OBX-10001",
    )
    val txReverse = BankTransaction(
      id = "t2",
      title = "=CMD|' /C calc'!A0",
      txType = TransactionType.PAYOUT.name,
      amountCents = 5_000L,
      currency = CurrencyCode.EUR.name,
      category = "Cloud Hosting",
      note = "+1,200 \"quoted\"",
      referenceCode = "OBX-10002",
    )
    val txReduced = BankTransaction(
      id = "t3",
      title = "NS Train Ticket",
      txType = TransactionType.PAYOUT.name,
      amountCents = 10_900L,
      currency = CurrencyCode.EUR.name,
      category = "Transit",
      referenceCode = "OBX-10003",
    )
    val txExempt = BankTransaction(
      id = "t4",
      title = "Tax Escrow Reserve",
      txType = TransactionType.PAYOUT.name,
      amountCents = 25_000L,
      currency = CurrencyCode.EUR.name,
      category = "Tax",
      referenceCode = "OBX-10004",
    )
    val txTransfer = BankTransaction(
      id = "t5",
      title = "Internal Rebalance",
      txType = TransactionType.BLOCK_TRANSFER.name,
      amountCents = 30_000L,
      currency = CurrencyCode.EUR.name,
      category = "Transfer",
      referenceCode = "OBX-10005",
    )

    assertEquals(VatCategory.STANDARD_21, VatClassifier.inferVatCategory(txStandard))
    assertEquals(2_100L, VatCategory.STANDARD_21.estimateIncludedVatCents(12_100L))
    assertEquals(VatCategory.REVERSE_CHARGE, VatClassifier.inferVatCategory(txReverse))
    assertEquals(VatCategory.REDUCED_9, VatClassifier.inferVatCategory(txReduced))
    assertEquals(900L, VatCategory.REDUCED_9.estimateIncludedVatCents(10_900L))
    assertEquals(VatCategory.ZERO_EXEMPT, VatClassifier.inferVatCategory(txExempt))
    assertEquals(VatCategory.NON_VAT, VatClassifier.inferVatCategory(txTransfer))
    assertEquals(0L, VatCategory.NON_VAT.estimateIncludedVatCents(30_000L))

    val csv = CsvStatementExporter.buildCsvContent(listOf(txStandard, txReverse))
    assertTrue(csv.contains("DateUTC,Reference,Title,Type,Status,Amount,Currency,VatCategory,EstimatedVat"))
    assertTrue(csv.contains("'=CMD|' /C calc'!A0"))
    assertTrue(csv.contains("\"'+\"1,200 \"\"quoted\"\"\"") || csv.contains("\"'+1,200 \"\"quoted\"\"\""))
    assertTrue(csv.contains("21.00"))
  }

  @Test
  fun `TreasuryAlertsManager evaluates cap warnings due schedules and FX targets`() {
    val now = 1_766_100_000_000L
    val warnTx = BankTransaction(
      id = "spend_warn",
      title = "Vendor Settlement",
      txType = TransactionType.PAYOUT.name,
      amountCents = 85_000L,
      currency = CurrencyCode.EUR.name,
      sourceBlockId = eurBlock.id,
      status = TransactionStatus.COMPLETED.name,
    )
    val exceededBlock = eurBlock.copy(id = "blk_exc", blockName = "Travel Block", monthlySpendingCapCents = 50_000L)
    val exceededTx = warnTx.copy(id = "spend_exc", sourceBlockId = exceededBlock.id, amountCents = 60_000L)

    val dueSchedule = ScheduledTransfer(
      id = "sched_due",
      title = "Weekly Contractor",
      frequency = ScheduleFrequency.WEEKLY.name,
      status = ScheduleStatus.ACTIVE.name,
      nextRunEpochMs = now + 3_600_000L,
    )
    val overdueSchedule = ScheduledTransfer(
      id = "sched_over",
      title = "Monthly Retainer",
      frequency = ScheduleFrequency.MONTHLY.name,
      status = ScheduleStatus.ACTIVE.name,
      nextRunEpochMs = now - 3_600_000L,
    )
    val futureSchedule = ScheduledTransfer(
      id = "sched_later",
      title = "Far Future",
      frequency = ScheduleFrequency.MONTHLY.name,
      status = ScheduleStatus.ACTIVE.name,
      nextRunEpochMs = now + 5 * 86_400_000L,
    )
    val hitAbove = FxRateAlert("a1", "EUR", "USD", FxAlertDirection.AT_OR_ABOVE, 1.09)
    val missBelow = FxRateAlert("a2", "EUR", "USD", FxAlertDirection.AT_OR_BELOW, 1.05)

    val alerts = TreasuryAlertsManager.evaluateTreasuryAlerts(
      blocks = listOf(eurBlock, exceededBlock),
      transactions = listOf(warnTx, exceededTx),
      schedules = listOf(dueSchedule, overdueSchedule, futureSchedule),
      fxSnapshot = sampleFx,
      fxAlerts = listOf(hitAbove, missBelow),
      nowMs = now,
    )

    assertTrue(alerts.any { it.kind == TreasuryAlertKind.CAP_WARNING && !it.isCritical })
    assertTrue(alerts.any { it.kind == TreasuryAlertKind.CAP_EXCEEDED && it.isCritical })
    assertTrue(alerts.any { it.kind == TreasuryAlertKind.SCHEDULE_DUE && it.title.contains("due soon") })
    assertTrue(alerts.any { it.kind == TreasuryAlertKind.SCHEDULE_DUE && it.isCritical && it.title.contains("Overdue") })
    assertFalse(alerts.any { it.title.contains("Far Future") })
    assertTrue(alerts.any { it.kind == TreasuryAlertKind.FX_TARGET_HIT && it.title.contains("EUR/USD") })
    assertEquals(5, alerts.size)
  }

  @Test
  fun `FxRateAlertStore persists deduplicates and deletes alerts`() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val saved = FxRateAlertStore.saveAlert(
      context = context,
      userId = "user_fx_test",
      baseCurrency = "eur",
      quoteCurrency = "usd",
      direction = FxAlertDirection.AT_OR_ABOVE,
      targetRate = 1.12,
    )
    assertEquals(1, saved.size)

    // Same pair + direction replaces previous target
    val replaced = FxRateAlertStore.saveAlert(
      context = context,
      userId = "user_fx_test",
      baseCurrency = "EUR",
      quoteCurrency = "USD",
      direction = FxAlertDirection.AT_OR_ABOVE,
      targetRate = 1.15,
    )
    assertEquals(1, replaced.size)
    assertEquals(1.15, replaced.first().targetRate, 0.0001)

    val loaded = FxRateAlertStore.loadAlerts(context, "user_fx_test")
    assertEquals(1, loaded.size)

    val remaining = FxRateAlertStore.deleteAlert(context, "user_fx_test", loaded.first().id)
    assertTrue(remaining.isEmpty())
  }

  @Test
  fun `FxConverterDialog converts swaps saves alert and triggers block transfer`() {
    var savedPair: Triple<String, String, Double>? = null
    var openedTransfer = false

    composeRule.setContent {
      OistarsXrTheme {
        FxConverterDialog(
          initialFromCurrency = "EUR",
          initialToCurrency = "USD",
          fxSnapshot = sampleFx,
          canTransferBetweenBlocks = true,
          onSaveAlert = { base, quote, _, target -> savedPair = Triple(base, quote, target) },
          onOpenBlockTransfer = { openedTransfer = true },
          onDismiss = {},
        )
      }
    }

    // 1000 EUR -> 1100.00 USD
    composeRule.onNodeWithTag("fx_converter_result_card").assertIsDisplayed()
    composeRule.onNodeWithText("$1,100.00 USD", substring = true).assertIsDisplayed()

    // Swap USD -> EUR (1000 / 1.10 = 909.09)
    composeRule.onNodeWithTag("fx_converter_swap_button").performClick()
    composeRule.onNodeWithText("€909.09 EUR", substring = true).assertIsDisplayed()

    // Save target rate alert
    composeRule.onNodeWithTag("fx_alert_rate_input").performScrollTo().performTextInput("0.92")
    composeRule.onNodeWithTag("fx_alert_save_button").performScrollTo().performClick()
    assertEquals(Triple("USD", "EUR", 0.92), savedPair)

    // Transfer button callback
    composeRule.onNodeWithTag("fx_converter_transfer_button").performScrollTo().performClick()
    assertTrue(openedTransfer)
  }

  @Test
  fun `ExecuteTransactionDialog enforces live FX for cross-currency block transfer`() {
    var capturedTargetCents: Long? = null
    var capturedNote: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        ExecuteTransactionDialog(
          initialType = TransactionType.BLOCK_TRANSFER,
          blocks = listOf(eurBlock, usdBlock),
          destinations = listOf(sampleDestination),
          defaultCurrency = CurrencyCode.EUR,
          fxRatesSnapshot = sampleFx,
          onDismiss = {},
          onExecute = { _, _, _, _, _, _, _, _, _, _ -> },
          onExecuteWithFx = { _, _, _, _, _, _, _, _, note, _, targetCents ->
            capturedNote = note
            capturedTargetCents = targetCents
          },
        )
      }
    }

    composeRule.onNodeWithTag("tx_fx_conversion_preview").assertIsDisplayed()
    composeRule.onNodeWithTag("tx_title_input").performTextInput("EUR to USD rebalance")
    composeRule.onNodeWithTag("tx_amount_input").performTextInput("100")
    composeRule.onNodeWithTag("confirm_tx_button").performClick()

    assertEquals(11_000L, capturedTargetCents)
    assertTrue(capturedNote?.contains("FX 1 EUR=1.1000 USD") == true)
  }

  @Test
  fun `ExecuteTransactionDialog blocks cross-currency transfer when FX rate missing`() {
    var executed = false

    composeRule.setContent {
      OistarsXrTheme {
        ExecuteTransactionDialog(
          initialType = TransactionType.BLOCK_TRANSFER,
          blocks = listOf(eurBlock, usdBlock),
          destinations = listOf(sampleDestination),
          defaultCurrency = CurrencyCode.EUR,
          fxRatesSnapshot = null,
          onDismiss = {},
          onExecute = { _, _, _, _, _, _, _, _, _, _ -> executed = true },
          onExecuteWithFx = { _, _, _, _, _, _, _, _, _, _, _ -> executed = true },
        )
      }
    }

    composeRule.onNodeWithTag("tx_title_input").performTextInput("No FX rebalance")
    composeRule.onNodeWithTag("tx_amount_input").performTextInput("100")
    composeRule.onNodeWithTag("confirm_tx_button").performClick()

    assertFalse(executed)
    composeRule.onNodeWithTag("tx_fx_conversion_preview").assertIsDisplayed()
    composeRule.onNodeWithText("Live FX rate unavailable for EUR/USD.", substring = false).assertIsDisplayed()
  }

  @Test
  fun `PayoutDestinationsScreen honors deep-linked externalTab`() {
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(listOf(sampleDestination)),
          externalTab = PayoutWorkspaceTab.APPROVALS,
          onAddDestination = {},
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithText("Approval Queue").assertIsDisplayed()
  }

  @Test
  fun `TransactionHistoryScreen renders VAT filters and CSV export button`() {
    val tx1 = BankTransaction(
      id = "tx_std",
      title = "Studio Retainer Invoice",
      txType = TransactionType.PAYOUT.name,
      amountCents = 12_100L,
      currency = CurrencyCode.EUR.name,
      category = "Advisory",
      referenceCode = "OBX-11111",
    )
    val tx2 = BankTransaction(
      id = "tx_rc",
      title = "AWS Cloud Hosting",
      txType = TransactionType.PAYOUT.name,
      amountCents = 5_000L,
      currency = CurrencyCode.EUR.name,
      category = "Cloud",
      referenceCode = "OBX-22222",
    )

    composeRule.setContent {
      OistarsXrTheme {
        TransactionHistoryScreen(
          transactionsState = UiState.Success(listOf(tx1, tx2)),
          destinations = listOf(sampleDestination),
          defaultCurrency = CurrencyCode.EUR,
          onNewTransaction = {},
          onSelectTransaction = {},
        )
      }
    }

    composeRule.onNodeWithTag("export_csv_button").assertIsDisplayed()
    composeRule.onNodeWithTag("vat_filter_row").assertIsDisplayed()
    composeRule.onNodeWithTag("vat_filter_reverse_charge").performScrollTo().performClick()
    composeRule.onNodeWithText("AWS Cloud Hosting").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Studio Retainer Invoice").assertDoesNotExist()
  }

  @Test
  fun `SpatialVaultScreen displays treasury alerts banner when permission missing`() {
    var requested = false
    val alert = TreasuryAlert(
      dedupKey = "cap_blk_eur_warning_2026-12",
      kind = TreasuryAlertKind.CAP_WARNING,
      title = "EU Ops approaching cap",
      body = "85% used (alert at 80%).",
      isCritical = false,
    )

    composeRule.setContent {
      OistarsXrTheme {
        SpatialVaultScreen(
          profile = null,
          blocksState = UiState.Success(listOf(eurBlock)),
          destinations = listOf(sampleDestination),
          transactions = emptyList(),
          selectedBlockId = eurBlock.id,
          isSpatialSessionActive = false,
          onSelectBlock = {},
          onOpenCreateBlock = {},
          onOpenEditBlock = {},
          onDeleteBlock = {},
          onQuickTransaction = {},
          onInitializeStarterVault = {},
          activeAlerts = listOf(alert),
          notificationsEnabled = false,
          onRequestNotificationPermission = { requested = true },
        )
      }
    }

    composeRule.onNodeWithTag("treasury_alerts_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("enable_alerts_permission_button").performClick()
    assertTrue(requested)
  }
}
