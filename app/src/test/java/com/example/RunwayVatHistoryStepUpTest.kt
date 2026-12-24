package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.work.NetworkType
import com.example.data.export.QuarterKey
import com.example.data.export.VatCategory
import com.example.data.export.VatClassifier
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.ScheduleFrequency
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.FxHistoricalBundle
import com.example.data.network.FxRatesClient
import com.example.data.network.FxRatesParser
import com.example.data.network.FxRatesSnapshot
import com.example.notifications.TreasuryAlertsScheduler
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.example.ui.components.FxTrendSparklineCard
import com.example.ui.screens.TransactionDetailDialog
import com.example.ui.screens.TransactionHistoryScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialCockpit3DView
import com.example.ui.xr.buildCashflowRunwayProjection
import com.google.firebase.Timestamp
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class RunwayVatHistoryStepUpTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleFx = FxRatesSnapshot(
    baseCurrency = "EUR",
    rates = mapOf("USD" to 1.10, "GBP" to 0.85),
    asOfDate = "2026-12-22",
  )

  private val sampleHistory7d = FxHistoricalBundle(
    baseCurrency = "EUR",
    days = 7,
    startDate = "2026-12-15",
    endDate = "2026-12-22",
    seriesByDate = linkedMapOf(
      "2026-12-15" to mapOf("USD" to 1.08, "GBP" to 0.84),
      "2026-12-18" to mapOf("USD" to 1.09, "GBP" to 0.845),
      "2026-12-22" to mapOf("USD" to 1.10, "GBP" to 0.85),
    ),
  )

  private val sampleHistory30d = FxHistoricalBundle(
    baseCurrency = "EUR",
    days = 30,
    startDate = "2026-11-22",
    endDate = "2026-12-22",
    seriesByDate = linkedMapOf(
      "2026-11-22" to mapOf("USD" to 1.05, "GBP" to 0.86),
      "2026-12-07" to mapOf("USD" to 1.07, "GBP" to 0.855),
      "2026-12-22" to mapOf("USD" to 1.10, "GBP" to 0.85),
    ),
  )

  private val eurBlock = BankingBlock(
    id = "blk_eu",
    blockName = "EU Treasury",
    blockType = BlockType.TREASURY.name,
    balanceCents = 200_000L, // €2,000
    allocatedLimitCents = 1_000_000L,
    currency = CurrencyCode.EUR.name,
    accentColorKey = AccentColorKey.CYAN.name,
    status = BlockStatus.ACTIVE.name,
  )

  private val usdBlock = BankingBlock(
    id = "blk_us",
    blockName = "US Ops",
    blockType = BlockType.OPERATING.name,
    balanceCents = 150_000L, // $1,500
    allocatedLimitCents = 1_000_000L,
    currency = CurrencyCode.USD.name,
    accentColorKey = AccentColorKey.EMERALD.name,
    status = BlockStatus.ACTIVE.name,
  )

  @Test
  fun `FxRatesClient fetches and parses historical 7d and 30d series`() = runTest {
    var requestedUrl = ""
    val fakeClient = OkHttpClient.Builder()
      .addInterceptor { chain ->
        requestedUrl = chain.request().url.toString()
        val body = """
          {
            "amount": 1.0,
            "base": "EUR",
            "start_date": "2026-12-15",
            "end_date": "2026-12-22",
            "rates": {
              "2026-12-15": {"USD": 1.08, "GBP": 0.84},
              "2026-12-22": {"USD": 1.10, "GBP": 0.85}
            }
          }
        """.trimIndent().toResponseBody("application/json".toMediaType())
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(body)
          .build()
      }
      .build()

    val res = FxRatesClient(customClient = fakeClient).fetchHistoricalRates(
      baseCurrency = "EUR",
      days = 7,
      targetCurrencies = listOf("USD", "GBP"),
      todayEpochMs = 1_766_361_600_000L,
    )
    assertTrue(res.isSuccess)
    assertTrue(requestedUrl.startsWith("https://api.frankfurter.dev/v1/"))
    assertTrue(requestedUrl.contains(".."))

    val bundle = res.getOrThrow()
    val pair = bundle.buildPairSeries("EUR", "USD")
    assertNotNull(pair)
    assertEquals(2, pair!!.points.size)
    assertEquals(1.08, pair.minRate ?: 0.0, 0.0001)
    assertEquals(1.10, pair.maxRate ?: 0.0, 0.0001)
    assertTrue((pair.deltaPercent ?: 0.0) > 1.8)

    // Cross-pair USD/GBP derived from EUR base
    val cross = FxRatesParser.parseTimeSeries(
      JSONObject(
        """
        {"base":"EUR","start_date":"2026-12-15","end_date":"2026-12-22","rates":{"2026-12-15":{"USD":1.08,"GBP":0.84},"2026-12-22":{"USD":1.10,"GBP":0.85}}}
        """.trimIndent(),
      ),
      requestedDays = 7,
    ).buildPairSeries("USD", "GBP")
    assertNotNull(cross)
    assertEquals(0.84 / 1.08, cross!!.startRate ?: 0.0, 0.0001)
  }

  @Test
  fun `TreasuryAlertsScheduler configures 6-hour connected periodic work`() {
    val req = TreasuryAlertsScheduler.buildPeriodicRequest()
    assertEquals(6L, TreasuryAlertsScheduler.INTERVAL_HOURS)
    assertEquals(NetworkType.CONNECTED, req.workSpec.constraints.requiredNetworkType)
    assertEquals(6L * 60L * 60L * 1000L, req.workSpec.intervalDuration)
  }

  @Test
  fun `VatClassifier honors manual overrides and aggregates quarterly VAT summary`() {
    val q4Time = Timestamp(Date(1_765_000_000_000L)) // Dec 2025 (Q4)
    val txAuto = BankTransaction(
      id = "t_auto",
      title = "Client Advisory Invoice",
      txType = TransactionType.PAYOUT.name,
      amountCents = 12_100L,
      currency = CurrencyCode.EUR.name,
      createdAt = q4Time,
    )
    val txManual = BankTransaction(
      id = "t_manual",
      title = "Client Advisory Invoice",
      txType = TransactionType.PAYOUT.name,
      amountCents = 10_900L,
      currency = CurrencyCode.EUR.name,
      vatCategoryOverride = VatCategory.REDUCED_9.name,
      createdAt = q4Time,
    )
    assertEquals(VatCategory.STANDARD_21, VatClassifier.inferVatCategory(txAuto))
    assertEquals(VatCategory.REDUCED_9, VatClassifier.inferVatCategory(txManual))
    assertTrue(VatClassifier.isManuallyOverridden(txManual))

    val quarter = QuarterKey.fromEpochMs(1_765_000_000_000L)
    val summary = VatClassifier.buildQuarterlySummary(listOf(txAuto, txManual), quarter)
    assertEquals(2, summary.totalTransactions)
    assertEquals(1, summary.overrideCount)
    assertEquals(23_000L, summary.totalGrossCents)
    assertEquals(3_000L, summary.totalEstimatedVatCents) // €21.00 + €9.00
  }

  @Test
  fun `buildCashflowRunwayProjection computes 90-day burn schedules and zero-crossing runway`() {
    val now = 1_766_361_600_000L
    val spend = BankTransaction(
      id = "burn_1",
      title = "Monthly Ops",
      txType = TransactionType.PAYOUT.name,
      amountCents = 90_000L, // €900 / 30d = €30/day burn
      currency = CurrencyCode.EUR.name,
      status = TransactionStatus.COMPLETED.name,
      createdAt = Timestamp(Date(now - 5 * 86_400_000L)),
    )
    val monthlyBill = ScheduledTransfer(
      id = "sched_rent",
      title = "Office Rent",
      txType = TransactionType.PAYOUT.name,
      amountCents = 50_000L,
      currency = CurrencyCode.EUR.name,
      frequency = ScheduleFrequency.MONTHLY.name,
      status = ScheduleStatus.ACTIVE.name,
      nextRunEpochMs = now + 10 * 86_400_000L,
    )
    val proj = buildCashflowRunwayProjection(
      blocks = listOf(eurBlock), // €2,000 start
      transactions = listOf(spend),
      schedules = listOf(monthlyBill),
      horizonDays = 90,
      nowEpochMs = now,
    )
    assertEquals(90, proj.horizonDays)
    assertEquals(200_000L, proj.startingBalanceCents)
    assertEquals(-90_000L, proj.monthlyNetBurnCents)
    assertEquals(-150_000L, proj.scheduled90dNetCents) // 3 occurrences in days 1..90 (10, 40, 70)
    assertNotNull(proj.runwayDaysUntilZero)
    assertTrue(proj.endingBalanceCents < 0L)
  }

  @Test
  fun `AegisSecurityLayer enforces biometric step-up on cross-currency FX transfers over 500 EUR`() {
    // 400 EUR cross-currency -> ALLOW
    val smallEur = AegisSecurityLayer.evaluateTransaction(
      title = "Small FX move",
      txType = TransactionType.BLOCK_TRANSFER,
      amountCents = 40_000L,
      sourceBlock = eurBlock,
      targetBlock = usdBlock,
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
      fxRatesSnapshot = sampleFx,
    )
    assertEquals(AegisDecision.ALLOW, smallEur.decision)

    // 550 EUR cross-currency -> CHALLENGE
    val largeEur = AegisSecurityLayer.evaluateTransaction(
      title = "Large FX move",
      txType = TransactionType.BLOCK_TRANSFER,
      amountCents = 55_000L,
      sourceBlock = eurBlock,
      targetBlock = usdBlock,
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
      fxRatesSnapshot = sampleFx,
    )
    assertEquals(AegisDecision.CHALLENGE, largeEur.decision)
    assertTrue(largeEur.reasons.any { it.contains("€500") })

    // 600 USD -> ~545 EUR > 500 EUR -> CHALLENGE
    val largeUsd = AegisSecurityLayer.evaluateTransaction(
      title = "Large USD FX move",
      txType = TransactionType.BLOCK_TRANSFER,
      amountCents = 60_000L,
      sourceBlock = usdBlock,
      targetBlock = eurBlock,
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
      fxRatesSnapshot = sampleFx,
    )
    assertEquals(AegisDecision.CHALLENGE, largeUsd.decision)

    // Non-EUR cross-currency with missing FX snapshot -> fail-closed CHALLENGE
    val unknownFx = AegisSecurityLayer.evaluateTransaction(
      title = "Unverified FX move",
      txType = TransactionType.BLOCK_TRANSFER,
      amountCents = 10_000L,
      sourceBlock = usdBlock,
      targetBlock = eurBlock,
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
      fxRatesSnapshot = null,
    )
    assertEquals(AegisDecision.CHALLENGE, unknownFx.decision)

    // Same-currency large block transfer -> ALLOW (no FX conversion)
    val sameCurr = AegisSecurityLayer.evaluateTransaction(
      title = "Internal EUR move",
      txType = TransactionType.BLOCK_TRANSFER,
      amountCents = 100_000L,
      sourceBlock = eurBlock,
      targetBlock = eurBlock.copy(id = "blk_eu_2", blockName = "EU Ops"),
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
      fxRatesSnapshot = sampleFx,
    )
    assertEquals(AegisDecision.ALLOW, sameCurr.decision)
  }

  @Test
  fun `FxTrendSparklineCard switches cleanly between 7D and 30D series`() {
    composeRule.setContent {
      OistarsXrTheme {
        FxTrendSparklineCard(
          fromCurrency = "EUR",
          toCurrency = "USD",
          history7d = sampleHistory7d,
          history30d = sampleHistory30d,
        )
      }
    }
    composeRule.onNodeWithTag("fx_sparkline_card").assertIsDisplayed()
    composeRule.onNodeWithTag("fx_sparkline_canvas").assertIsDisplayed()
    composeRule.onNodeWithText("(7d)", substring = true).assertIsDisplayed()

    composeRule.onNodeWithTag("fx_sparkline_30d").performClick()
    composeRule.onNodeWithText("(30d)", substring = true).assertIsDisplayed()
  }

  @Test
  fun `TransactionDetailDialog allows manual VAT category override save`() {
    var savedVat: String? = "UNSET"
    val tx = BankTransaction(
      id = "tx_override",
      title = "Consulting Fee",
      txType = TransactionType.PAYOUT.name,
      amountCents = 10_000L,
      currency = CurrencyCode.EUR.name,
      category = "Advisory",
      referenceCode = "OBX-99999",
    )
    composeRule.setContent {
      OistarsXrTheme {
        TransactionDetailDialog(
          tx = tx,
          onDismiss = {},
          onSettle = {},
          onCancelPending = {},
          onSaveNote = {},
          onDelete = {},
          onSaveNoteAndVat = { _, vat -> savedVat = vat },
        )
      }
    }
    composeRule.onNodeWithTag("vat_override_reverse_charge").performScrollTo().performClick()
    composeRule.onNodeWithTag("save_tx_detail_button").performClick()
    assertEquals("REVERSE_CHARGE", savedVat)
  }

  @Test
  fun `TransactionHistoryScreen renders Quarterly VAT Summary card`() {
    val tx = BankTransaction(
      id = "tx_q",
      title = "Design Retainer",
      txType = TransactionType.PAYOUT.name,
      amountCents = 12_100L,
      currency = CurrencyCode.EUR.name,
      vatCategoryOverride = VatCategory.STANDARD_21.name,
      referenceCode = "OBX-54321",
    )
    composeRule.setContent {
      OistarsXrTheme {
        TransactionHistoryScreen(
          transactionsState = UiState.Success(listOf(tx)),
          defaultCurrency = CurrencyCode.EUR,
          onNewTransaction = {},
          onSelectTransaction = {},
        )
      }
    }
    composeRule.onNodeWithTag("quarterly_vat_summary_card").assertIsDisplayed()
    composeRule.onNodeWithText("Quarterly VAT Summary", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("1 manual override", substring = true).assertIsDisplayed()
  }

  @Test
  fun `SpatialCockpit3DView displays 90-day cashflow runway strip`() {
    composeRule.setContent {
      OistarsXrTheme {
        SpatialCockpit3DView(
          blocks = listOf(eurBlock, usdBlock),
          destinations = emptyList(),
          transactions = emptyList(),
          defaultCurrency = CurrencyCode.EUR,
          selectedBlockId = null,
          selectedDestinationId = null,
          spatialGridEnabled = true,
          isSpatialSessionActive = false,
          onSelectBlock = {},
          onSelectDestination = {},
          fxRatesSnapshot = sampleFx,
          fxHistory7d = sampleHistory7d,
          fxHistory30d = sampleHistory30d,
        )
      }
    }
    composeRule.onNodeWithTag("cockpit_runway_summary").assertIsDisplayed()
    composeRule.onNodeWithText("90D CASHFLOW RUNWAY", substring = true).assertIsDisplayed()
    assertNull(
      runCatching { composeRule.onNodeWithTag("cockpit_layer_cashflow_runway").assertIsDisplayed() }.exceptionOrNull(),
    )
  }
}
