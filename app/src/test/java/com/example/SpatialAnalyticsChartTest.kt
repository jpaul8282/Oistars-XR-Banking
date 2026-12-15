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
    composeRule.waitForIdle()
  }
}
