package com.example.data.network

import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class BillingConfigResponse(
  val publishableKey: String?,
  val configured: Boolean,
  val maxSinglePayoutCents: Long,
)

data class PaymentIntentResponse(
  val paymentIntentId: String,
  val clientSecret: String,
  val publishableKey: String?,
  val amountCents: Long,
  val currency: String,
  val status: String,
)

data class BalanceBucket(
  val amountCents: Long,
  val currency: String,
)

data class RemoteBalanceResponse(
  val available: List<BalanceBucket>,
  val pending: List<BalanceBucket>,
)

data class RemotePayoutResponse(
  val payoutId: String,
  val amountCents: Long,
  val currency: String,
  val status: String,
  val stripeExternalAccountId: String? = null,
  val idempotencyKey: String? = null,
)

data class StripeDestinationResponse(
  val destinationId: String,
  val stripeExternalAccountId: String?,
  val label: String,
  val institutionName: String,
  val last4: String,
  val routingHint: String?,
  val currency: String,
  val primaryDefault: Boolean,
  val verificationStatus: String,
)

data class StripeDestinationsListResponse(
  val destinations: List<StripeDestinationResponse>,
  val connectedAccountConfigured: Boolean,
)

class BillingBackendClient(
  private val baseUrl: String = BuildConfig.OISTARS_BACKEND_URL,
  private val certPinsCsv: String = BuildConfig.BACKEND_CERT_PIN_SHA256,
  private val isDebugBuild: Boolean = BuildConfig.DEBUG,
  private val idTokenProvider: suspend () -> String = {
    val user = Firebase.auth.currentUser
      ?: throw IllegalStateException("Google Sign-In required before calling billing backend.")
    user.getIdToken(false).await().token
      ?: throw IllegalStateException("Unable to acquire Firebase ID token.")
  },
  customClient: OkHttpClient? = null,
) {
  private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

  private val client: OkHttpClient = customClient ?: buildOkHttpClient(
    baseUrl = normalizedBaseUrl,
    certPinsCsv = certPinsCsv,
    isDebugBuild = isDebugBuild,
  )

  fun isConfigured(): Boolean {
    val parsed = normalizedBaseUrl.toHttpUrlOrNull() ?: return false
    return isDebugBuild || parsed.isHttps
  }

  fun isCertificatePinningActive(): Boolean =
    normalizedBaseUrl.startsWith("https://") && parsePins(certPinsCsv).isNotEmpty()

  suspend fun fetchBillingConfig(): Result<BillingConfigResponse> = executeGet("/api/v1/billing/config") { json ->
    BillingConfigResponse(
      publishableKey = json.optString("publishableKey").takeIf { it.isNotBlank() && it != "null" },
      configured = json.optBoolean("configured", false),
      maxSinglePayoutCents = json.optLong("maxSinglePayoutCents", 2_500_000L),
    )
  }

  suspend fun fetchBalance(): Result<RemoteBalanceResponse> = executeGet("/api/v1/balance") { json ->
    fun parseBuckets(key: String): List<BalanceBucket> {
      val arr = json.optJSONArray(key) ?: return emptyList()
      return buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          add(
            BalanceBucket(
              amountCents = obj.optLong("amountCents", 0L),
              currency = obj.optString("currency", "USD"),
            ),
          )
        }
      }
    }
    RemoteBalanceResponse(
      available = parseBuckets("available"),
      pending = parseBuckets("pending"),
    )
  }

  suspend fun createPaymentIntent(
    amountCents: Long,
    currency: String,
    description: String,
    idempotencyKey: String = UUID.randomUUID().toString(),
  ): Result<PaymentIntentResponse> {
    val body = JSONObject().apply {
      put("amountCents", amountCents)
      put("currency", currency)
      put("description", description.take(120))
    }
    return executePost("/api/v1/payment-intents", body, idempotencyKey) { json ->
      PaymentIntentResponse(
        paymentIntentId = json.getString("paymentIntentId"),
        clientSecret = json.getString("clientSecret"),
        publishableKey = json.optString("publishableKey").takeIf { it.isNotBlank() && it != "null" },
        amountCents = json.optLong("amountCents", amountCents),
        currency = json.optString("currency", currency),
        status = json.optString("status", "requires_payment_method"),
      )
    }
  }

  suspend fun listStripeDestinations(): Result<StripeDestinationsListResponse> =
    executeGet("/api/v1/payout-destinations/stripe") { json ->
      val arr = json.optJSONArray("destinations")
      val list = buildList {
        if (arr != null) {
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            add(
              StripeDestinationResponse(
                destinationId = obj.getString("destinationId"),
                stripeExternalAccountId = obj.optString("stripeExternalAccountId").takeIf { it.isNotBlank() && it != "null" },
                label = obj.optString("label", "Stripe Payout Account"),
                institutionName = obj.optString("institutionName", "Stripe Treasury"),
                last4 = obj.optString("last4", "0000"),
                routingHint = obj.optString("routingHint").takeIf { it.isNotBlank() && it != "null" },
                currency = obj.optString("currency", "USD"),
                primaryDefault = obj.optBoolean("primaryDefault", false),
                verificationStatus = obj.optString("verificationStatus", "VERIFIED"),
              ),
            )
          }
        }
      }
      StripeDestinationsListResponse(
        destinations = list,
        connectedAccountConfigured = json.optBoolean("connectedAccountConfigured", false),
      )
    }

  suspend fun linkStripeDestination(
    destinationId: String? = null,
    externalAccountToken: String? = null,
    stripeExternalAccountId: String? = null,
    label: String? = null,
    institutionName: String? = null,
    last4: String? = null,
    routingHint: String? = null,
    currency: String = "USD",
    primaryDefault: Boolean = false,
    idempotencyKey: String = UUID.randomUUID().toString(),
  ): Result<StripeDestinationResponse> {
    val body = JSONObject().apply {
      destinationId?.takeIf { it.isNotBlank() }?.let { put("destinationId", it) }
      externalAccountToken?.takeIf { it.isNotBlank() }?.let { put("externalAccountToken", it) }
      stripeExternalAccountId?.takeIf { it.isNotBlank() }?.let { put("stripeExternalAccountId", it) }
      label?.takeIf { it.isNotBlank() }?.let { put("label", it.take(60)) }
      institutionName?.takeIf { it.isNotBlank() }?.let { put("institutionName", it.take(60)) }
      last4?.takeIf { it.isNotBlank() }?.let { put("last4", it.takeLast(4)) }
      routingHint?.takeIf { it.isNotBlank() }?.let { put("routingHint", it.take(32)) }
      put("currency", currency)
      put("primaryDefault", primaryDefault)
    }
    return executePost("/api/v1/payout-destinations/stripe", body, idempotencyKey) { json ->
      StripeDestinationResponse(
        destinationId = json.getString("destinationId"),
        stripeExternalAccountId = json.optString("stripeExternalAccountId").takeIf { it.isNotBlank() && it != "null" },
        label = json.optString("label", "Stripe Payout Account"),
        institutionName = json.optString("institutionName", "Stripe Treasury"),
        last4 = json.optString("last4", "0000"),
        routingHint = json.optString("routingHint").takeIf { it.isNotBlank() && it != "null" },
        currency = json.optString("currency", currency),
        primaryDefault = json.optBoolean("primaryDefault", primaryDefault),
        verificationStatus = json.optString("verificationStatus", "VERIFIED"),
      )
    }
  }

  suspend fun createPayout(
    amountCents: Long,
    currency: String,
    destinationId: String,
    description: String,
    idempotencyKey: String = UUID.randomUUID().toString(),
  ): Result<RemotePayoutResponse> {
    val body = JSONObject().apply {
      put("amountCents", amountCents)
      put("currency", currency)
      put("destinationId", destinationId)
      put("description", description.take(120))
    }
    return executePost("/api/v1/payouts", body, idempotencyKey) { json ->
      RemotePayoutResponse(
        payoutId = json.getString("payoutId"),
        amountCents = json.optLong("amountCents", amountCents),
        currency = json.optString("currency", currency),
        status = json.optString("status", "pending"),
        stripeExternalAccountId = json.optString("stripeExternalAccountId").takeIf { it.isNotBlank() && it != "null" },
        idempotencyKey = json.optString("idempotencyKey").takeIf { it.isNotBlank() },
      )
    }
  }

  suspend fun cancelPayout(payoutId: String): Result<RemotePayoutResponse> =
    executePost("/api/v1/payouts/$payoutId/cancel", JSONObject(), UUID.randomUUID().toString()) { json ->
      RemotePayoutResponse(
        payoutId = json.getString("payoutId"),
        amountCents = json.optLong("amountCents", 0L),
        currency = json.optString("currency", "USD"),
        status = json.optString("status", "canceled"),
      )
    }

  suspend fun reconcilePayout(payoutId: String): Result<RemotePayoutResponse> =
    executePost("/api/v1/payouts/$payoutId/reconcile", JSONObject(), UUID.randomUUID().toString()) { json ->
      RemotePayoutResponse(
        payoutId = json.getString("payoutId"),
        amountCents = json.optLong("amountCents", 0L),
        currency = json.optString("currency", "USD"),
        status = json.optString("status", "pending"),
      )
    }

  private suspend fun <T> executeGet(
    path: String,
    parser: (JSONObject) -> T,
  ): Result<T> = executeRequest(method = "GET", path = path, payload = null, idempotencyKey = null, parser = parser)

  private suspend fun <T> executePost(
    path: String,
    payload: JSONObject,
    idempotencyKey: String,
    parser: (JSONObject) -> T,
  ): Result<T> = executeRequest(
    method = "POST",
    path = path,
    payload = payload,
    idempotencyKey = idempotencyKey,
    parser = parser,
  )

  private suspend fun <T> executeRequest(
    method: String,
    path: String,
    payload: JSONObject?,
    idempotencyKey: String?,
    parser: (JSONObject) -> T,
  ): Result<T> {
    if (!isConfigured()) {
      return Result.failure(IllegalStateException("Authenticated billing backend URL is not configured."))
    }
    return try {
      val token = idTokenProvider()
      withContext(Dispatchers.IO) {
        val builder = Request.Builder()
          .url("$normalizedBaseUrl$path")
          .header("Authorization", "Bearer $token")
          .header("Accept", "application/json")
        if (idempotencyKey != null) {
          builder.header("Idempotency-Key", idempotencyKey)
        }
        if (method == "POST") {
          val jsonBody = (payload ?: JSONObject()).toString()
          builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        } else {
          builder.get()
        }

        client.newCall(builder.build()).execute().use { response ->
          val raw = response.body?.string().orEmpty()
          val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
          if (!response.isSuccessful) {
            val msg = json.optString("error").ifBlank { "Backend request failed (${response.code})" }
            throw IllegalStateException(msg)
          }
          Result.success(parser(json))
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    internal fun parsePins(csv: String): List<String> =
      csv.split(",")
        .map { it.trim() }
        .filter { it.startsWith("sha256/") && it.length > 10 }

    internal fun buildOkHttpClient(
      baseUrl: String,
      certPinsCsv: String,
      isDebugBuild: Boolean,
    ): OkHttpClient {
      val builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)

      val host = baseUrl.toHttpUrlOrNull()?.host
      val pins = parsePins(certPinsCsv)
      if (baseUrl.startsWith("https://") && !host.isNullOrBlank() && pins.isNotEmpty()) {
        val pinner = CertificatePinner.Builder().apply {
          pins.forEach { pin -> add(host, pin) }
        }.build()
        builder.certificatePinner(pinner)
      }

      // Release-only logging gate: NEVER log HTTP headers/bodies in release builds.
      // Even in debug builds, keep Level.BASIC and redact auth/idempotency headers.
      if (isDebugBuild) {
        val logging = HttpLoggingInterceptor().apply {
          level = HttpLoggingInterceptor.Level.BASIC
          redactHeader("Authorization")
          redactHeader("Cookie")
          redactHeader("Set-Cookie")
          redactHeader("Idempotency-Key")
        }
        builder.addInterceptor(logging)
      }

      return builder.build()
    }
  }
}
