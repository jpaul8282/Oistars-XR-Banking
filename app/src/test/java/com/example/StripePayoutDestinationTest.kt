package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.VerificationStatus
import com.example.data.network.BillingBackendClient
import com.example.ui.screens.PayoutDestinationDialog
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StripePayoutDestinationTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `stripe token and external account validators accept safe IDs and reject secrets`() {
    assertTrue(SensitiveInputValidator.isValidStripeExternalAccountId("ba_1QStripe9988"))
    assertTrue(SensitiveInputValidator.isValidStripeExternalAccountId("card_1QInstant0011"))
    assertTrue(SensitiveInputValidator.isValidStripeBankToken("btok_test_us_checking"))
    assertFalse(SensitiveInputValidator.isValidStripeExternalAccountId("sk_live_51N9xSecret999"))
    assertFalse(SensitiveInputValidator.isValidStripeBankToken("sk_live_51N9xSecret999"))
    assertTrue(SensitiveInputValidator.containsDisallowedSensitiveData("sk_live_51N9xSecret999"))
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData("ba_1QStripe9988"))

    val stripeDest = PayoutDestination(
      id = "stripe_ba_1QStripe9988",
      label = "Stripe Connect Treasury",
      institutionName = "Stripe Express Bank",
      railType = PayoutRailType.STRIPE.name,
      accountLast4 = "9988",
      stripeExternalAccountId = "ba_1QStripe9988",
      currency = CurrencyCode.USD.name,
      verificationStatus = VerificationStatus.VERIFIED.name,
    )
    assertTrue(stripeDest.isStripeLinked)
    assertEquals(PayoutRailType.STRIPE, stripeDest.railEnum)
  }

  @Test
  fun `billing backend client links and lists Stripe payout destinations with auth and idempotency`() = runBlocking {
    var capturedPath = ""
    var capturedAuth = ""
    var capturedIdempotency = ""

    val mockInterceptor = Interceptor { chain ->
      val req = chain.request()
      capturedPath = req.url.encodedPath
      capturedAuth = req.header("Authorization").orEmpty()
      capturedIdempotency = req.header("Idempotency-Key").orEmpty()

      val payload = when (capturedPath) {
        "/api/v1/payout-destinations/stripe" -> {
          if (req.method == "POST") {
            """
            {
              "destinationId": "stripe_ba_attached_1",
              "stripeExternalAccountId": "ba_attached_1",
              "label": "Stripe Connect Treasury",
              "institutionName": "Stripe Express Bank",
              "last4": "8844",
              "routingHint": "•••• 0000",
              "currency": "USD",
              "primaryDefault": true,
              "verificationStatus": "VERIFIED"
            }
            """.trimIndent()
          } else {
            """
            {
              "connectedAccountConfigured": true,
              "destinations": [
                {
                  "destinationId": "stripe_ba_attached_1",
                  "stripeExternalAccountId": "ba_attached_1",
                  "label": "Stripe Connect Treasury",
                  "institutionName": "Stripe Express Bank",
                  "last4": "8844",
                  "routingHint": "•••• 0000",
                  "currency": "USD",
                  "primaryDefault": true,
                  "verificationStatus": "VERIFIED"
                }
              ]
            }
            """.trimIndent()
          }
        }
        else -> "{}"
      }

      Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(if (req.method == "POST") 201 else 200)
        .message("OK")
        .body(payload.toResponseBody("application/json".toMediaType()))
        .build()
    }

    val client = BillingBackendClient(
      baseUrl = "https://billing.oistars.example",
      certPinsCsv = "",
      isDebugBuild = false,
      idTokenProvider = { "firebase_id_token_xyz" },
      customClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build(),
    )

    val linked = client.linkStripeDestination(
      externalAccountToken = "btok_test_us_checking",
      label = "Stripe Connect Treasury",
      currency = "USD",
      primaryDefault = true,
      idempotencyKey = "idem_android_stripe_1",
    ).getOrThrow()

    assertEquals("/api/v1/payout-destinations/stripe", capturedPath)
    assertEquals("Bearer firebase_id_token_xyz", capturedAuth)
    assertEquals("idem_android_stripe_1", capturedIdempotency)
    assertEquals("ba_attached_1", linked.stripeExternalAccountId)
    assertEquals("8844", linked.last4)

    val listed = client.listStripeDestinations().getOrThrow()
    assertTrue(listed.connectedAccountConfigured)
    assertEquals(1, listed.destinations.size)
    assertEquals("ba_attached_1", listed.destinations.first().stripeExternalAccountId)
  }

  @Test
  fun `payout destinations screen and dialog link Stripe destination and block secret keys`() {
    val existingStripe = PayoutDestination(
      id = "stripe_ba_1QStripe9988",
      label = "Stripe Connect Treasury",
      institutionName = "Stripe Express Bank",
      railType = PayoutRailType.STRIPE.name,
      accountLast4 = "9988",
      stripeExternalAccountId = "ba_1QStripe9988",
      currency = CurrencyCode.USD.name,
      primaryDefault = true,
      verificationStatus = VerificationStatus.VERIFIED.name,
    )

    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(listOf(existingStripe)),
          isBackendConfigured = true,
          onAddDestination = {},
          onLinkStripeDestination = {},
          onSyncStripeDestinations = {},
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithTag("stripe_payout_rail_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("link_stripe_destination_button").assertIsDisplayed()
    composeRule.onNodeWithTag("sync_stripe_destinations_button").assertIsDisplayed()
    composeRule.onNodeWithText("STRIPE LIVE").assertIsDisplayed()
    composeRule.onNodeWithTag("destinations_list")
      .performScrollToNode(hasTestTag("destination_card_stripe_ba_1QStripe9988"))
    composeRule.onNodeWithText("ba_1••9988").assertIsDisplayed()
  }

  @Test
  fun `payout destination dialog validates Stripe account ID and rejects sk_live secrets`() {
    var createdRail: PayoutRailType? = null
    var createdExtId: String? = null
    var createdLast4: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationDialog(
          existing = null,
          defaultCurrency = CurrencyCode.USD,
          initialRail = PayoutRailType.STRIPE,
          isBackendConfigured = true,
          onDismiss = {},
          onConfirmCreate = { _, _, rail, last4, _, _, _, stripeExtId, _ ->
            createdRail = rail
            createdLast4 = last4
            createdExtId = stripeExtId
          },
          onConfirmUpdate = { _, _, _, _, _, _, _, _ -> },
        )
      }
    }

    composeRule.onNodeWithTag("destination_stripe_id_input").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("destination_last4_input").performScrollTo().performTextInput("8844")

    // Entering a Stripe secret key must be rejected by DLP
    composeRule.onNodeWithTag("destination_stripe_id_input")
      .performScrollTo()
      .performTextInput("sk_live_51N9xForbidden999")
    composeRule.onNodeWithTag("confirm_destination_button").performClick()
    composeRule.onNodeWithText("Never enter Stripe secret keys (sk_*/rk_*), raw cards, or raw IBANs.")
      .performScrollTo()
      .assertIsDisplayed()

    // Replacing with a valid Stripe External Account ID succeeds
    composeRule.onNodeWithTag("destination_stripe_id_input")
      .performScrollTo()
      .performTextReplacement("ba_1QStripeBank8844")
    composeRule.onNodeWithTag("confirm_destination_button").performClick()

    assertEquals(PayoutRailType.STRIPE, createdRail)
    assertEquals("8844", createdLast4)
    assertEquals("ba_1QStripeBank8844", createdExtId)
  }
}
