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
import com.example.data.model.AccentColorKey
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.network.FxRatesClient
import com.example.data.network.FxRatesParser
import com.example.data.network.FxRatesSnapshot
import com.example.data.network.IngAccount
import com.example.data.network.IngAmount
import com.example.data.network.IngBalance
import com.example.data.network.IngBalanceType
import com.example.data.network.buildCurrencyNodeSummaries
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialCockpit3DView
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class MultiCurrencyFxCockpitTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleSnapshot = FxRatesSnapshot(
    baseCurrency = "EUR",
    rates = mapOf(
      "USD" to 1.08,
      "GBP" to 0.85,
      "CHF" to 0.94,
      "JPY" to 163.50,
    ),
    asOfDate = "2026-12-18",
  )

  @Test
  fun `FxRatesParser parses valid Frankfurter payload and filters bad entries`() {
    val snap = FxRatesParser.parseLatest(
      JSONObject(
        """
        {
          "amount": 1.0,
          "base": "eur",
          "date": "2026-12-18",
          "rates": {
            "USD": 1.0842,
            "GBP": 0.8315,
            "BADKEY": 1.2,
            "CHF": -0.5
          }
        }
        """.trimIndent(),
      ),
    )
    assertEquals("EUR", snap.baseCurrency)
    assertEquals("2026-12-18", snap.asOfDate)
    assertEquals(1.0842, snap.rates["USD"] ?: 0.0, 0.0001)
    assertEquals(0.8315, snap.rates["GBP"] ?: 0.0, 0.0001)
    assertFalse(snap.rates.containsKey("BADKEY"))
    assertFalse(snap.rates.containsKey("CHF"))

    assertTrue(
      runCatching {
        FxRatesParser.parseLatest(JSONObject("""{"base":"EURO","rates":{}}"""))
      }.isFailure,
    )
  }

  @Test
  fun `FxRatesSnapshot computes accurate conversions and cross rates`() {
    assertEquals(1.0, sampleSnapshot.rateFromBase("EUR") ?: 0.0, 0.0001)
    assertEquals(1.08, sampleSnapshot.rateFromBase("usd") ?: 0.0, 0.0001)
    assertEquals(1.0 / 1.08, sampleSnapshot.rateToBase("USD") ?: 0.0, 0.0001)

    // 108.00 USD at 1.08 USD/EUR = 100.00 EUR
    assertEquals(10_000L, sampleSnapshot.convertToBaseCents(10_800L, "USD"))
    // 108.00 USD -> GBP: 108 * (0.85 / 1.08) = 85.00 GBP
    assertEquals(8_500L, sampleSnapshot.convertBetweenCents(10_800L, "USD", "GBP"))
    assertEquals(0.85 / 1.08, sampleSnapshot.crossRate("USD", "GBP") ?: 0.0, 0.0001)
    assertNull(sampleSnapshot.convertToBaseCents(10_000L, "SEK"))
  }

  @Test
  fun `FxRatesClient enforces HTTPS validates ISO codes and requests latest rates`() = runTest {
    val httpRejected = FxRatesClient(baseUrl = "http://api.frankfurter.dev")
      .fetchLatestRates("EUR")
    assertTrue(httpRejected.isFailure)

    var requestedUrl = ""
    val fakeOkHttp = OkHttpClient.Builder()
      .addInterceptor { chain ->
        requestedUrl = chain.request().url.toString()
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(
            """{"base":"EUR","date":"2026-12-18","rates":{"USD":1.09,"GBP":0.84}}"""
              .toResponseBody("application/json".toMediaType()),
          )
          .build()
      }
      .build()

    val client = FxRatesClient(customClient = fakeOkHttp)
    assertTrue(client.fetchLatestRates("INVALID").isFailure)
    assertEquals("", requestedUrl)

    val result = client.fetchLatestRates("eur", listOf("USD", "GBP", "EUR"))
    assertTrue(result.isSuccess)
    assertEquals("EUR", result.getOrThrow().baseCurrency)
    assertEquals(1.09, result.getOrThrow().rateFromBase("USD") ?: 0.0, 0.0001)
    assertTrue(requestedUrl.startsWith("https://api.frankfurter.dev/v1/latest?from=EUR&to=GBP"))
  }

  @Test
  fun `buildCurrencyNodeSummaries aggregates blocks and ING balances with live FX`() {
    val blocks = listOf(
      BankingBlock(id = "b_eur", blockName = "Core EUR", currency = "EUR", balanceCents = 100_000L),
      BankingBlock(id = "b_usd", blockName = "US Ops", currency = "USD", balanceCents = 108_000L),
      BankingBlock(id = "b_gbp", blockName = "UK Reserve", currency = "GBP", balanceCents = 85_000L),
    )
    val ingAccounts = listOf(
      IngAccount(
        resourceId = "ing-eur-1",
        iban = "NL69INGB0123456789",
        name = "ING EUR",
        currency = "EUR",
        product = "Current Account",
      ),
    )
    val ingBalances = listOf(
      IngBalance(
        balanceType = IngBalanceType.CLOSING_BOOKED,
        balanceAmount = IngAmount("EUR", BigDecimal("500.00")),
      ),
    )

    val nodes = buildCurrencyNodeSummaries(
      blocks = blocks,
      ingAccounts = ingAccounts,
      ingBalances = ingBalances,
      selectedIngAccountId = "ing-eur-1",
      baseCurrency = CurrencyCode.EUR,
      fxSnapshot = sampleSnapshot,
    )

    assertEquals(3, nodes.size)
    val eur = nodes.first { it.currencyCode == "EUR" }
    val usd = nodes.first { it.currencyCode == "USD" }
    val gbp = nodes.first { it.currencyCode == "GBP" }

    assertTrue(eur.isBaseCurrency)
    assertEquals(150_000L, eur.nativeTotalCents) // 1000 block + 500 ING
    assertEquals(1, eur.ingAccountCount)
    assertEquals(100_000L, usd.convertedToBaseCents)
    assertEquals(100_000L, gbp.convertedToBaseCents)
    assertEquals(1.0f, nodes.sumOf { it.shareFraction.toDouble() }.toFloat(), 0.01f)

    // Without FX snapshot, foreign nodes report null convertedToBaseCents (never fake rates)
    val offlineNodes = buildCurrencyNodeSummaries(
      blocks = blocks,
      ingAccounts = emptyList(),
      ingBalances = emptyList(),
      selectedIngAccountId = null,
      baseCurrency = CurrencyCode.EUR,
      fxSnapshot = null,
    )
    val offlineUsd = offlineNodes.first { it.currencyCode == "USD" }
    assertFalse(offlineUsd.hasLiveRate)
    assertNull(offlineUsd.convertedToBaseCents)
  }

  @Test
  fun `SpatialCockpit3DView shows multi-currency FX ticker sphere inspector and refresh action`() {
    var refreshed = false
    val blocks = listOf(
      BankingBlock(
        id = "b_eur",
        blockName = "Euro Treasury",
        blockType = BlockType.TREASURY.name,
        balanceCents = 500_000L,
        allocatedLimitCents = 800_000L,
        currency = "EUR",
        accentColorKey = AccentColorKey.CYAN.name,
        status = BlockStatus.ACTIVE.name,
      ),
      BankingBlock(
        id = "b_usd",
        blockName = "Dollar Float",
        blockType = BlockType.OPERATING.name,
        balanceCents = 216_000L,
        allocatedLimitCents = 500_000L,
        currency = "USD",
        accentColorKey = AccentColorKey.EMERALD.name,
        status = BlockStatus.ACTIVE.name,
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          SpatialCockpit3DView(
            blocks = blocks,
            destinations = emptyList(),
            transactions = emptyList(),
            defaultCurrency = CurrencyCode.EUR,
            selectedBlockId = null,
            selectedDestinationId = null,
            spatialGridEnabled = true,
            isSpatialSessionActive = true,
            onSelectBlock = {},
            onSelectDestination = {},
            fxRatesSnapshot = sampleSnapshot,
            onRefreshFxRates = { refreshed = true },
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("cockpit_layer_fx_currency_spheres").assertIsDisplayed()
    composeRule.onNodeWithText("LIQUIDITY (FX)").assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_fx_ticker_strip").assertIsDisplayed()
    composeRule.onNodeWithText("LIVE FX · 2026-12-18").assertIsDisplayed()

    composeRule.onNodeWithTag("cockpit_fx_chip_usd").performClick()
    composeRule.onNodeWithTag("cockpit_currency_inspector").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("≈ €2,000.00 EUR").assertIsDisplayed()

    composeRule.onNodeWithTag("cockpit_refresh_fx_button").performScrollTo().performClick()
    assertTrue(refreshed)
  }

  @Test
  fun `SpatialCockpit3DView reports offline FX state without fake conversion rates`() {
    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          SpatialCockpit3DView(
            blocks = listOf(
              BankingBlock(id = "b_usd", blockName = "US Ops", currency = "USD", balanceCents = 100_000L),
            ),
            destinations = emptyList(),
            transactions = emptyList(),
            defaultCurrency = CurrencyCode.EUR,
            selectedBlockId = null,
            selectedDestinationId = null,
            spatialGridEnabled = true,
            isSpatialSessionActive = false,
            onSelectBlock = {},
            onSelectDestination = {},
            fxRatesSnapshot = null,
            fxErrorMessage = "Network unreachable",
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("FX OFFLINE").assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_fx_chip_usd").performClick()
    composeRule.onNodeWithTag("cockpit_currency_inspector").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Live FX rate unavailable", substring = true).assertIsDisplayed()
  }
}
