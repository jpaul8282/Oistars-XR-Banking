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

data class StripeRedirectResponse(
  val redirectUrl: String,
  val stripeAccountId: String,
  val accountEmail: String?,
  val linkType: String,
  val businessType: String? = null,
  val companyName: String? = null,
  val country: String? = null,
  val accountHolderName: String? = null,
  val replacedAccountId: String? = null,
  val removedDestinationsCount: Int = 0,
)

data class StripeDisconnectResponse(
  val disconnected: Boolean,
  val removedAccountId: String? = null,
  val removedDestinationsCount: Int = 0,
  val remoteDeleted: Boolean = false,
)

data class StripeChargeItem(
  val id: String,
  val amountCents: Long,
  val amountRefundedCents: Long,
  val feeCents: Long,
  val netCents: Long,
  val currency: String,
  val status: String,
  val paid: Boolean,
  val refunded: Boolean,
  val description: String,
  val paymentMethodType: String,
  val createdEpochSeconds: Long,
)

data class StripePayoutItem(
  val id: String,
  val amountCents: Long,
  val currency: String,
  val status: String,
  val arrivalDateEpochSeconds: Long,
  val createdEpochSeconds: Long,
  val description: String,
)

data class StripeAnalyticsResponse(
  val connectedAccountConfigured: Boolean,
  val connectedAccountId: String?,
  val currency: String,
  val available: List<BalanceBucket>,
  val pending: List<BalanceBucket>,
  val grossRevenueCents: Long,
  val totalFeesCents: Long,
  val totalRefundedCents: Long,
  val netRevenueCents: Long,
  val totalPayoutsCents: Long,
  val chargeCount: Int,
  val succeededChargeCount: Int,
  val effectiveFeePercent: Double,
  val charges: List<StripeChargeItem>,
  val payouts: List<StripePayoutItem>,
)

data class StripeWebhookEventItem(
  val id: String,
  val eventType: String,
  val resourceType: String,
  val resourceId: String,
  val amountCents: Long,
  val amountRefundedCents: Long,
  val feeCents: Long,
  val netCents: Long,
  val currency: String,
  val status: String,
  val description: String,
  val paymentMethodType: String,
  val createdEpochSeconds: Long,
  val receivedAtIso: String,
)

data class StripeWebhookEventsResponse(
  val events: List<StripeWebhookEventItem>,
  val count: Int,
  val webhookConfigured: Boolean,
  val lastSyncedAtIso: String?,
  val combinedEndpoint: String,
  val chargesEndpoint: String,
  val payoutsEndpoint: String,
)

