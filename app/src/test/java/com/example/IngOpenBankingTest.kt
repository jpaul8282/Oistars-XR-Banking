package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.IngAccount
import com.example.data.network.IngAmount
import com.example.data.network.IngBalance
import com.example.data.network.IngBalanceType
import com.example.data.network.IngJsonParser
import com.example.data.network.IngOpenBankingClient
import com.example.data.network.IngStatementFormat
import com.example.data.network.IngTppErrorCode
import com.example.data.network.IngTppErrorException
import com.example.data.network.IngTransactionStatus
import com.example.ui.screens.IngReportingPanel
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.state.IngReportingUiState
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class IngOpenBankingTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `IngJsonParser parses v8_1_1 accounts balances standard extended cards and TPP errors`() {
    val accountsJson = JSONObject(
      """
      {
        "accounts": [
          {
            "resourceId": "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
            "iban": "NL69INGB0123456789",
            "name": "A. Van Dijk",
            "product": "Current Account",
            "currency": "EUR",
            "_links": {
              "balances": { "href": "/v2/openbanking/accounts/7de0041d-4f25-4b6c-a885-0bbeb1eab220/balances" },
              "transactions": {
                "hrefs": [
                  "/v3/openbanking/accounts/7de0041d-4f25-4b6c-a885-0bbeb1eab220/transactions/standard",
                  "/v3/openbanking/accounts/7de0041d-4f25-4b6c-a885-0bbeb1eab220/transactions/extended"
                ]
              }
            }
          }
        ]
      }
      """.trimIndent(),
    )
    val accountsResp = IngJsonParser.parseAccountsResponse(accountsJson)
    assertEquals(1, accountsResp.accounts.size)
    assertEquals("7de0041d-4f25-4b6c-a885-0bbeb1eab220", accountsResp.accounts.first().resourceId)
    assertEquals(2, accountsResp.accounts.first().links.transactionHrefs.size)

    val balancesJson = JSONObject(
      """
      {
        "account": { "iban": "NL69INGB0123456789", "currency": "EUR" },
        "balances": [
          {
            "balanceType": "closingBooked",
            "balanceAmount": { "currency": "EUR", "amount": 12450.75 },
            "referenceDate": "2026-12-18"
          },
          {
            "balanceType": "interimAvailable",
            "balanceAmount": { "currency": "EUR", "amount": -12.34 }
          }
        ]
      }
      """.trimIndent(),
    )
    val balancesResp = IngJsonParser.parseBalancesResponse(balancesJson)
    assertEquals(2, balancesResp.balances.size)
    assertEquals(IngBalanceType.CLOSING_BOOKED, balancesResp.balances[0].balanceType)
    assertEquals(1_245_075L, balancesResp.balances[0].balanceAmount.toCents())
    assertEquals(-1_234L, balancesResp.balances[1].balanceAmount.toCents())
    assertTrue(balancesResp.balances[1].balanceAmount.isDebit)

    val txStdJson = JSONObject(
      """
      {
        "account": { "iban": "NL69INGB0123456789", "currency": "EUR" },
        "transactions": {
          "booked": [
            {
              "transactionId": "trx_001",
              "endToEndId": "E2E-100",
              "bookingDate": "2026-12-18",
              "executionDateTime": "2026-12-18T10:15:30.000Z",
              "transactionAmount": { "currency": "EUR", "amount": -100.12 },
              "creditorName": "Cloud Hosting BV",
              "creditorAccount": { "iban": "NL43INGB0006372146", "bic": "INGBNL2A" },
              "transactionType": "Sepa Credit Transfer",
              "remittanceInformationUnstructured": "Invoice 42"
            }
          ],
          "pending": [
            {
              "transactionId": "trx_002",
              "endToEndId": "Not Provided",
              "executionDateTime": "2026-12-19T08:00:00Z",
              "transactionAmount": { "currency": "EUR", "amount": 500.00 },
              "debtorName": "Stripe Settlement"
            }
          ],
          "_links": { "next": { "href": "/next?cursor=abc" } }
        }
      }
      """.trimIndent(),
    )
    val txStdResp = IngJsonParser.parseTransactionsResponse(txStdJson)
    assertEquals(1, txStdResp.booked.size)
    assertEquals(1, txStdResp.pending.size)
    assertEquals("/next?cursor=abc", txStdResp.nextPageHref)
    val mappedDebit = txStdResp.booked.first().toBankTransaction("7de0041d-4f25-4b6c-a885-0bbeb1eab220", CurrencyCode.EUR)
    assertEquals(TransactionType.PAYOUT.name, mappedDebit.txType)
    assertEquals(10_012L, mappedDebit.amountCents)
    assertEquals(TransactionStatus.COMPLETED.name, mappedDebit.status)
    val mappedPending = txStdResp.pending.first().toBankTransaction("7de0041d-4f25-4b6c-a885-0bbeb1eab220", CurrencyCode.EUR)
    assertEquals(TransactionType.DEPOSIT.name, mappedPending.txType)
    assertEquals(TransactionStatus.PENDING.name, mappedPending.status)

    val txExtJson = JSONObject(
      """
      {
        "transactions": {
          "booked": [
            {
              "transactionId": "trx_ext_1",
              "executionDateTime": "2026-12-18T12:00:00Z",
              "transactionAmount": { "currency": "EUR", "amount": 250.50 },
              "currencyExchange": { "srcCcy": "USD", "xchgRate": 0.92 },
              "purposeCode": "SALA",
              "bankTransactionCode": "PMNT-RCDT-ESCT",
              "ultimateDebtor": "ACME Corp"
            }
          ],
          "pending": []
        }
      }
      """.trimIndent(),
    )
    val txExtResp = IngJsonParser.parseTransactionsResponseV2(txExtJson)
    assertEquals("SALA", txExtResp.booked.first().purposeCode)
    assertEquals("USD", txExtResp.booked.first().currencyExchange?.srcCcy)

    val cardJson = JSONObject(
      """
      {
        "cardAccount": { "maskedPan": "1234*****6789", "currency": "EUR" },
        "cardTransactions": {
          "booked": [
            {
              "cardTransactionId": "card_1",
              "transactionDate": "2026-12-17",
              "transactionAmount": { "currency": "EUR", "amount": -24.99 },
              "maskedPan": "1234*****6789",
              "transactionDetails": "Schiphol Rail"
            }
          ],
          "pending": []
        }
      }
      """.trimIndent(),
    )
    val cardResp = IngJsonParser.parseCardTransactionsResponse(cardJson)
    assertEquals(1, cardResp.booked.size)
    assertEquals("Schiphol Rail", cardResp.booked.first().transactionDetails)

    val tppErrorJson = JSONObject(
      """
      {
        "tppMessages": [
          { "code": "THROTTLING_ERROR", "subcode": "1.1.000", "category": "ERROR", "text": "Rate limited" }
        ]
      }
      """.trimIndent(),
    )
    val messages = IngJsonParser.parseTppMessages(tppErrorJson)
    assertEquals(1, messages.size)
    assertEquals(IngTppErrorCode.THROTTLING_ERROR, messages.first().code)
    assertEquals("1.1.000", messages.first().subcode)
  }

  @Test
  fun `IngOpenBankingClient validates UUID currency UTC date and CAMT bookDate rules`() {
    val nowMs = 1_797_638_400_000L // 2026-12-19T00:00:00Z
    assertEquals(
      "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
      IngOpenBankingClient.validateAccountUuid("7DE0041D-4F25-4B6C-A885-0BBEB1EAB220"),
    )
    assertTrue(runCatching { IngOpenBankingClient.validateAccountUuid("not-a-uuid") }.isFailure)
    assertEquals("EUR", IngOpenBankingClient.validateCurrencyCode("eur"))
    assertTrue(runCatching { IngOpenBankingClient.validateCurrencyCode("EURO") }.isFailure)
    assertEquals("2026-12-18T00:00:00Z", IngOpenBankingClient.validateUtcIsoDateTime("2026-12-18"))
    assertTrue(runCatching { IngOpenBankingClient.validateUtcIsoDateTime("2026-12-18T10:00:00+02:00") }.isFailure)
    assertTrue(IngOpenBankingClient.computeSha256DigestHeader("").startsWith("SHA-256="))

    // CAMT.052 max 7 days old, max +1 day future
    assertEquals("2026-12-15", IngOpenBankingClient.validateStatementBookDate("2026-12-15", IngStatementFormat.CAMT052, nowMs))
    assertTrue(runCatching { IngOpenBankingClient.validateStatementBookDate("2026-12-01", IngStatementFormat.CAMT052, nowMs) }.isFailure)
    assertTrue(runCatching { IngOpenBankingClient.validateStatementBookDate("2026-12-25", IngStatementFormat.CAMT052, nowMs) }.isFailure)

    // CAMT.053 allows older date within 18 months
    assertEquals("2026-01-15", IngOpenBankingClient.validateStatementBookDate("2026-01-15", IngStatementFormat.CAMT053, nowMs))
    assertTrue(runCatching { IngOpenBankingClient.validateStatementBookDate("2024-01-15", IngStatementFormat.CAMT053, nowMs) }.isFailure)
  }

  @Test
  fun `IngOpenBankingClient sends required headers and surfaces TPP errors`() = runTest {
    var capturedHeaders: Map<String, String> = emptyMap()
    val fakeClient = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        capturedHeaders = req.headers.toMap()
        if (req.url.encodedPath.endsWith("/balances")) {
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(429)
            .message("Too Many Requests")
            .header("X-Request-ID", "req-429")
            .body(
              """{"tppMessages":[{"code":"THROTTLING_ERROR","category":"ERROR","text":"Limit exceeded"}]}"""
                .toResponseBody("application/json".toMediaType()),
            )
            .build()
        } else {
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("X-Request-ID", "req-ok")
            .header("X-JWS-Signature", "eyJ..sig")
            .body("""{"accounts":[]}""".toResponseBody("application/json".toMediaType()))
            .build()
        }
      }
      .build()

    val client = IngOpenBankingClient(
      backendBaseUrl = "https://proxy.oistars.test",
      isDebugBuild = false,
      idTokenProvider = { "firebase-id-token" },
      customClient = fakeClient,
    )

    val okResult = client.listAccounts()
    assertTrue(okResult.isSuccess)
    assertEquals("Bearer firebase-id-token", capturedHeaders["Authorization"])
    assertEquals("application/json", capturedHeaders["Content-Type"])
    assertTrue(capturedHeaders["Digest"]?.startsWith("SHA-256=") == true)
    assertFalse(capturedHeaders["X-Request-ID"].isNullOrBlank())
    assertEquals("eyJ..sig", okResult.getOrThrow().meta.xJwsSignature)

    val errResult = client.getAccountBalances("7de0041d-4f25-4b6c-a885-0bbeb1eab220")
    assertTrue(errResult.isFailure)
    val tppEx = errResult.exceptionOrNull() as IngTppErrorException
    assertEquals(429, tppEx.httpStatus)
    assertEquals(IngTppErrorCode.THROTTLING_ERROR, tppEx.messages.first().code)
  }

  @Test
  fun `IngReportingPanel toggles API catalog and renders synced account balances`() {
    var refreshClicked = false
    val state = IngReportingUiState(
      isProxyConfigured = true,
      accounts = listOf(
        IngAccount(
          resourceId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
          iban = "NL69INGB0123456789",
          name = "J. Westerveld",
          currency = "EUR",
          product = "Current Account",
        ),
      ),
      selectedAccountId = "7de0041d-4f25-4b6c-a885-0bbeb1eab220",
      balances = listOf(
        IngBalance(
          balanceType = IngBalanceType.CLOSING_BOOKED,
          balanceAmount = IngAmount("EUR", BigDecimal("4200.50")),
        ),
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          IngReportingPanel(
            state = state,
            defaultCurrency = CurrencyCode.EUR,
            onSyncAccounts = {},
            onSelectAccount = {},
            onLoadBalancesAndTx = { refreshClicked = true },
            onLoadCardTransactions = {},
            onLoadStatement = { _, _, _ -> },
            onImportTransactions = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("ing_reporting_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("ing_balance_card_closingBooked").assertIsDisplayed()
    composeRule.onNodeWithTag("ing_refresh_account_button").performClick()
    assertTrue(refreshClicked)
    composeRule.onNodeWithTag("ing_toggle_catalog_button").performClick()
    composeRule.onNodeWithTag("ing_endpoint_catalog").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `PayoutDestinationsScreen opens ING API tab cleanly`() {
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(emptyList()),
          onAddDestination = {},
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("payout_tab_ing_reporting").performClick()
    composeRule.onNodeWithTag("ing_reporting_panel").assertIsDisplayed()
    composeRule.onNodeWithTag("ing_empty_accounts_card").assertIsDisplayed()
    composeRule.onNodeWithText("SPEC FUSED").assertIsDisplayed()
  }
}
