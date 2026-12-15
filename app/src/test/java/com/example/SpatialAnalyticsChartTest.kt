package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialAnalyticsChart3D
import com.example.ui.xr.SpatialIncomeExpenseTrendChart3D
import com.example.ui.xr.TrendTimeWindow
import com.example.ui.xr.buildIncomeExpenseTrendDataset
import com.example.ui.xr.buildSpatialChartDataset
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpatialAnalyticsChartTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `buildSpatialChartDataset aggregates top categories excludes cancelled and maps destination totals`() {
    val destinations = listOf(
      PayoutDestination(
        id = "dst_ing",
        label = "ING Bank N.V. SEPA",
        institutionName = "ING Bank N.V.",
        railType = "SEPA",
        accountLast4 = "2146",
        currency = "EUR",
        primaryDefault = true,
      ),
      PayoutDestination(
        id = "dst_chase",
        label = "Chase Checking",
        institutionName = "JPMorgan Chase",
        railType = "ACH",
        accountLast4 = "4829",
        currency = "USD",
      ),
    )

    val txs = listOf(
      BankTransaction(
        id = "t1",
        title = "Cloud GPUs",
        txType = TransactionType.PAYOUT.name,
        amountCents = 120_000L,
        category = "Infrastructure",
        destinationId = "dst_ing",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_100L, 0),
      ),
      BankTransaction(
        id = "t2",
        title = "Design Contractors",
        txType = TransactionType.PAYOUT.name,
        amountCents = 60_000L,
        category = "Payroll",
        destinationId = "dst_chase",
        status = TransactionStatus.PENDING.name,
        createdAt = Timestamp(1_734_000_200L, 0),
      ),
      BankTransaction(
        id = "t3",
        title = "Cancelled Refund",
        txType = TransactionType.PAYOUT.name,
        amountCents = 999_000L,
        category = "CancelledNoise",
        destinationId = "dst_ing",
        status = TransactionStatus.CANCELLED.name,
        createdAt = Timestamp(1_734_000_300L, 0),
      ),
      BankTransaction(
        id = "t4",
        title = "SaaS Tooling",
        txType = TransactionType.PAYOUT.name,
        amountCents = 15_000L,
        category = "Software",
        destinationId = "dst_ing",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_400L, 0),
      ),
      BankTransaction(
        id = "t5",
        title = "Legal Filing",
        txType = TransactionType.PAYOUT.name,
        amountCents = 10_000L,
        category = "Legal",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_500L, 0),
      ),
      BankTransaction(
        id = "t6",
        title = "Transit Pass",
        txType = TransactionType.PAYOUT.name,
        amountCents = 5_000L,
        category = "Travel",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_600L, 0),
      ),
      BankTransaction(
        id = "t7",
        title = "Domain Renewal",
        txType = TransactionType.PAYOUT.name,
        amountCents = 2_000L,
        category = "Domains",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_700L, 0),
      ),
    )

    val dataset = buildSpatialChartDataset(transactions = txs, destinations = destinations)

    // Cancelled tx excluded: 120k + 60k + 15k + 10k + 5k + 2k = 212_000
    assertEquals(212_000L, dataset.totalVolumeCents)
    assertEquals(6, dataset.timelineNodes.size)
    // Top 4 categories + "Other" bucket = 5
    assertEquals(5, dataset.categories.size)
    assertEquals("Infrastructure", dataset.categories.first().name)
    assertTrue(dataset.categories.any { it.name == "Other" && it.totalCents == 7_000L })

    val ingMetric = dataset.destinations.first { it.id == "dst_ing" }
    assertEquals(135_000L, ingMetric.routedCents)
    assertEquals(2, ingMetric.txCount)
  }

  @Test
  fun `SpatialAnalyticsChart3D renders modes and camera controls interactively`() {
    val destinations = listOf(
      PayoutDestination(
        id = "dst_ing",
        label = "ING Bank N.V. SEPA",
        institutionName = "ING Bank N.V.",
        railType = "SEPA",
        accountLast4 = "2146",
        currency = "EUR",
        primaryDefault = true,
      ),
    )
    val txs = listOf(
      BankTransaction(
        id = "tx_1",
        title = "Quarterly Liquidity",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 500_000L,
        category = "Capital",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_100L, 0),
      ),
      BankTransaction(
        id = "tx_2",
        title = "ING Supplier Run",
        txType = TransactionType.PAYOUT.name,
        amountCents = 125_000L,
        category = "Operations",
        destinationId = "dst_ing",
        destinationLabel = "ING Bank N.V. SEPA",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(1_734_000_200L, 0),
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        SpatialAnalyticsChart3D(
          transactions = txs,
          destinations = destinations,
          defaultCurrency = CurrencyCode.EUR,
          isSpatialSessionActive = true,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_analytics_chart_3d").assertIsDisplayed()
    composeRule.onNodeWithTag("chart_mode_categories").performClick()
    composeRule.onNodeWithTag("chart_mode_timeline").performClick()
    composeRule.onNodeWithTag("chart_zoom_in_button").performClick()
    composeRule.onNodeWithTag("chart_zoom_out_button").performClick()
    composeRule.onNodeWithTag("chart_reset_camera_button").performClick()
    composeRule.onNodeWithTag("chart_mode_trends").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_income_expense_trend_chart_3d").assertIsDisplayed()
  }

  @Test
  fun `buildIncomeExpenseTrendDataset buckets income vs expense over 7D 30D and ALL excluding transfers and cancelled`() {
    val nowMs = 1_734_264_000_000L // fixed noon UTC reference
    val daySec = 86_400L
    val nowSec = nowMs / 1000L

    val txs = listOf(
      // Today: +$4,000 income, -$1,200 payout
      BankTransaction(
        id = "in_today",
        title = "Stripe Treasury Clearing",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 400_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 600L, 0),
      ),
      BankTransaction(
        id = "out_today",
        title = "Cloud GPUs",
        txType = TransactionType.PAYOUT.name,
        amountCents = 120_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 300L, 0),
      ),
      // 3 days ago: -$500 billing settlement
      BankTransaction(
        id = "out_3d",
        title = "Billing Fee",
        txType = TransactionType.BILLING_SETTLEMENT.name,
        amountCents = 50_000L,
        status = TransactionStatus.PENDING.name,
        createdAt = Timestamp(nowSec - 3L * daySec, 0),
      ),
      // 12 days ago (outside 7D, inside 30D): +$2,500 income
      BankTransaction(
        id = "in_12d",
        title = "Enterprise Retainer",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 250_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 12L * daySec, 0),
      ),
      // Internal block transfer & cancelled tx should be excluded
      BankTransaction(
        id = "xfer_today",
        title = "Internal Rebalance",
        txType = TransactionType.BLOCK_TRANSFER.name,
        amountCents = 900_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 200L, 0),
      ),
      BankTransaction(
        id = "cancelled_today",
        title = "Aborted Payout",
        txType = TransactionType.PAYOUT.name,
        amountCents = 888_000L,
        status = TransactionStatus.CANCELLED.name,
        createdAt = Timestamp(nowSec - 100L, 0),
      ),
    )

    val weekDataset = buildIncomeExpenseTrendDataset(txs, TrendTimeWindow.DAYS_7, nowEpochMs = nowMs)
    assertEquals(7, weekDataset.buckets.size)
    assertEquals(400_000L, weekDataset.totalIncomeCents)
    assertEquals(170_000L, weekDataset.totalExpenseCents)
    assertEquals(230_000L, weekDataset.netCashflowCents)
    assertEquals(230_000L, weekDataset.buckets.last().cumulativeNetCents)

    val monthDataset = buildIncomeExpenseTrendDataset(txs, TrendTimeWindow.DAYS_30, nowEpochMs = nowMs)
    assertEquals(6, monthDataset.buckets.size)
    assertEquals(650_000L, monthDataset.totalIncomeCents)
    assertEquals(170_000L, monthDataset.totalExpenseCents)
    assertEquals(480_000L, monthDataset.netCashflowCents)

    val allDataset = buildIncomeExpenseTrendDataset(txs, TrendTimeWindow.ALL, nowEpochMs = nowMs)
    assertEquals(650_000L, allDataset.totalIncomeCents)
    assertEquals(170_000L, allDataset.totalExpenseCents)
  }

  @Test
  fun `SpatialIncomeExpenseTrendChart3D switches windows series lenses and camera controls`() {
    val nowSec = System.currentTimeMillis() / 1000L
    val txs = listOf(
      BankTransaction(
        id = "tx_in",
        title = "Client Invoice",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 320_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 1200L, 0),
      ),
      BankTransaction(
        id = "tx_out",
        title = "ING SEPA Payout",
        txType = TransactionType.PAYOUT.name,
        amountCents = 95_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 600L, 0),
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        SpatialIncomeExpenseTrendChart3D(
          transactions = txs,
          defaultCurrency = CurrencyCode.USD,
          isSpatialSessionActive = true,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_income_expense_trend_chart_3d").assertIsDisplayed()
    composeRule.onNodeWithTag("trend_summary_kpi_row").assertIsDisplayed()
    composeRule.onNodeWithTag("trend_window_days_30").performClick()
    composeRule.onNodeWithTag("trend_window_all").performClick()
    composeRule.onNodeWithTag("trend_window_days_7").performClick()
    composeRule.onNodeWithTag("trend_series_income").performClick()
    composeRule.onNodeWithTag("trend_series_expense").performClick()
    composeRule.onNodeWithTag("trend_series_both").performClick()
    composeRule.onNodeWithTag("trend_zoom_in_button").performClick()
    composeRule.onNodeWithTag("trend_zoom_out_button").performClick()
    composeRule.onNodeWithTag("trend_reset_camera_button").performClick()
    composeRule.waitForIdle()
  }
}
