package com.example.data.network

import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Computes ING HTTP security headers (`Digest`, `Date`, `X-Request-ID`, `X-JWS-Signature` /
 * RFC draft-cavage `Signature`) when operating outside the backend proxy.
 *
 * By default, Oistars XR delegates private signing keys and OAuth2 client certificates to the
 * authenticated Node.js backend (`/api/v1/ing/...`) so private keys never ship inside the APK.
 */
interface IngRequestSigner {
  suspend fun signHeaders(
    method: String,
    requestTarget: String,
    rfc7231Date: String,
    digestHeader: String,
    requestId: String,
  ): Map<String, String>
}

class IngOpenBankingClient(
  private val backendBaseUrl: String = BuildConfig.OISTARS_BACKEND_URL,
  private val certPinsCsv: String = BuildConfig.BACKEND_CERT_PIN_SHA256,
  private val isDebugBuild: Boolean = BuildConfig.DEBUG,
  private val idTokenProvider: suspend () -> String = {
    val user = Firebase.auth.currentUser
      ?: throw IllegalStateException("Google Sign-In required before accessing ING Open Banking.")
    user.getIdToken(false).await().token
      ?: throw IllegalStateException("Unable to acquire Firebase ID token.")
  },
  private val requestSigner: IngRequestSigner? = null,
  customClient: OkHttpClient? = null,
) {
  private val normalizedBackendUrl: String = backendBaseUrl.trim().trimEnd('/')
    .takeIf { it.isNotEmpty() && !BillingBackendClient.isStripeHostedUrl(it) }
    .orEmpty()

  private val client: OkHttpClient = customClient ?: buildIngOkHttpClient(
    baseUrl = normalizedBackendUrl,
    certPinsCsv = certPinsCsv,
    isDebugBuild = isDebugBuild,
  )

  fun isBackendProxyConfigured(): Boolean {
    val parsed = normalizedBackendUrl.toHttpUrlOrNull() ?: return false
    return isDebugBuild || parsed.isHttps
  }

  suspend fun fetchSpecStatus(): Result<IngBackendSpecStatus> = executeIngGet(
    path = "/api/v1/ing/spec",
    queryParams = emptyMap(),
  ) { raw, _, statusCode ->
    if (statusCode == 204 || raw.isBlank()) return@executeIngGet IngBackendSpecStatus()
    IngJsonParser.parseSpecStatus(JSONObject(raw))
  }

  /** GET /api/v1/ing/oauth/status */
  suspend fun fetchOAuthStatus(): Result<IngOAuthStatus> = executeIngGet(
    path = "/api/v1/ing/oauth/status",
    queryParams = emptyMap(),
  ) { raw, _, _ ->
    IngJsonParser.parseOAuthStatus(JSONObject(raw))
  }

  /** POST /api/v1/ing/oauth/authorize */
  suspend fun startOAuthAuthorize(
    redirectUri: String? = null,
    scope: String? = null,
  ): Result<IngOAuthAuthorizeResponse> {
    val body = JSONObject().apply {
      redirectUri?.takeIf { it.isNotBlank() }?.let { put("redirectUri", it.trim()) }
      scope?.takeIf { it.isNotBlank() }?.let { put("scope", it.trim()) }
    }
    return executeIngPost(
      path = "/api/v1/ing/oauth/authorize",
      jsonBody = body,
    ) { raw, _, _ ->
      IngJsonParser.parseOAuthAuthorizeResponse(JSONObject(raw))
    }
  }

  /** POST /api/v1/ing/oauth/exchange */
  suspend fun exchangeOAuthCode(
    code: String,
    state: String,
    redirectUri: String? = null,
  ): Result<IngOAuthStatus> {
    val cleanCode = code.trim()
    val cleanState = state.trim()
    if (cleanCode.isEmpty() || cleanState.isEmpty()) {
      return Result.failure(IllegalArgumentException("Both authorization code and state are required."))
    }
    val body = JSONObject().apply {
      put("code", cleanCode)
      put("state", cleanState)
      redirectUri?.takeIf { it.isNotBlank() }?.let { put("redirectUri", it.trim()) }
    }
    return executeIngPost(
      path = "/api/v1/ing/oauth/exchange",
      jsonBody = body,
    ) { raw, _, _ ->
      IngJsonParser.parseOAuthStatus(JSONObject(raw))
    }
  }

  /** POST /api/v1/ing/oauth/refresh */
  suspend fun refreshOAuthToken(): Result<IngOAuthStatus> = executeIngPost(
    path = "/api/v1/ing/oauth/refresh",
    jsonBody = JSONObject(),
  ) { raw, _, _ ->
    IngJsonParser.parseOAuthStatus(JSONObject(raw))
  }

  /** POST /api/v1/ing/oauth/disconnect */
  suspend fun disconnectOAuth(): Result<IngOAuthStatus> = executeIngPost(
    path = "/api/v1/ing/oauth/disconnect",
    jsonBody = JSONObject(),
  ) { raw, _, _ ->
    IngJsonParser.parseOAuthStatus(JSONObject(raw))
  }

  /** POST /api/v1/ing/reconcile */
  suspend fun reconcileAccount(
    accountId: String,
    currency: String? = null,
    ledgerEntries: List<IngLedgerEntryPayload> = emptyList(),
    fromDateTime: String? = null,
    toDateTime: String? = null,
  ): Result<IngReconciliationSummary> {
    val validated = runCatching {
      val validId = validateAccountUuid(accountId)
      val validCurrency = currency?.takeIf { it.isNotBlank() }?.let(::validateCurrencyCode)
      val validFrom = fromDateTime?.takeIf { it.isNotBlank() }?.let(::validateUtcIsoDateTime)
      val validTo = toDateTime?.takeIf { it.isNotBlank() }?.let(::validateUtcIsoDateTime)
      val entriesArr = JSONArray().apply {
        ledgerEntries.take(500).forEach { entry ->
          put(
            JSONObject().apply {
              put("id", entry.id)
              put("referenceCode", entry.referenceCode)
              entry.remotePayoutId?.let { put("remotePayoutId", it) }
              put("amountCents", entry.amountCents)
              put("txType", entry.txType)
              put("currency", entry.currency)
            },
          )
        }
      }
      JSONObject().apply {
        put("accountId", validId)
        validCurrency?.let { put("currency", it) }
        validFrom?.let { put("fromDateTime", it) }
        validTo?.let { put("toDateTime", it) }
        put("ledgerEntries", entriesArr)
      }
    }.getOrElse { return Result.failure(it) }

    return executeIngPost(
      path = "/api/v1/ing/reconcile",
      jsonBody = validated,
    ) { raw, _, _ ->
      IngJsonParser.parseReconciliationSummary(JSONObject(raw))
    }
  }

  /** GET /v2/openbanking/accounts (via /api/v1/ing/accounts) */
  suspend fun listAccounts(): Result<IngAccountsResponse> = executeIngGet(
    path = "/api/v1/ing/accounts",
    queryParams = emptyMap(),
  ) { raw, meta, _ ->
    IngJsonParser.parseAccountsResponse(JSONObject(raw), meta)
  }

  /** GET /v2/openbanking/accounts/{account-id}/balances */
  suspend fun getAccountBalances(
    accountId: String,
    balanceTypes: List<IngBalanceType> = emptyList(),
    currency: String? = null,
  ): Result<IngBalancesResponse> {
    val validId = runCatching { validateAccountUuid(accountId) }.getOrElse { return Result.failure(it) }
    val validCurrency = runCatching { currency?.let(::validateCurrencyCode) }.getOrElse { return Result.failure(it) }
    val query = buildMap {
      if (balanceTypes.isNotEmpty()) {
        put("balanceTypes", balanceTypes.joinToString(",") { it.wireName })
      }
      validCurrency?.let { put("currency", it) }
    }
    return executeIngGet(
      path = "/api/v1/ing/accounts/$validId/balances",
      queryParams = query,
    ) { raw, meta, _ ->
      IngJsonParser.parseBalancesResponse(JSONObject(raw), meta)
    }
  }

  /** GET /v3/openbanking/accounts/{account-id}/transactions/standard */
  suspend fun getTransactionsStandard(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    currency: String? = null,
    limit: Int? = null,
    next: String? = null,
  ): Result<IngTransactionsResponse> {
    val params = runCatching {
      val validId = validateAccountUuid(accountId)
      validId to buildTxQueryParams(fromDateTime, toDateTime, currency, limit, next)
    }.getOrElse { return Result.failure(it) }
    return executeIngGet(
      path = "/api/v1/ing/accounts/${params.first}/transactions/standard",
      queryParams = params.second,
    ) { raw, meta, _ ->
      IngJsonParser.parseTransactionsResponse(JSONObject(raw), meta)
    }
  }

  /** GET /v3/openbanking/accounts/{account-id}/transactions/extended */
  suspend fun getTransactionsExtended(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    currency: String? = null,
    limit: Int? = null,
    next: String? = null,
  ): Result<IngTransactionsResponseV2> {
    val params = runCatching {
      val validId = validateAccountUuid(accountId)
      validId to buildTxQueryParams(fromDateTime, toDateTime, currency, limit, next)
    }.getOrElse { return Result.failure(it) }
    return executeIngGet(
      path = "/api/v1/ing/accounts/${params.first}/transactions/extended",
      queryParams = params.second,
    ) { raw, meta, _ ->
      IngJsonParser.parseTransactionsResponseV2(JSONObject(raw), meta)
    }
  }

  /** GET /v2/openbanking/card-accounts/{account-id}/transactions */
  suspend fun getCardTransactions(
    accountId: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    limit: Int? = null,
    next: String? = null,
  ): Result<IngCardTransactionsResponse> {
    val params = runCatching {
      val validId = validateAccountUuid(accountId)
      validId to buildTxQueryParams(fromDateTime, toDateTime, null, limit, next)
    }.getOrElse { return Result.failure(it) }
    return executeIngGet(
      path = "/api/v1/ing/card-accounts/${params.first}/transactions",
      queryParams = params.second,
    ) { raw, meta, _ ->
      IngJsonParser.parseCardTransactionsResponse(JSONObject(raw), meta)
    }
  }

  /** GET /v1/openbanking/accounts/{account-id}/statement-messages/{camt052|camt053} */
  suspend fun getStatementMessages(
    accountId: String,
    format: IngStatementFormat,
    bookDate: String,
    fromDateTime: String? = null,
    toDateTime: String? = null,
    currency: String? = null,
    limit: Int? = null,
    next: String? = null,
    nowMs: Long = System.currentTimeMillis(),
  ): Result<IngStatementMessagesResponse> {
    val validated = runCatching {
      val validId = validateAccountUuid(accountId)
      val validBookDate = validateStatementBookDate(bookDate, format, nowMs)
      val query = buildMap {
        put("bookDate", validBookDate)
        if (format == IngStatementFormat.CAMT052) {
          fromDateTime?.takeIf { it.isNotBlank() }?.let { put("fromDateTime", validateUtcIsoDateTime(it)) }
          toDateTime?.takeIf { it.isNotBlank() }?.let { put("toDateTime", validateUtcIsoDateTime(it)) }
        }
        currency?.takeIf { it.isNotBlank() }?.let { put("currency", validateCurrencyCode(it)) }
        limit?.let {
          require(it in 1..1000) { "limit must be between 1 and 1000." }
          put("limit", it.toString())
        }
        next?.takeIf { it.isNotBlank() }?.let { put("next", it) }
      }
      Triple(validId, validBookDate, query)
    }.getOrElse { return Result.failure(it) }

    return executeIngGet(
      path = "/api/v1/ing/accounts/${validated.first}/statement-messages/${format.pathSuffix}",
      queryParams = validated.third,
    ) { raw, meta, statusCode ->
      val noContent = statusCode == 204 || raw.isBlank()
      IngStatementMessagesResponse(
        format = format,
        bookDate = validated.second,
        noContent = noContent,
        rawDocumentJson = if (noContent) null else raw,
        meta = meta,
      )
    }
  }

  private fun buildTxQueryParams(
    fromDateTime: String?,
    toDateTime: String?,
    currency: String?,
    limit: Int?,
    next: String?,
  ): Map<String, String> = buildMap {
    fromDateTime?.takeIf { it.isNotBlank() }?.let { put("fromDateTime", validateUtcIsoDateTime(it)) }
    toDateTime?.takeIf { it.isNotBlank() }?.let { put("toDateTime", validateUtcIsoDateTime(it)) }
    currency?.takeIf { it.isNotBlank() }?.let { put("currency", validateCurrencyCode(it)) }
    limit?.let {
      require(it in 1..1000) { "limit must be between 1 and 1000." }
      put("limit", it.toString())
    }
    next?.takeIf { it.isNotBlank() }?.let { put("next", it) }
  }

  private suspend fun <T> executeIngGet(
    path: String,
    queryParams: Map<String, String>,
    parser: (rawBody: String, meta: IngOpenBankingResponseMeta, statusCode: Int) -> T,
  ): Result<T> = executeIngRequest(
    method = "GET",
    path = path,
    queryParams = queryParams,
    jsonBody = null,
    parser = parser,
  )

  private suspend fun <T> executeIngPost(
    path: String,
    jsonBody: JSONObject,
    parser: (rawBody: String, meta: IngOpenBankingResponseMeta, statusCode: Int) -> T,
  ): Result<T> = executeIngRequest(
    method = "POST",
    path = path,
    queryParams = emptyMap(),
    jsonBody = jsonBody,
    parser = parser,
  )

  private suspend fun <T> executeIngRequest(
    method: String,
    path: String,
    queryParams: Map<String, String>,
    jsonBody: JSONObject?,
    parser: (rawBody: String, meta: IngOpenBankingResponseMeta, statusCode: Int) -> T,
  ): Result<T> {
    if (!isBackendProxyConfigured()) {
      return Result.failure(
        IllegalStateException("ING Open Banking proxy backend URL is not configured (set OISTARS_BACKEND_URL)."),
      )
    }
    return try {
      val token = idTokenProvider()
      val requestId = UUID.randomUUID().toString()
      val bodyString = jsonBody?.toString().orEmpty()
      val digestHeader = computeSha256DigestHeader(bodyString)
      val dateHeader = formatRfc7231Date(Date())

      val baseHttpUrl = "$normalizedBackendUrl$path".toHttpUrlOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid ING proxy URL."))
      val urlWithQuery = baseHttpUrl.newBuilder().apply {
        queryParams.forEach { (k, v) -> addQueryParameter(k, v) }
      }.build()

      val extraSignedHeaders = requestSigner?.signHeaders(
        method = method,
        requestTarget = urlWithQuery.encodedPath + (urlWithQuery.encodedQuery?.let { "?$it" } ?: ""),
        rfc7231Date = dateHeader,
        digestHeader = digestHeader,
        requestId = requestId,
      ).orEmpty()

      withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder()
          .url(urlWithQuery)
          .apply {
            if (method == "POST") {
              post(bodyString.toRequestBody("application/json; charset=utf-8".toMediaType()))
            } else {
              get()
            }
          }
          .header("Authorization", "Bearer $token")
          .header("Accept", "application/json")
          .header("Content-Type", "application/json")
          .header("X-Request-ID", requestId)
          .header("Digest", digestHeader)
          .header("Date", dateHeader)

        extraSignedHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        client.newCall(reqBuilder.build()).execute().use { response ->
          val raw = response.body?.string().orEmpty()
          val meta = IngOpenBankingResponseMeta(
            xRequestId = response.header("X-Request-ID") ?: response.header("X-ING-Response-ID"),
            xJwsSignature = response.header("X-JWS-Signature"),
            xTransactionValidityPeriod = response.header("X-ING-AIS-TRANSACTION-VALIDITY-PERIOD"),
            xAdjustedDateFrom = response.header("X-ING-AIS-ADJUSTED-DATEFROM"),
            xNextPage = response.header("X-Next-Page"),
            xNextBookdate = response.header("X-Next-Bookdate"),
            xFromDateTime = response.header("X-fromDateTime"),
            xToDateTime = response.header("X-toDateTime"),
          )

          if (!response.isSuccessful) {
            val json = raw.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            val tppMessages = IngJsonParser.parseTppMessages(json)
            if (tppMessages.isNotEmpty()) {
              throw IngTppErrorException(
                httpStatus = response.code,
                messages = tppMessages,
                xRequestId = meta.xRequestId,
                xJwsSignature = meta.xJwsSignature,
              )
            }
            val fallbackMsg = json?.optString("error").orEmpty().ifBlank {
              "ING Open Banking request failed (HTTP ${response.code})"
            }
            throw IllegalStateException(fallbackMsg)
          }

          Result.success(parser(raw, meta, response.code))
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  companion object {
    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
    private val UTC_ISO_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}(T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,3})?Z)?$")
    private val DATE_ONLY_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun computeSha256DigestHeader(body: String): String {
      val hash = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8))
      val encoded = Base64.getEncoder().encodeToString(hash)
      return "SHA-256=$encoded"
    }

    fun formatRfc7231Date(date: Date): String = SimpleDateFormat(
      "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
      Locale.US,
    ).apply {
      timeZone = TimeZone.getTimeZone("GMT")
    }.format(date)

    fun validateAccountUuid(raw: String): String {
      val trimmed = raw.trim()
      require(UUID_REGEX.matches(trimmed)) {
        "ING account-id must be a valid UUID."
      }
      return trimmed.lowercase(Locale.US)
    }

    fun validateCurrencyCode(raw: String): String {
      val upper = raw.trim().uppercase(Locale.US)
      require(CURRENCY_REGEX.matches(upper)) {
        "Currency must be a 3-letter ISO 4217 code (e.g., EUR)."
      }
      return upper
    }

    fun validateUtcIsoDateTime(raw: String): String {
      val trimmed = raw.trim()
      require(UTC_ISO_REGEX.matches(trimmed)) {
        "Date-time must be UTC ISO 8601 format ending with Z (e.g., 2026-12-01T00:00:00Z)."
      }
      return if (trimmed.length == 10) "${trimmed}T00:00:00Z" else trimmed
    }

    fun validateStatementBookDate(
      rawBookDate: String,
      format: IngStatementFormat,
      nowMs: Long = System.currentTimeMillis(),
    ): String {
      val trimmed = rawBookDate.trim()
      require(DATE_ONLY_REGEX.matches(trimmed)) {
        "bookDate must use YYYY-MM-DD format."
      }
      val bookDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
      }.parse(trimmed) ?: throw IllegalArgumentException("Invalid bookDate: $trimmed")

      val todayUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
      }
      val maxAllowed = (todayUtc.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
      val minAllowed = (todayUtc.clone() as Calendar).apply {
        when (format) {
          IngStatementFormat.CAMT052 -> add(Calendar.DAY_OF_YEAR, -7)
          IngStatementFormat.CAMT053 -> add(Calendar.MONTH, -18)
        }
      }

      require(!bookDate.after(maxAllowed.time)) {
        "bookDate cannot be more than 1 day in the future."
      }
      require(!bookDate.before(minAllowed.time)) {
        when (format) {
          IngStatementFormat.CAMT052 -> "CAMT.052 bookDate cannot be older than 7 days."
          IngStatementFormat.CAMT053 -> "CAMT.053 bookDate cannot be older than 18 months."
        }
      }
      return trimmed
    }

    private fun buildIngOkHttpClient(
      baseUrl: String,
      certPinsCsv: String,
      isDebugBuild: Boolean,
    ): OkHttpClient {
      val builder = BillingBackendClient.buildOkHttpClient(
        baseUrl = baseUrl,
        certPinsCsv = certPinsCsv,
        isDebugBuild = isDebugBuild,
      ).newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)

      if (isDebugBuild) {
        builder.interceptors().removeAll { it is HttpLoggingInterceptor }
        val logging = HttpLoggingInterceptor().apply {
          level = HttpLoggingInterceptor.Level.BASIC
          redactHeader("Authorization")
          redactHeader("Signature")
          redactHeader("X-JWS-Signature")
          redactHeader("Cookie")
          redactHeader("Set-Cookie")
        }
        builder.addInterceptor(logging)
      }
      return builder.build()
    }
  }
}
