package com.example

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
import androidx.compose.ui.test.performTextInput
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.SpendingCapStatus
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.UserProfile
import com.example.data.model.computeBlockSpendingHealth
import com.example.data.network.IngAccount
import com.example.data.network.IngAmount
import com.example.data.network.IngBalance
import com.example.data.network.IngBalanceType
import com.example.data.network.IngJsonParser
import com.example.data.network.IngLedgerEntryPayload
import com.example.data.network.IngOAuthStatus
import com.example.data.network.IngOpenBankingClient
import com.example.data.network.IngReconciliationSummary
import com.example.ui.screens.IngReportingPanel
import com.example.ui.screens.SpatialVaultScreen
import com.example.ui.state.IngReportingUiState
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialCockpit3DView
import com.google.firebase.Timestamp
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class OAuthCapsAndCockpitTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int = 12): Long =
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      set(year, monthZeroBased, day, hour, 0, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis

  @Test
  fun `computeBlockSpendingHealth evaluates NO_CAP HEALTHY WARNING EXCEEDED and filters transactions`() {
    val nowMs = utcMillis(2026, Calendar.DECEMBER, 19)
    val thisMonth = Timestamp(Date(utcMillis(2026, Calendar.DECEMBER, 10)))
    val prevMonth = Timestamp(Date(utcMillis(2026, Calendar.NOVEMBER, 28)))

    val noCapBlock = BankingBlock(
      id = "blk_nocap",
      blockName = "Reserve",
      currency = "EUR",
      monthlySpendingCapCents = null,
    )
    val txList = listOf(
      BankTransaction(
        id = "t1",
        txType = TransactionType.PAYOUT.name,
        amountCents = 70_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = thisMonth,
      ),
      BankTransaction(
        id = "t2",
        txType = TransactionType.BILLING_SETTLEMENT.name,
        amountCents = 5_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.PENDING.name,
        createdAt = thisMonth,
      ),
      // Cancelled payout must be ignored
      BankTransaction(
        id = "t3",
        txType = TransactionType.PAYOUT.name,
        amountCents = 500_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.CANCELLED.name,
        createdAt = thisMonth,
      ),
      // Deposit & internal transfer must be ignored
      BankTransaction(
        id = "t4",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 200_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = thisMonth,
      ),
      BankTransaction(
        id = "t5",
        txType = TransactionType.BLOCK_TRANSFER.name,
        amountCents = 200_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = thisMonth,
      ),
      // Previous month payout must be ignored
      BankTransaction(
        id = "t6",
        txType = TransactionType.PAYOUT.name,
        amountCents = 300_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = prevMonth,
      ),
      // Name fallback match (no sourceBlockId)
      BankTransaction(
        id = "t7",
        txType = TransactionType.PAYOUT.name,
        amountCents = 10_000L,
        sourceBlockId = null,
        sourceBlockName = "Reserve",
        status = TransactionStatus.COMPLETED.name,
        createdAt = thisMonth,
      ),
    )

    val noCapHealth = computeBlockSpendingHealth(noCapBlock, txList, nowMs)
    assertEquals(SpendingCapStatus.NO_CAP, noCapHealth.status)
    assertEquals(10_000L, noCapHealth.spentThisMonthCents)
    assertNull(noCapHealth.capCents)

    val healthyBlock = BankingBlock(
      id = "blk_ops",
      blockName = "Ops",
      currency = "EUR",
      monthlySpendingCapCents = 200_000L,
      alertThresholdPercent = 80L,
    )
    val healthy = computeBlockSpendingHealth(healthyBlock, txList, nowMs)
    assertEquals(75_000L, healthy.spentThisMonthCents)
    assertEquals(37, healthy.utilizationPercent)
    assertEquals(SpendingCapStatus.HEALTHY, healthy.status)

    // Custom 70% threshold triggers WARNING at 75%
    val warningBlock = healthyBlock.copy(
      monthlySpendingCapCents = 100_000L,
      alertThresholdPercent = 70L,
    )
    val warning = computeBlockSpendingHealth(warningBlock, txList, nowMs)
    assertEquals(75, warning.utilizationPercent)
    assertEquals(SpendingCapStatus.WARNING, warning.status)

    // Exceeding cap triggers EXCEEDED
    val exceededBlock = healthyBlock.copy(
      monthlySpendingCapCents = 60_000L,
      alertThresholdPercent = 80L,
    )
    val exceeded = computeBlockSpendingHealth(exceededBlock, txList, nowMs)
    assertEquals(SpendingCapStatus.EXCEEDED, exceeded.status)
    assertEquals(1f, exceeded.utilizationFraction, 0.0001f)
  }

  @Test
  fun `IngJsonParser parses spec status OAuth status authorize response and reconciliation summary`() {
    val spec = IngJsonParser.parseSpecStatus(
      JSONObject(
        """
        {
          "title": "Real-time Account Reporting API",
          "version": "8.1.1",
          "baseUrl": "https://api.ing.com",
          "scopes": ["payment-accounts:balances:view"],
          "configured": true,
          "oauthConfigured": true,
          "oauthConnected": true,
          "storeAdapter": "firestore",
          "missingRequirements": [],
          "missingOAuthRequirements": ["ING_CLIENT_SECRET"]
        }
        """.trimIndent(),
      ),
    )
    assertTrue(spec.configured)
    assertTrue(spec.oauthConfigured)
    assertTrue(spec.oauthConnected)
    assertEquals("firestore", spec.storeAdapter)
    assertEquals(listOf("ING_CLIENT_SECRET"), spec.missingOAuthRequirements)

    val oauthStatus = IngJsonParser.parseOAuthStatus(
      JSONObject(
        """
        {
          "connected": true,
          "hasRefreshToken": true,
          "expiresAtMs": 1798000000000,
          "expiresInSeconds": 840,
          "scopes": ["payment-accounts:balances:view", "payment-accounts:transactions:view"],
          "oauthConfigured": true,
          "staticTokenConfigured": false,
          "updatedAtMs": 1797999160000
        }
        """.trimIndent(),
      ),
    )
    assertTrue(oauthStatus.connected)
    assertTrue(oauthStatus.hasRefreshToken)
    assertEquals(840L, oauthStatus.expiresInSeconds)
    assertEquals(2, oauthStatus.scopes.size)

    val authorize = IngJsonParser.parseOAuthAuthorizeResponse(
      JSONObject(
        """
        {
          "authorizationUrl": "https://api.ing.com/oauth2/authorize?state=xyz",
          "state": "xyz",
          "redirectUri": "https://oistars.example/callback",
          "scopes": ["payment-accounts:balances:view"],
          "expiresAtMs": 1798000600000
        }
        """.trimIndent(),
      ),
    )
    assertEquals("https://api.ing.com/oauth2/authorize?state=xyz", authorize.authorizationUrl)
    assertEquals("xyz", authorize.state)

    val recon = IngJsonParser.parseReconciliationSummary(
      JSONObject(
        """
        {
          "accountId": "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
          "currency": "EUR",
          "bookedBalanceCents": 1250000,
          "balanceType": "closingBooked",
          "matchedCount": 4,
          "unmatchedIngCount": 1,
          "unmatchedLedgerCount": 0,
          "totalIngTransactions": 5,
          "totalLedgerEntries": 4,
          "ingNetCents": 55000,
          "ledgerNetCents": 50000,
          "discrepancyCents": 5000,
          "lastSyncedAtIso": "2026-12-19T01:00:00Z"
        }
        """.trimIndent(),
      ),
    )
    assertEquals(1_250_000L, recon.bookedBalanceCents)
    assertEquals(4, recon.matchedCount)
    assertEquals(1, recon.unmatchedIngCount)
    assertEquals(5_000L, recon.discrepancyCents)
  }

  @Test
  fun `IngOpenBankingClient routes OAuth2 and reconciliation POST requests with validation`() = runTest {
    val calls = mutableListOf<Triple<String, String, String>>()
    val fakeClient = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val bodyText = req.body?.let { body ->
          Buffer().apply { body.writeTo(this) }.readUtf8()
        }.orEmpty()
        calls.add(Triple(req.method, req.url.encodedPath, bodyText))
        val json = when (req.url.encodedPath) {
          "/api/v1/ing/oauth/authorize" -> """
            {"authorizationUrl":"https://api.ing.com/oauth2/authorize?state=s1","state":"s1","redirectUri":"https://app.test/cb","scopes":["payment-accounts:balances:view"]}
          """.trimIndent()
          "/api/v1/ing/oauth/exchange",
          "/api/v1/ing/oauth/refresh",
          -> """{"connected":true,"hasRefreshToken":true,"oauthConfigured":true}"""
          "/api/v1/ing/oauth/disconnect" -> """{"connected":false,"hasRefreshToken":false,"oauthConfigured":true}"""
          "/api/v1/ing/reconcile" -> """{"accountId":"7de0041d-4f25-4b6c-a885-0bbeb1eab220","currency":"EUR","matchedCount":1,"discrepancyCents":0}"""
          else -> "{}"
        }
        Response.Builder()
          .request(req)
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(json.toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    val client = IngOpenBankingClient(
      backendBaseUrl = "https://proxy.oistars.test",
      isDebugBuild = false,
      idTokenProvider = { "fb-token" },
      customClient = fakeClient,
    )

    // Blank code/state rejected locally before hitting network
    val blankExchange = client.exchangeOAuthCode("  ", "state-1")
    assertTrue(blankExchange.isFailure)
    assertTrue(calls.isEmpty())

    val authRes = client.startOAuthAuthorize(redirectUri = "https://app.test/cb")
    assertTrue(authRes.isSuccess)
    assertEquals("s1", authRes.getOrThrow().state)

    val exRes = client.exchangeOAuthCode("code-123", "s1")
    assertTrue(exRes.isSuccess)
    assertTrue(exRes.getOrThrow().connected)

    val refRes = client.refreshOAuthToken()
    assertTrue(refRes.isSuccess)

    val discRes = client.disconnectOAuth()
    assertTrue(discRes.isSuccess)
    assertFalse(discRes.getOrThrow().connected)

    val recRes = client.reconcileAccount(
      accountId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
      currency = "eur",
      ledgerEntries = listOf(
        IngLedgerEntryPayload(
          id = "tx_1",
          referenceCode = "OBX-10001",
          amountCents = 12_500L,
          txType = TransactionType.PAYOUT.name,
          currency = "EUR",
        ),
      ),
    )
    assertTrue(recRes.isSuccess)
    assertEquals(1, recRes.getOrThrow().matchedCount)

    val paths = calls.map { "${it.first} ${it.second}" }
    assertEquals(
      listOf(
        "POST /api/v1/ing/oauth/authorize",
        "POST /api/v1/ing/oauth/exchange",
        "POST /api/v1/ing/oauth/refresh",
        "POST /api/v1/ing/oauth/disconnect",
        "POST /api/v1/ing/reconcile",
      ),
      paths,
    )
    val reconcilePayload = JSONObject(calls.last().third)
    assertEquals("EUR", reconcilePayload.getString("currency"))
    assertEquals(1, reconcilePayload.getJSONArray("ledgerEntries").length())
  }

  @Test
  fun `IngReportingPanel handles OAuth2 connect dialog and reconciliation summary`() {
    var exchangedCode = ""
    var exchangedState = ""
    var connectClicked = false
    var refreshClicked = false
    var disconnectClicked = false
    var reconcileClicked = false

    val disconnectedState = IngReportingUiState(
      isProxyConfigured = true,
      oauthStatus = IngOAuthStatus(connected = false, oauthConfigured = true),
      accounts = listOf(
        IngAccount(
          resourceId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
          iban = "NL69INGB0123456789",
          name = "Treasury EUR",
          currency = "EUR",
          product = "Current Account",
        ),
      ),
      selectedAccountId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
      lastReconciliation = IngReconciliationSummary(
        accountId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
        currency = "EUR",
        matchedCount = 3,
        unmatchedIngCount = 1,
        unmatchedLedgerCount = 2,
        discrepancyCents = 4_500L,
        lastSyncedAtIso = "2026-12-19T01:00:00Z",
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          IngReportingPanel(
            state = disconnectedState,
            defaultCurrency = CurrencyCode.EUR,
            onSyncAccounts = {},
            onSelectAccount = {},
            onLoadBalancesAndTx = {},
            onLoadCardTransactions = {},
            onLoadStatement = { _, _, _ -> },
            onImportTransactions = {},
            onConnectOAuth = { connectClicked = true },
            onCompleteOAuthExchange = { code, state ->
              exchangedCode = code
              exchangedState = state
            },
            onRefreshOAuth = { refreshClicked = true },
            onDisconnectOAuth = { disconnectClicked = true },
            onReconcileAccount = { reconcileClicked = true },
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("ing_oauth_card").assertIsDisplayed()
    composeRule.onNodeWithTag("ing_oauth_connect_button").performClick()
    assertTrue(connectClicked)

    composeRule.onNodeWithTag("ing_reconcile_button").performScrollTo().performClick()
    assertTrue(reconcileClicked)
    composeRule.onNodeWithTag("ing_reconciliation_summary_card").performScrollTo().assertIsDisplayed()

    composeRule.onNodeWithTag("ing_oauth_complete_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("ing_oauth_code_input").performTextInput("auth-code-99")
    composeRule.onNodeWithTag("ing_oauth_state_input").performTextInput("csrf-state-88")
    composeRule.onNodeWithTag("ing_oauth_exchange_submit_button").performClick()
    assertEquals("auth-code-99", exchangedCode)
    assertEquals("csrf-state-88", exchangedState)
    assertFalse(refreshClicked)
    assertFalse(disconnectClicked)
  }

  @Test
  fun `IngReportingPanel shows Refresh and Disconnect when OAuth2 is connected`() {
    var refreshed = false
    var disconnected = false

    composeRule.setContent {
      OistarsXrTheme {
        IngReportingPanel(
          state = IngReportingUiState(
            isProxyConfigured = true,
            oauthStatus = IngOAuthStatus(
              connected = true,
              hasRefreshToken = true,
              oauthConfigured = true,
              expiresInSeconds = 900L,
            ),
          ),
          defaultCurrency = CurrencyCode.EUR,
          onSyncAccounts = {},
          onSelectAccount = {},
          onLoadBalancesAndTx = {},
          onLoadCardTransactions = {},
          onLoadStatement = { _, _, _ -> },
          onImportTransactions = {},
          onRefreshOAuth = { refreshed = true },
          onDisconnectOAuth = { disconnected = true },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("ing_oauth_refresh_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("ing_oauth_disconnect_button").assertIsDisplayed().performClick()
    assertTrue(refreshed)
    assertTrue(disconnected)
  }

  @Test
  fun `SpatialCockpit3DView renders live ING nodes and pending approval halo inspector`() {
    var openedApprovals = false
    val blocks = listOf(
      BankingBlock(
        id = "blk_ops",
        blockName = "Treasury Ops",
        blockType = BlockType.OPERATING.name,
        balanceCents = 500_000L,
        allocatedLimitCents = 800_000L,
        currency = "EUR",
        accentColorKey = AccentColorKey.CYAN.name,
        status = BlockStatus.ACTIVE.name,
        monthlySpendingCapCents = 100_000L,
        alertThresholdPercent = 80L,
      ),
    )
    val tx = listOf(
      BankTransaction(
        id = "tx_cap",
        txType = TransactionType.PAYOUT.name,
        amountCents = 90_000L,
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(Date()),
      ),
    )
    val alertMap = mapOf("blk_ops" to computeBlockSpendingHealth(blocks.first(), tx))

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          SpatialCockpit3DView(
            blocks = blocks,
            destinations = emptyList(),
            transactions = tx,
            defaultCurrency = CurrencyCode.EUR,
            selectedBlockId = null,
            selectedDestinationId = null,
            spatialGridEnabled = true,
            isSpatialSessionActive = true,
            onSelectBlock = {},
            onSelectDestination = {},
            ingAccounts = listOf(
              IngAccount(
                resourceId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
                iban = "NL69INGB0123456789",
                name = "ING Wholesale",
                currency = "EUR",
                product = "Current Account",
              ),
            ),
            ingBalances = listOf(
              IngBalance(
                balanceType = IngBalanceType.CLOSING_BOOKED,
                balanceAmount = IngAmount("EUR", BigDecimal("18500.00")),
              ),
            ),
            selectedIngAccountId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
            pendingApprovalCount = 2,
            pendingApprovalTotalCents = 145_000L,
            blockSpendingAlerts = alertMap,
            onOpenApprovals = { openedApprovals = true },
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("cockpit_layer_ing_live_nodes").assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_pending_approval_badge").performScrollTo().assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("cockpit_approval_halo_inspector").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_review_approvals_button").performScrollTo().performClick()
    assertTrue(openedApprovals)
  }

  @Test
  fun `SpatialVaultScreen displays monthly spending cap alert banner and block status`() {
    val block = BankingBlock(
      id = "blk_ops",
      blockName = "Treasury Ops",
      blockType = BlockType.OPERATING.name,
      balanceCents = 400_000L,
      allocatedLimitCents = 600_000L,
      currency = "EUR",
      monthlySpendingCapCents = 100_000L,
      alertThresholdPercent = 80L,
    )
    val tx = listOf(
      BankTransaction(
        id = "tx_big",
        title = "Server Fleet",
        txType = TransactionType.PAYOUT.name,
        amountCents = 110_000L,
        currency = "EUR",
        sourceBlockId = "blk_ops",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(Date()),
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        SpatialVaultScreen(
          profile = UserProfile(preferredCurrency = "EUR"),
          blocksState = UiState.Success(listOf(block)),
          transactions = tx,
          selectedBlockId = null,
          isSpatialSessionActive = true,
          onSelectBlock = {},
          onOpenCreateBlock = {},
          onOpenEditBlock = {},
          onDeleteBlock = {},
          onQuickTransaction = {},
          onInitializeStarterVault = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_vault_list")
      .performScrollToNode(hasTestTag("monthly_cap_alerts_banner"))
    composeRule.onNodeWithTag("monthly_cap_alerts_banner").assertIsDisplayed()
    composeRule.onNodeWithText("1 block(s) exceeded monthly cap").assertIsDisplayed()
    composeRule.onNodeWithTag("spatial_vault_list")
      .performScrollToNode(hasTestTag("banking_block_card_blk_ops"))
    composeRule.onNodeWithTag("banking_block_card_blk_ops").assertIsDisplayed()
    composeRule.onNodeWithTag("block_cap_status_blk_ops", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithText("Cap Exceeded", substring = true, useUnmergedTree = true).assertIsDisplayed()
  }
}
