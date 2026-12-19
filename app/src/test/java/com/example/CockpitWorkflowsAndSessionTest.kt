package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.auth.AutoLockTimeout
import com.example.auth.SessionSecurityManager
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.BeneficiaryRelationship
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
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialCockpit3DView
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class CockpitWorkflowsAndSessionTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleBlocks = listOf(
    BankingBlock(
      id = "blk_ops",
      blockName = "Treasury Ops",
      blockType = BlockType.OPERATING.name,
      balanceCents = 820_000L,
      allocatedLimitCents = 1_200_000L,
      currency = "EUR",
      accentColorKey = AccentColorKey.CYAN.name,
      status = BlockStatus.ACTIVE.name,
    ),
    BankingBlock(
      id = "blk_tax",
      blockName = "Tax Escrow",
      blockType = BlockType.PAYOUT_RESERVE.name,
      balanceCents = 310_000L,
      allocatedLimitCents = 500_000L,
      currency = "EUR",
      accentColorKey = AccentColorKey.GOLD.name,
      status = BlockStatus.LOCKED.name,
    ),
  )

  private val sampleDestinations = listOf(
    PayoutDestination(
      id = "dest_ing",
      label = "ING Main EUR",
      railType = PayoutRailType.SEPA.name,
      institutionName = "ING Bank",
      accountLast4 = "2146",
      primaryDefault = true,
      currency = "EUR",
    ),
  )

  private val sampleTransactions = listOf(
    BankTransaction(
      id = "tx_in",
      title = "Client Retainer",
      txType = TransactionType.DEPOSIT.name,
      amountCents = 450_000L,
      currency = "EUR",
      category = "Revenue",
      status = TransactionStatus.COMPLETED.name,
      createdAt = Timestamp(Date(System.currentTimeMillis() - 86_400_000L)),
    ),
    BankTransaction(
      id = "tx_out",
      title = "Cloud Compute",
      txType = TransactionType.PAYOUT.name,
      amountCents = 120_000L,
      currency = "EUR",
      category = "Infrastructure",
      status = TransactionStatus.COMPLETED.name,
      createdAt = Timestamp(Date(System.currentTimeMillis())),
    ),
  )

  private val samplePendingPayouts = listOf(
    BankTransaction(
      id = "pending_1",
      title = "Vendor Settlement A",
      txType = TransactionType.PAYOUT.name,
      amountCents = 95_000L,
      currency = "EUR",
      referenceCode = "OBX-10001",
      destinationLabel = "ING Main EUR",
      status = TransactionStatus.PENDING.name,
      createdAt = Timestamp(Date()),
    ),
    BankTransaction(
      id = "pending_2",
      title = "Contractor Fee B",
      txType = TransactionType.PAYOUT.name,
      amountCents = 50_000L,
      currency = "EUR",
      referenceCode = "OBX-10002",
      destinationLabel = "ING Main EUR",
      status = TransactionStatus.PENDING.name,
      createdAt = Timestamp(Date()),
    ),
  )

  private val sampleBeneficiaries = listOf(
    Beneficiary(
      id = "ben_1",
      name = "Acme Hosting BV",
      relationship = BeneficiaryRelationship.VENDOR.name,
      bankName = "ING Bank",
      railType = PayoutRailType.SEPA.name,
      accountLast4 = "2146",
      routingHint = "NL43••2146 · BIC INGBLA2XXX",
      currency = "EUR",
      defaultAmountCents = 25_000L,
      trusted = true,
    ),
  )

  private val sampleSchedules = listOf(
    ScheduledTransfer(
      id = "sched_1",
      title = "Monthly Hosting",
      txType = TransactionType.PAYOUT.name,
      amountCents = 25_000L,
      currency = "EUR",
      frequency = ScheduleFrequency.MONTHLY.name,
      beneficiaryName = "Acme Hosting BV",
      nextRunEpochMs = System.currentTimeMillis() + 86_400_000L * 10,
      status = ScheduleStatus.ACTIVE.name,
      requiresApproval = true,
    ),
  )

  @Test
  fun `SessionSecurityManager handles auto-lock logic countdown and persistence`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val userId = "test_uid_123"
    val now = 1_760_000_000_000L

    assertEquals(AutoLockTimeout.DEFAULT, SessionSecurityManager.getAutoLockTimeout(context, userId))

    SessionSecurityManager.setAutoLockTimeout(context, userId, AutoLockTimeout.MIN_15)
    assertEquals(AutoLockTimeout.MIN_15, SessionSecurityManager.getAutoLockTimeout(context, userId))

    // ON_EXIT locks only when returning from background
    assertFalse(SessionSecurityManager.shouldAutoLock(now, now + 500_000L, AutoLockTimeout.ON_EXIT, returnedFromBackground = false))
    assertTrue(SessionSecurityManager.shouldAutoLock(now, now + 1_000L, AutoLockTimeout.ON_EXIT, returnedFromBackground = true))

    // Timeout checks
    assertFalse(SessionSecurityManager.shouldAutoLock(now, now + 59_999L, AutoLockTimeout.MIN_1, returnedFromBackground = false))
    assertTrue(SessionSecurityManager.shouldAutoLock(now, now + 60_000L, AutoLockTimeout.MIN_1, returnedFromBackground = false))
    assertFalse(SessionSecurityManager.shouldAutoLock(0L, now + 600_000L, AutoLockTimeout.MIN_1, returnedFromBackground = true))

    // Remaining millis & countdown formatting
    assertEquals(0L, SessionSecurityManager.remainingMillis(now, now + 5_000L, AutoLockTimeout.ON_EXIT))
    assertEquals("Locks on exit", SessionSecurityManager.formatCountdown(0L, AutoLockTimeout.ON_EXIT))
    assertEquals(65_000L, SessionSecurityManager.remainingMillis(now, now + 235_000L, AutoLockTimeout.MIN_5))
    assertEquals("1m 05s", SessionSecurityManager.formatCountdown(65_000L, AutoLockTimeout.MIN_5))
    assertEquals("12s", SessionSecurityManager.formatCountdown(12_000L, AutoLockTimeout.MIN_1))
  }

  @Test
  fun `ScheduleFrequency nextRunAfter advances by expected interval days`() {
    val base = 1_760_000_000_000L
    val dayMs = 86_400_000L
    assertEquals(base + dayMs, ScheduleFrequency.DAILY.nextRunAfter(base))
    assertEquals(base + 7L * dayMs, ScheduleFrequency.WEEKLY.nextRunAfter(base))
    assertEquals(base + 14L * dayMs, ScheduleFrequency.BIWEEKLY.nextRunAfter(base))
    assertEquals(base + 30L * dayMs, ScheduleFrequency.MONTHLY.nextRunAfter(base))
  }

  @Test
  fun `SpatialCockpit3DView toggles layers switches camera presets and scrubs timeline`() {
    var configuredBlockId: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          SpatialCockpit3DView(
            blocks = sampleBlocks,
            destinations = sampleDestinations,
            transactions = sampleTransactions,
            defaultCurrency = CurrencyCode.EUR,
            selectedBlockId = "blk_ops",
            selectedDestinationId = null,
            spatialGridEnabled = true,
            isSpatialSessionActive = true,
            onSelectBlock = {},
            onSelectDestination = {},
            onConfigureBlock = { configuredBlockId = it.id },
            onCreateBlock = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_cockpit_3d_view").assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_kpi_strip").assertIsDisplayed()
    composeRule.onNodeWithTag("spatial_cockpit_3d_canvas").assertIsDisplayed()

    composeRule.onNodeWithTag("cockpit_layer_cashflow_trends").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_layer_analytics_net").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_preset_growth").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_preset_top_down").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_forecast_toggle").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_timeline_slider").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_auto_orbit_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_zoom_in_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_reset_camera_button").performScrollTo().performClick()

    composeRule.onNodeWithTag("cockpit_block_inspector").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_configure_block_button").performScrollTo().performClick()
    assertEquals("blk_ops", configuredBlockId)
  }

  @Test
  fun `SpatialCockpit3DView empty state exposes create first block CTA`() {
    var created = false

    composeRule.setContent {
      OistarsXrTheme {
        SpatialCockpit3DView(
          blocks = emptyList(),
          destinations = emptyList(),
          transactions = emptyList(),
          defaultCurrency = CurrencyCode.EUR,
          selectedBlockId = null,
          selectedDestinationId = null,
          spatialGridEnabled = true,
          isSpatialSessionActive = false,
          onSelectBlock = {},
          onSelectDestination = {},
          onCreateBlock = { created = true },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("cockpit_empty_create_block").assertIsDisplayed().performClick()
    assertTrue(created)
  }

  @Test
  fun `PayoutDestinationsScreen switches across tabs and fires workflow callbacks`() {
    var addBeneficiaryClicked = false
    var approvedId: String? = null
    var approveAllCount = 0
    var runScheduleId: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(sampleDestinations),
          beneficiaries = sampleBeneficiaries,
          pendingPayouts = samplePendingPayouts,
          schedules = sampleSchedules,
          onAddDestination = {},
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
          onAddBeneficiary = { addBeneficiaryClicked = true },
          onApproveQueuedPayout = { approvedId = it.id },
          onApproveAllQueuedPayouts = { approveAllCount = it.size },
          onRunScheduleNow = { runScheduleId = it.id },
        )
      }
    }

    composeRule.waitForIdle()

    // Beneficiaries tab
    composeRule.onNodeWithTag("payout_tab_beneficiaries").performClick()
    composeRule.onNodeWithTag("beneficiary_card_ben_1").assertIsDisplayed()
    composeRule.onNodeWithTag("add_beneficiary_button").performClick()
    assertTrue(addBeneficiaryClicked)

    // Approvals tab
    composeRule.onNodeWithTag("payout_tab_approvals").performClick()
    composeRule.onNodeWithTag("approval_queue_item_pending_1").assertIsDisplayed()
    composeRule.onNodeWithTag("approve_payout_pending_1").performClick()
    assertEquals("pending_1", approvedId)
    composeRule.onNodeWithTag("approve_all_payouts_button").performClick()
    assertEquals(2, approveAllCount)

    // Schedules tab
    composeRule.onNodeWithTag("payout_tab_schedules").performClick()
    composeRule.onNodeWithTag("schedule_card_sched_1").assertIsDisplayed()
    composeRule.onNodeWithTag("run_schedule_now_sched_1").performClick()
    assertEquals("sched_1", runScheduleId)
  }

  @Test
  fun `ProfileSettingsScreen displays auto-lock status and updates timeout selection`() {
    var selectedTimeout: AutoLockTimeout? = null

    composeRule.setContent {
      OistarsXrTheme {
        ProfileSettingsScreen(
          firebaseUser = null,
          profile = null,
          isSpatialUiEnabled = false,
          isContent3dEnabled = true,
          autoLockTimeout = AutoLockTimeout.MIN_5,
          sessionCountdownLabel = "4m 12s",
          onSelectAutoLockTimeout = { selectedTimeout = it },
          onSaveProfile = { _, _, _, _, _, _, _, _, _, _ -> },
          onSignOut = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("profile_settings_list")
      .performScrollToNode(hasTestTag("security_gateway_card"))
    composeRule.onNodeWithTag("profile_autolock_status").assertIsDisplayed()
    composeRule.onNodeWithText("Lock Session").assertIsDisplayed()
    composeRule.onNodeWithTag("autolock_option_min_15").performScrollTo().performClick()
    assertEquals(AutoLockTimeout.MIN_15, selectedTimeout)
  }
}
