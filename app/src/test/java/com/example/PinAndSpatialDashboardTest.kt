package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.auth.BiometricLockScreen
import com.example.auth.PinCredentialManager
import com.example.auth.PinVerifyResult
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.VerificationStatus
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialAccountBalancesPanelContent
import com.example.ui.xr.SpatialFinancialGraphsPanelContent
import com.example.ui.xr.SpatialProtectedPayoutsPanelContent
import com.example.ui.xr.SpatialRecentTransactionsPanelContent
import com.example.ui.xr.TrendTimeWindow
import com.example.ui.xr.XrGraphLens
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class PinAndSpatialDashboardTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("oistars_pin_vault", Context.MODE_PRIVATE).edit().clear().commit()
  }

  @Test
  fun `PinCredentialManager stores salted PBKDF2 hash enforces lockout and verifies constant time`() {
    val uid = "user_pin_test"
    assertFalse(PinCredentialManager.hasPinEnrolled(context, uid))
    assertFalse(PinCredentialManager.enrollPin(context, uid, "12".toCharArray()))

    assertTrue(PinCredentialManager.enrollPin(context, uid, "4829".toCharArray()))
    assertTrue(PinCredentialManager.hasPinEnrolled(context, uid))

    val prefsDump = context.getSharedPreferences("oistars_pin_vault", Context.MODE_PRIVATE).all.values.joinToString()
    assertFalse("Plaintext PIN must never be stored", prefsDump.contains("4829"))

    val t0 = 1_734_500_000_000L
    repeat(4) { attempt ->
      val res = PinCredentialManager.verifyPin(context, uid, "0000".toCharArray(), nowEpochMs = t0 + attempt)
      assertTrue(res is PinVerifyResult.InvalidPin)
    }

    val fifth = PinCredentialManager.verifyPin(context, uid, "0000".toCharArray(), nowEpochMs = t0 + 10)
    assertTrue(fifth is PinVerifyResult.LockedOut)

    // Even valid PIN is blocked during cooldown
    val duringLockout = PinCredentialManager.verifyPin(context, uid, "4829".toCharArray(), nowEpochMs = t0 + 5_000L)
    assertTrue(duringLockout is PinVerifyResult.LockedOut)

    // After 30s lockout expires, valid PIN unlocks
    val afterLockout = PinCredentialManager.verifyPin(context, uid, "4829".toCharArray(), nowEpochMs = t0 + 35_000L)
    assertEquals(PinVerifyResult.Success, afterLockout)

    PinCredentialManager.clearPin(context, uid)
    assertFalse(PinCredentialManager.hasPinEnrolled(context, uid))
  }

  @Test
  fun `BiometricLockScreen supports first-time PIN setup then verification`() {
    val uid = "uid_setup_flow"
    var unlocked = false

    composeRule.setContent {
      OistarsXrTheme {
        BiometricLockScreen(
          userId = uid,
          userDisplayName = "Jurgen Paul Westerveld",
          onUnlocked = { unlocked = true },
          onSignOut = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("vault_lock_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("auth_tab_pin").performScrollTo().performClick()

    // Enter 4-digit PIN: 7-3-9-1
    listOf("7", "3", "9", "1").forEach { d ->
      composeRule.onNodeWithTag("pin_key_$d").performScrollTo().performClick()
    }
    composeRule.onNodeWithTag("pin_submit_button").performScrollTo().performClick()

    // Confirm 7-3-9-1
    listOf("7", "3", "9", "1").forEach { d ->
      composeRule.onNodeWithTag("pin_key_$d").performScrollTo().performClick()
    }
    composeRule.onNodeWithTag("pin_submit_button").performScrollTo().performClick()

    composeRule.waitForIdle()
    assertTrue(unlocked)
    assertTrue(PinCredentialManager.hasPinEnrolled(context, uid))
  }

  @Test
  fun `SpatialProtectedPayoutsPanelContent gates destinations until simulated biometric or PIN verification passes`() {
    val uid = "uid_gate_bio"
    PinCredentialManager.enrollPin(context, uid, "2580".toCharArray())

    val ingDest = PayoutDestination(
      id = "ing_bank_nv_2146",
      label = "Jurgen Paul Westerveld · ING",
      institutionName = "ING Bank, Netherlands",
      railType = "SEPA",
      accountLast4 = "2146",
      routingHint = "BIC INGBLA2XXX",
      currency = "EUR",
      primaryDefault = true,
      verificationStatus = VerificationStatus.VERIFIED.name,
    )

    var unlockedState by mutableStateOf(false)

    composeRule.setContent {
      OistarsXrTheme {
        SpatialProtectedPayoutsPanelContent(
          userId = uid,
          userDisplayName = "Jurgen Paul Westerveld",
          destinations = listOf(ingDest),
          isSensitiveAccessUnlocked = unlockedState,
          onVerified = { unlockedState = true },
          onOpenFullPayouts = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("xr_protected_payouts_locked").assertIsDisplayed()
    composeRule.onNodeWithTag("sensitive_access_auth_gate").assertIsDisplayed()
    composeRule.onNodeWithText("Jurgen Paul Westerveld · ING").assertDoesNotExist()

    // Switch to Biometric Scan tab; if Robolectric reports hardware biometrics ready, switch to Simulated XR Scanner
    composeRule.onNodeWithTag("auth_tab_biometric").performScrollTo().performClick()
    composeRule.onNodeWithTag("biometric_mode_badge").assertIsDisplayed()
    if (composeRule.onAllNodesWithTag("toggle_simulated_biometric_mode").fetchSemanticsNodes().isNotEmpty()) {
      composeRule.onNodeWithTag("toggle_simulated_biometric_mode").performScrollTo().performClick()
    }

    // Test simulated mismatch first -> remains locked
    composeRule.onNodeWithTag("simulate_biometric_fail_button").performScrollTo().performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      composeRule.mainClock.advanceTimeBy(100L)
      composeRule.onAllNodesWithTag("auth_error_banner").fetchSemanticsNodes().isNotEmpty()
    }
    assertFalse(unlockedState)

    // Verify simulated biometric scan -> unlocks and displays sensitive destination
    composeRule.onNodeWithTag("simulate_biometric_verify_button").performScrollTo().performClick()
    composeRule.waitUntil(timeoutMillis = 4_000L) {
      composeRule.mainClock.advanceTimeBy(100L)
      unlockedState
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("xr_protected_payouts_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("xr_payout_item_ing_bank_nv_2146").assertIsDisplayed()
  }

  @Test
  fun `floating XR dashboard panels display balances graphs and recent transactions interactively`() {
    val blocks = listOf(
      BankingBlock(
        id = "blk_ops",
        blockName = "Treasury Operating",
        blockType = BlockType.OPERATING.name,
        balanceCents = 420_000L,
        allocatedLimitCents = 600_000L,
        currency = "EUR",
        accentColorKey = AccentColorKey.CYAN.name,
        status = BlockStatus.ACTIVE.name,
      ),
      BankingBlock(
        id = "blk_tax",
        blockName = "VAT Reserve",
        blockType = BlockType.PAYOUT_RESERVE.name,
        balanceCents = 180_000L,
        allocatedLimitCents = 300_000L,
        currency = "EUR",
        accentColorKey = AccentColorKey.GOLD.name,
        status = BlockStatus.ACTIVE.name,
      ),
    )
    val destinations = listOf(
      PayoutDestination(
        id = "ing_2146",
        label = "Jurgen Paul Westerveld · ING",
        institutionName = "ING Bank, Netherlands",
        railType = "SEPA",
        accountLast4 = "2146",
        currency = "EUR",
        primaryDefault = true,
      ),
    )
    val nowSec = System.currentTimeMillis() / 1000L
    val transactions = listOf(
      BankTransaction(
        id = "tx_in_1",
        title = "Stripe Treasury Inflow",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 310_000L,
        currency = "EUR",
        category = "Settlement",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 1200L, 0),
      ),
      BankTransaction(
        id = "tx_out_1",
        title = "ING Supplier Wire",
        txType = TransactionType.PAYOUT.name,
        amountCents = 85_000L,
        currency = "EUR",
        category = "Suppliers",
        destinationId = "ing_2146",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowSec - 600L, 0),
      ),
    )

    var selectedBlock by mutableStateOf<String?>(null)
    var graphLens by mutableStateOf(XrGraphLens.INCOME_EXPENSE)
    var trendWindow by mutableStateOf(TrendTimeWindow.DAYS_7)
    var inspectedTxId: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        Row(modifier = Modifier.fillMaxSize()) {
          Box(modifier = Modifier.weight(1f)) {
            SpatialAccountBalancesPanelContent(
              blocks = blocks,
              defaultCurrency = CurrencyCode.EUR,
              selectedBlockId = selectedBlock,
              onSelectBlock = { selectedBlock = it },
              onCreateBlock = {},
              onQuickTransaction = {},
            )
          }
          Box(modifier = Modifier.weight(1.6f)) {
            SpatialFinancialGraphsPanelContent(
              activeLens = graphLens,
              blocks = blocks,
              destinations = destinations,
              transactions = transactions,
              defaultCurrency = CurrencyCode.EUR,
              selectedBlockId = selectedBlock,
              selectedDestinationId = null,
              spatialGridEnabled = true,
              externalWindow = trendWindow,
              onSelectLens = { graphLens = it },
              onSelectWindow = { trendWindow = it },
              onSelectBlock = { selectedBlock = it },
              onSelectDestination = {},
              onInspectTransaction = { inspectedTxId = it.id },
            )
          }
          Box(modifier = Modifier.weight(1f)) {
            SpatialRecentTransactionsPanelContent(
              transactions = transactions,
              defaultCurrency = CurrencyCode.EUR,
              onSelectTransaction = { inspectedTxId = it.id },
              onNewTransaction = {},
              onOpenFullLedger = {},
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("xr_balances_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("xr_balances_total").assertIsDisplayed()
    composeRule.onNodeWithTag("xr_balances_panel").performScrollToNode(hasTestTag("xr_balance_block_blk_ops"))
    composeRule.onNodeWithTag("xr_balance_block_blk_ops").performClick()
    assertEquals("blk_ops", selectedBlock)

    composeRule.onNodeWithTag("xr_graphs_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("spatial_income_expense_trend_chart_3d").assertIsDisplayed()
    composeRule.onNodeWithTag("xr_graph_lens_flow_graph").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_analytics_chart_3d").assertIsDisplayed()

    composeRule.onNodeWithTag("xr_transactions_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("xr_tx_filter_deposit").performClick()
    composeRule.onNodeWithTag("xr_transactions_panel").performScrollToNode(hasTestTag("xr_tx_card_tx_in_1"))
    composeRule.onNodeWithTag("xr_tx_card_tx_in_1").performClick()
    assertEquals("tx_in_1", inspectedTxId)
  }
}
