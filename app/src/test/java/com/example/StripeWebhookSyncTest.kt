package com.example

import com.example.data.network.BillingBackendClient
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StripeWebhookSyncTest {

  @Test
  fun fetchWebhookEvents_parsesLiveChargeAndPayoutEvents() = runTest {
    val body = """
      {
        "events": [
          {
            "id": "evt_charge_1",
            "eventType": "charge.succeeded",
            "resourceType": "charge",
            "resourceId": "ch_123",
            "amountCents": 25000,
            "amountRefundedCents": 0,
            "feeCents": 650,
            "netCents": 24350,
            "currency": "EUR",
            "status": "succeeded",
            "description": "Oistars Webshop Order #42",
            "paymentMethodType": "ideal",
            "createdEpochSeconds": 1760000100,
            "receivedAtIso": "2026-12-30T11:00:00Z"
          },
          {
            "id": "evt_payout_1",
            "eventType": "payout.paid",
            "resourceType": "payout",
            "resourceId": "po_456",
            "amountCents": 18000,
            "amountRefundedCents": 0,
            "feeCents": 0,
            "netCents": 18000,
            "currency": "EUR",
            "status": "paid",
            "description": "ING Settlement",
            "paymentMethodType": "bank_payout",
            "createdEpochSeconds": 1760000200,
            "receivedAtIso": "2026-12-30T11:05:00Z"
          }
        ],
        "count": 2,
        "webhookConfigured": true,
        "lastSyncedAtIso": "2026-12-30T11:05:00Z",
        "endpoints": {
          "combined": "/api/v1/webhooks/stripe",
          "charges": "/api/v1/webhooks/stripe/charges",
          "payouts": "/api/v1/webhooks/stripe/payouts"
        }
      }
    """.trimIndent()

    var capturedUrl = ""
    val mockClient = OkHttpClient.Builder()
      .addInterceptor { chain ->
        capturedUrl = chain.request().url.toString()
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(body.toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    val client = BillingBackendClient(
      baseUrl = "https://billing.example.com",
      stripeBackedUrl = "",
      certPinsCsv = "",
      isDebugBuild = true,
      idTokenProvider = { "test_token" },
      customClient = mockClient,
    )

    val result = client.fetchWebhookEvents(limit = 20, type = "charge").getOrThrow()
    assertTrue(capturedUrl.endsWith("/api/v1/stripe/webhook-events?limit=20&type=charge"))
    assertTrue(result.webhookConfigured)
    assertEquals(2, result.count)
    assertEquals("evt_charge_1", result.events[0].id)
    assertEquals("charge.succeeded", result.events[0].eventType)
    assertEquals(24350L, result.events[0].netCents)
    assertEquals("payout.paid", result.events[1].eventType)
    assertEquals("/api/v1/webhooks/stripe/charges", result.chargesEndpoint)
    assertEquals("/api/v1/webhooks/stripe/payouts", result.payoutsEndpoint)
  }
}