class BillingBackendClient(
  private val baseUrl: String = BuildConfig.OISTARS_BACKEND_URL,
  private val stripeBackedUrl: String = BuildConfig.STRIPE_BACKED_URL,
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
  private val trimmedBaseUrl: String = baseUrl.trim().trimEnd('/')
  private val trimmedStripeBackedUrl: String = stripeBackedUrl.trim().trimEnd('/')

  private val normalizedApiBaseUrl: String = when {
    trimmedBaseUrl.isNotEmpty() && !isStripeHostedUrl(trimmedBaseUrl) -> trimmedBaseUrl
    trimmedStripeBackedUrl.isNotEmpty() && !isStripeHostedUrl(trimmedStripeBackedUrl) -> trimmedStripeBackedUrl
    else -> ""
  }

  private val directStripeRedirectUrl: String? =
    trimmedStripeBackedUrl.takeIf { isStripeHostedUrl(it) }
      ?: trimmedBaseUrl.takeIf { isStripeHostedUrl(it) }

  private val client: OkHttpClient = customClient ?: buildOkHttpClient(
    baseUrl = normalizedApiBaseUrl,
    certPinsCsv = certPinsCsv,
    isDebugBuild = isDebugBuild,
  )

  fun isConfigured(): Boolean {
    val parsed = normalizedApiBaseUrl.toHttpUrlOrNull() ?: return false
    return isDebugBuild || parsed.isHttps
  }

  fun isStripeRedirectAvailable(): Boolean = isConfigured() || directStripeRedirectUrl != null

  fun isCertificatePinningActive(): Boolean =
    normalizedApiBaseUrl.startsWith("https://") && parsePins(certPinsCsv).isNotEmpty()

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

  suspend fun fetchStripeAnalytics(limit: Int = 25): Result<StripeAnalyticsResponse> {
    val safeLimit = limit.coerceIn(1, 50)
    return executeGet("/api/v1/stripe/analytics?limit=$safeLimit") { json ->
      fun parseBuckets(key: String): List<BalanceBucket> {
        val arr = json.optJSONArray(key) ?: return emptyList()
        return buildList {
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            add(
              BalanceBucket(
                amountCents = obj.optLong("amountCents", 0L),
                currency = obj.optString("currency", "EUR"),
              ),
            )
          }
        }
      }
      val chargesArr = json.optJSONArray("charges")
      val charges = buildList {
        if (chargesArr != null) {
          for (i in 0 until chargesArr.length()) {
            val obj = chargesArr.optJSONObject(i) ?: continue
            add(
              StripeChargeItem(
                id = obj.optString("id"),
                amountCents = obj.optLong("amountCents", 0L),
                amountRefundedCents = obj.optLong("amountRefundedCents", 0L),
                feeCents = obj.optLong("feeCents", 0L),
                netCents = obj.optLong("netCents", 0L),
                currency = obj.optString("currency", "EUR"),
                status = obj.optString("status", "pending"),
                paid = obj.optBoolean("paid", false),
                refunded = obj.optBoolean("refunded", false),
                description = obj.optString("description", "Stripe charge"),
                paymentMethodType = obj.optString("paymentMethodType", "card"),
                createdEpochSeconds = obj.optLong("createdEpochSeconds", 0L),
              ),
            )
          }
        }
      }
      val payoutsArr = json.optJSONArray("payouts")
      val payouts = buildList {
        if (payoutsArr != null) {
          for (i in 0 until payoutsArr.length()) {
            val obj = payoutsArr.optJSONObject(i) ?: continue
            add(
              StripePayoutItem(
                id = obj.optString("id"),
                amountCents = obj.optLong("amountCents", 0L),
                currency = obj.optString("currency", "EUR"),
                status = obj.optString("status", "pending"),
                arrivalDateEpochSeconds = obj.optLong("arrivalDateEpochSeconds", 0L),
                createdEpochSeconds = obj.optLong("createdEpochSeconds", 0L),
                description = obj.optString("description", "Stripe payout"),
              ),
            )
          }
        }
      }
      StripeAnalyticsResponse(
        connectedAccountConfigured = json.optBoolean("connectedAccountConfigured", false),
        connectedAccountId = json.optString("connectedAccountId").takeIf { it.isNotBlank() && it != "null" },
        currency = json.optString("currency", "EUR"),
        available = parseBuckets("available"),
        pending = parseBuckets("pending"),
        grossRevenueCents = json.optLong("grossRevenueCents", 0L),
        totalFeesCents = json.optLong("totalFeesCents", 0L),
        totalRefundedCents = json.optLong("totalRefundedCents", 0L),
        netRevenueCents = json.optLong("netRevenueCents", 0L),
        totalPayoutsCents = json.optLong("totalPayoutsCents", 0L),
        chargeCount = json.optInt("chargeCount", charges.size),
        succeededChargeCount = json.optInt("succeededChargeCount", charges.count { it.paid }),
        effectiveFeePercent = json.optDouble("effectiveFeePercent", 0.0),
        charges = charges,
        payouts = payouts,
      )
    }
  }

  suspend fun fetchWebhookEvents(
    limit: Int = 30,
    type: String? = null,
  ): Result<StripeWebhookEventsResponse> {
    val safeLimit = limit.coerceIn(1, 50)
    val safeType = type?.trim()?.lowercase()?.takeIf { it == "charge" || it == "payout" }
    val query = if (safeType != null) "?limit=$safeLimit&type=$safeType" else "?limit=$safeLimit"
    return executeGet("/api/v1/stripe/webhook-events$query") { json ->
      val arr = json.optJSONArray("events")
      val events = buildList {
        if (arr != null) {
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            add(
              StripeWebhookEventItem(
                id = obj.optString("id"),
                eventType = obj.optString("eventType"),
                resourceType = obj.optString("resourceType", "charge"),
                resourceId = obj.optString("resourceId"),
                amountCents = obj.optLong("amountCents", 0L),
                amountRefundedCents = obj.optLong("amountRefundedCents", 0L),
                feeCents = obj.optLong("feeCents", 0L),
                netCents = obj.optLong("netCents", 0L),
                currency = obj.optString("currency", "EUR"),
                status = obj.optString("status", "pending"),
                description = obj.optString("description", "Stripe event"),
                paymentMethodType = obj.optString("paymentMethodType", "card"),
                createdEpochSeconds = obj.optLong("createdEpochSeconds", 0L),
                receivedAtIso = obj.optString("receivedAtIso"),
              ),
            )
          }
        }
      }
      val endpoints = json.optJSONObject("endpoints")
      StripeWebhookEventsResponse(
        events = events,
        count = json.optInt("count", events.size),
        webhookConfigured = json.optBoolean("webhookConfigured", false),
        lastSyncedAtIso = json.optString("lastSyncedAtIso").takeIf { it.isNotBlank() && it != "null" },
        combinedEndpoint = endpoints?.optString("combined").orEmpty().ifBlank { "/api/v1/webhooks/stripe" },
        chargesEndpoint = endpoints?.optString("charges").orEmpty().ifBlank { "/api/v1/webhooks/stripe/charges" },
        payoutsEndpoint = endpoints?.optString("payouts").orEmpty().ifBlank { "/api/v1/webhooks/stripe/payouts" },
      )
    }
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

  suspend fun requestStripeRedirectLink(
    accountEmail: String? = null,
    businessType: String? = null,
    companyName: String? = null,
    country: String? = null,
    accountHolderName: String? = null,
    defaultCurrency: String? = null,
    replaceExistingAccount: Boolean = false,
    removeOldDestinations: Boolean = true,
    deleteRemote: Boolean = false,
    idempotencyKey: String = UUID.randomUUID().toString(),
  ): Result<StripeRedirectResponse> {
    val cleanEmail = accountEmail?.trim()?.takeIf { it.isNotEmpty() }
    val cleanBusinessType = businessType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val cleanCompanyName = companyName?.trim()?.takeIf { it.isNotEmpty() }
    val cleanCountry = country?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
    val cleanHolderName = accountHolderName?.trim()?.takeIf { it.isNotEmpty() }
    val cleanCurrency = defaultCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    val directUrl = directStripeRedirectUrl
    if (directUrl != null) {
      return runCatching {
        val safeUrl = validateSafeStripeRedirectUrl(directUrl, directUrl)
        StripeRedirectResponse(
          redirectUrl = safeUrl,
          stripeAccountId = "direct_stripe_backed_url",
          accountEmail = cleanEmail,
          linkType = "direct_stripe_backed_url",
          businessType = cleanBusinessType,
          companyName = cleanCompanyName,
          country = cleanCountry,
          accountHolderName = cleanHolderName,
        )
      }
    }
    val body = JSONObject().apply {
      cleanEmail?.let { put("accountEmail", it) }
      cleanBusinessType?.let { put("businessType", it) }
      cleanCompanyName?.let { put("companyName", it.take(120)) }
      cleanCountry?.let { put("country", it) }
      cleanHolderName?.let { put("accountHolderName", it.take(80)) }
      cleanCurrency?.let { put("defaultCurrency", it) }
      if (replaceExistingAccount) {
        put("replaceExistingAccount", true)
        put("removeOldDestinations", removeOldDestinations)
        if (deleteRemote) put("deleteRemote", true)
      }
    }
    return executePost("/api/v1/stripe/connect/redirect", body, idempotencyKey) { json ->
      val safeRedirect = validateSafeStripeRedirectUrl(
        rawUrl = json.getString("redirectUrl"),
        configuredOriginUrl = normalizedApiBaseUrl,
      )
      StripeRedirectResponse(
        redirectUrl = safeRedirect,
        stripeAccountId = json.optString("stripeAccountId", "acct_connected"),
        accountEmail = json.optString("accountEmail").takeIf { it.isNotBlank() && it != "null" },
        linkType = json.optString("linkType", "account_onboarding"),
        businessType = json.optString("businessType").takeIf { it.isNotBlank() && it != "null" },
        companyName = json.optString("companyName").takeIf { it.isNotBlank() && it != "null" },
        country = json.optString("country").takeIf { it.isNotBlank() && it != "null" },
        accountHolderName = json.optString("accountHolderName").takeIf { it.isNotBlank() && it != "null" },
        replacedAccountId = json.optString("replacedAccountId").takeIf { it.isNotBlank() && it != "null" },
        removedDestinationsCount = json.optInt("removedDestinationsCount", 0),
      )
    }
  }

  suspend fun disconnectStripeAccount(
    removeDestinations: Boolean = true,
    deleteRemote: Boolean = false,
    idempotencyKey: String = UUID.randomUUID().toString(),
  ): Result<StripeDisconnectResponse> {
    val body = JSONObject().apply {
      put("removeDestinations", removeDestinations)
      put("deleteRemote", deleteRemote)
    }
    return executePost("/api/v1/stripe/connect/disconnect", body, idempotencyKey) { json ->
      StripeDisconnectResponse(
        disconnected = json.optBoolean("disconnected", false),
        removedAccountId = json.optString("removedAccountId").takeIf { it.isNotBlank() && it != "null" },
        removedDestinationsCount = json.optInt("removedDestinationsCount", 0),
        remoteDeleted = json.optBoolean("remoteDeleted", false),
      )
    }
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
          .url("$normalizedApiBaseUrl$path")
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
          val json = if (raw.isNotBlank()) runCatching { JSONObject(raw) }.getOrNull() else JSONObject()
          if (!response.isSuccessful) {
            val msg = json?.optString("error").orEmpty().ifBlank {
              "Backend request failed (${response.code})"
            }
            throw IllegalStateException(msg)
          }
          if (json == null) {
            throw IllegalStateException("Unexpected non-JSON response from billing backend.")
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

    internal fun isStripeHostedUrl(rawUrl: String): Boolean {
      val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
      if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
      val host = parsed.host.lowercase()
      return host == "stripe.com" || host.endsWith(".stripe.com")
    }

    internal fun validateSafeStripeRedirectUrl(
      rawUrl: String,
      configuredOriginUrl: String = "",
    ): String {
      val trimmed = rawUrl.trim()
      val parsed = trimmed.toHttpUrlOrNull()
        ?: throw IllegalArgumentException("Blocked invalid or non-HTTPS Stripe redirect URL.")
      require(parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty()) {
        "Stripe redirect URL must use HTTPS without embedded credentials."
      }
      val host = parsed.host.lowercase()
      val isStripeDomain = host == "stripe.com" || host.endsWith(".stripe.com")
      val configuredParsed = configuredOriginUrl.trim().toHttpUrlOrNull()
      val matchesConfiguredHttpsOrigin = configuredParsed != null &&
        configuredParsed.isHttps &&
        configuredParsed.host.equals(host, ignoreCase = true) &&
        configuredParsed.port == parsed.port
      require(isStripeDomain || matchesConfiguredHttpsOrigin) {
        "Blocked untrusted redirect host: $host"
      }
      return parsed.toString()
    }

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
