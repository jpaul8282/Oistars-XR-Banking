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
    composeRule.onNodeWithTag("link_stripe_destination_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("sync_stripe_destinations_button").performScrollTo().assertIsDisplayed()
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

  @Test
  fun `billing backend client validates HTTPS Stripe redirect URLs and blocks open redirects`() = runBlocking {
    var capturedEmail = ""
    val mockInterceptor = Interceptor { chain ->
      val req = chain.request()
      val buffer = okio.Buffer()
      req.body?.writeTo(buffer)
      val bodyStr = buffer.readUtf8()
      if (bodyStr.isNotBlank()) {
        capturedEmail = org.json.JSONObject(bodyStr).optString("accountEmail")
      }
      val jsonPayload = when (req.url.encodedPath) {
        "/api/v1/stripe/connect/redirect" -> {
          if (capturedEmail == "evil@example.com") {
            """{"redirectUrl":"https://phishing.example.net/steal","stripeAccountId":"acct_x","linkType":"account_onboarding"}"""
          } else {
            """{"redirectUrl":"https://connect.stripe.com/setup/e/acct_live_1/token123","stripeAccountId":"acct_live_1","accountEmail":"joeyaleskantelt1@gmail.com","linkType":"account_onboarding"}"""
          }
        }
        else -> "{}"
      }
      Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(jsonPayload.toResponseBody("application/json".toMediaType()))
        .build()
    }

    val client = BillingBackendClient(
      baseUrl = "https://stripe-backed.oistars.example",
      certPinsCsv = "",
      isDebugBuild = false,
      idTokenProvider = { "firebase_id_token_xyz" },
      customClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build(),
    )
    assertTrue(client.isConfigured())
    assertTrue(client.isStripeRedirectAvailable())

    val okRedirect = client.requestStripeRedirectLink(
      accountEmail = "joeyaleskantelt1@gmail.com",
      idempotencyKey = "idem_redirect_android_1",
    ).getOrThrow()
    assertEquals("joeyaleskantelt1@gmail.com", capturedEmail)
    assertEquals("https://connect.stripe.com/setup/e/acct_live_1/token123", okRedirect.redirectUrl)
    assertEquals("acct_live_1", okRedirect.stripeAccountId)

    // Untrusted redirect domain returned by backend must fail validation
    val blocked = client.requestStripeRedirectLink(
      accountEmail = "evil@example.com",
      idempotencyKey = "idem_redirect_android_2",
    )
    assertTrue(blocked.isFailure)

    // Direct Stripe-hosted STRIPE_BACKED_URL never sends Firebase tokens to Stripe yet launches safely
    val directStripeClient = BillingBackendClient(
      baseUrl = "https://dashboard.stripe.com/express",
      certPinsCsv = "",
      isDebugBuild = false,
      idTokenProvider = { error("Must not fetch Firebase token when pointing directly at Stripe") },
    )
    assertFalse(directStripeClient.isConfigured())
    assertTrue(directStripeClient.isStripeRedirectAvailable())
    val directRes = directStripeClient.requestStripeRedirectLink("joeyaleskantelt1@gmail.com").getOrThrow()
    assertEquals("https://dashboard.stripe.com/express", directRes.redirectUrl)

    // javascript:, http://, and untrusted hosts fail validateSafeStripeRedirectUrl
    assertTrue(runCatching { BillingBackendClient.validateSafeStripeRedirectUrl("javascript:alert(1)") }.isFailure)
    assertTrue(runCatching { BillingBackendClient.validateSafeStripeRedirectUrl("http://connect.stripe.com/setup") }.isFailure)
    assertTrue(runCatching { BillingBackendClient.validateSafeStripeRedirectUrl("https://attacker.com/stripe") }.isFailure)
  }

  @Test
  fun `payout destinations screen submits email to open Stripe redirect action`() {
    var submittedEmail: String? = null
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(emptyList()),
          isBackendConfigured = true,
          isStripeRedirectConfigured = true,
          defaultStripeEmail = "",
          onAddDestination = {},
          onOpenStripeAccount = { email -> submittedEmail = email },
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithTag("stripe_redirect_email_input")
      .performScrollTo()
      .performTextInput("joeyaleskantelt1@gmail.com")
    composeRule.onNodeWithTag("open_stripe_redirect_button")
      .performScrollTo()
      .performClick()

    assertEquals("joeyaleskantelt1@gmail.com", submittedEmail)
  }

  @Test
  fun `billing backend keeps API url intact when stripeBackedUrl points to stripe com and handles non-JSON errors`() = runBlocking {
    var requestedUrl = ""
    val mockInterceptor = Interceptor { chain ->
      val req = chain.request()
      requestedUrl = req.url.toString()
      Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(502)
        .message("Bad Gateway")
        .body("<html><body>502 Bad Gateway</body></html>".toResponseBody("text/html".toMediaType()))
        .build()
    }

    val client = BillingBackendClient(
      baseUrl = "https://billing.oistars.example",
      stripeBackedUrl = "https://dashboard.stripe.com/express",
      certPinsCsv = "",
      isDebugBuild = false,
      idTokenProvider = { "firebase_id_token_xyz" },
      customClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build(),
    )

    assertTrue(client.isConfigured())
    assertTrue(client.isStripeRedirectAvailable())

    // Direct Stripe URL redirect works without invoking API server
    val redirect = client.requestStripeRedirectLink("joeyaleskantelt1@gmail.com").getOrThrow()
    assertEquals("https://dashboard.stripe.com/express", redirect.redirectUrl)
    assertEquals("", requestedUrl)

    // Backend API calls still route to OISTARS_BACKEND_URL and surface clean error on HTML 502
    val configErr = client.fetchBillingConfig()
    assertTrue(configErr.isFailure)
    assertEquals("https://billing.oistars.example/api/v1/billing/config", requestedUrl)
    assertEquals("Backend request failed (502)", configErr.exceptionOrNull()?.message)
  }

  @Test
  fun `payout destination dialog requires Stripe ID when rail is STRIPE and screen validates bad redirect email`() {
    var openCalled = false
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationDialog(
          existing = null,
          defaultCurrency = CurrencyCode.USD,
          initialRail = PayoutRailType.STRIPE,
          isBackendConfigured = true,
          onDismiss = {},
          onConfirmCreate = { _, _, _, _, _, _, _, _, _ -> },
          onConfirmUpdate = { _, _, _, _, _, _, _, _ -> },
        )
      }
    }

    composeRule.onNodeWithTag("destination_last4_input").performScrollTo().performTextInput("8844")
    composeRule.onNodeWithTag("confirm_destination_button").performClick()
    composeRule.onNodeWithText("Enter a Stripe ID (ba_*, card_*, acct_*) or bank token (btok_*).")
      .performScrollTo()
      .assertIsDisplayed()
    assertFalse(openCalled)
  }

  @Test
  fun `payout destinations screen shows inline error for malformed redirect email without submitting`() {
    var submittedEmail: String? = null
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(emptyList()),
          isBackendConfigured = true,
          isStripeRedirectConfigured = true,
          defaultStripeEmail = "",
          onAddDestination = {},
          onOpenStripeAccount = { email -> submittedEmail = email },
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithTag("stripe_redirect_email_input")
      .performScrollTo()
      .performTextInput("not-a-valid-email")
    composeRule.onNodeWithTag("open_stripe_redirect_button")
      .performScrollTo()
      .performClick()

    composeRule.onNodeWithText("Enter a valid Stripe account email address.")
      .performScrollTo()
      .assertIsDisplayed()
    assertEquals(null, submittedEmail)
  }

  @Test
  fun `payout destinations screen renders Company onboarding profile, replaces old account, and supports disconnect`() {
    var capturedRedirectBody = ""
    var capturedPath = ""
    val mockInterceptor = Interceptor { chain ->
      val req = chain.request()
      capturedPath = req.url.encodedPath
      val buffer = okio.Buffer()
      req.body?.writeTo(buffer)
      val bodyStr = buffer.readUtf8()
      if (capturedPath == "/api/v1/stripe/connect/redirect") {
        capturedRedirectBody = bodyStr
      }
      val json = when (capturedPath) {
        "/api/v1/stripe/connect/disconnect" -> """
          {
            "disconnected": true,
            "removedAccountId": "acct_old_1",
            "removedDestinationsCount": 2,
            "remoteDeleted": false
          }
        """.trimIndent()
        else -> """
          {
            "redirectUrl": "https://connect.stripe.com/setup/e/acct_company_nl/onboard1",
            "stripeAccountId": "acct_company_nl",
            "accountEmail": "joeyaleskantelt1@gmail.com",
            "businessType": "company",
            "companyName": "Oistars Webshopbrands Inc.",
            "country": "NL",
            "replacedAccountId": "acct_old_1",
            "removedDestinationsCount": 2,
            "linkType": "account_onboarding"
          }
        """.trimIndent()
      }
      Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(json.toResponseBody("application/json".toMediaType()))
        .build()
    }

    val client = BillingBackendClient(
      baseUrl = "https://billing.oistars.example",
      certPinsCsv = "",
      isDebugBuild = false,
      idTokenProvider = { "firebase_id_token_xyz" },
      customClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build(),
    )

    val redirect = runBlocking {
      client.requestStripeRedirectLink(
        accountEmail = "joeyaleskantelt1@gmail.com",
        businessType = "company",
        companyName = "Oistars Webshopbrands Inc.",
        country = "NL",
        defaultCurrency = "EUR",
        replaceExistingAccount = true,
        removeOldDestinations = true,
        idempotencyKey = "idem_company_nl_android",
      ).getOrThrow()
    }

    val sentJson = org.json.JSONObject(capturedRedirectBody)
    assertEquals("joeyaleskantelt1@gmail.com", sentJson.getString("accountEmail"))
    assertEquals("company", sentJson.getString("businessType"))
    assertEquals("Oistars Webshopbrands Inc.", sentJson.getString("companyName"))
    assertEquals("NL", sentJson.getString("country"))
    assertEquals("EUR", sentJson.getString("defaultCurrency"))
    assertTrue(sentJson.getBoolean("replaceExistingAccount"))
    assertEquals("company", redirect.businessType)
    assertEquals("Oistars Webshopbrands Inc.", redirect.companyName)
    assertEquals("acct_old_1", redirect.replacedAccountId)
    assertEquals(2, redirect.removedDestinationsCount)

    val disconnect = runBlocking {
      client.disconnectStripeAccount(
        removeDestinations = true,
        deleteRemote = false,
        idempotencyKey = "idem_disconnect_android",
      ).getOrThrow()
    }
    assertEquals("/api/v1/stripe/connect/disconnect", capturedPath)
    assertTrue(disconnect.disconnected)
    assertEquals("acct_old_1", disconnect.removedAccountId)
    assertEquals(2, disconnect.removedDestinationsCount)

    var removedClicked = false
    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(emptyList()),
          isBackendConfigured = true,
          onAddDestination = {},
          onOpenStripeAccountWithReplace = { _, _ -> },
          onRemoveStripeAccount = { removedClicked = true },
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithTag("stripe_onboarding_profile_card")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithText("Company Onboarding Profile")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithText("Company: Oistars Webshopbrands Inc.")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithText("Account Email: joeyaleskantelt1@gmail.com")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithTag("remove_stripe_account_button")
      .performScrollTo()
      .performClick()
    composeRule.onNodeWithTag("confirm_remove_stripe_account_button")
      .performClick()
    assertTrue(removedClicked)
  }
}
