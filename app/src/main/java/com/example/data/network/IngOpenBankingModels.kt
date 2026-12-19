package com.example.data.network

import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Specification constants sourced from:
 * Real-time Account Reporting API v8.1.1 (ING Bank NV, OpenAPI 3.0.3).
 */
object IngOpenBankingSpec {
  const val TITLE = "Real-time Account Reporting API"
  const val VERSION = "8.1.1"
  const val PRODUCTION_BASE_URL = "https://api.ing.com"
  const val OAUTH_AUTHORIZATION_URL = "https://api.ing.com/oauth2/token"
  const val OAUTH_TOKEN_URL = "https://api.ing.com/oauth2/token"
  const val SCOPE_BALANCES_VIEW = "payment-accounts:balances:view"
  const val SCOPE_TRANSACTIONS_VIEW = "payment-accounts:transactions:view"
  val REQUIRED_SCOPES = listOf(SCOPE_BALANCES_VIEW, SCOPE_TRANSACTIONS_VIEW)
}

enum class IngApiEndpoint(
  val operationId: String,
  val method: String,
  val pathTemplate: String,
  val tag: String,
  val summary: String,
  val usesJwsSignature: Boolean,
  val deprecated: Boolean = false,
) {
  // Active v2/v3 & CAMT endpoints
  LIST_ACCOUNTS_V2(
    operationId = "listAccountsV2",
    method = "GET",
    pathTemplate = "/v2/openbanking/accounts",
    tag = "Account Details",
    summary = "Lists all granted European ING wholesale payment accounts",
    usesJwsSignature = true,
  ),
  GET_BALANCES_V2(
    operationId = "getAccountBalanceV2",
    method = "GET",
    pathTemplate = "/v2/openbanking/accounts/{account-id}/balances",
    tag = "Account Balance",
    summary = "Returns ISO 20022 balances (closingBooked, interimAvailable, etc.)",
    usesJwsSignature = true,
  ),
  GET_TRANSACTIONS_V3_STANDARD(
    operationId = "getAccountTransactionsV3Standard",
    method = "GET",
    pathTemplate = "/v3/openbanking/accounts/{account-id}/transactions/standard",
    tag = "Account Transactions",
    summary = "Returns booked, pending, and info transactions (standard schema)",
    usesJwsSignature = true,
  ),
  GET_TRANSACTIONS_V3_EXTENDED(
    operationId = "getAccountTransactionsV3Extended",
    method = "GET",
    pathTemplate = "/v3/openbanking/accounts/{account-id}/transactions/extended",
    tag = "Account Transactions",
    summary = "Returns extended transactions with FX, batch, purpose, and bank tx codes",
    usesJwsSignature = true,
  ),
  GET_CARD_TRANSACTIONS_V2(
    operationId = "getCardAccountTransactionsV2",
    method = "GET",
    pathTemplate = "/v2/openbanking/card-accounts/{account-id}/transactions",
    tag = "Card Account Transactions",
    summary = "Returns booked and pending transactions for a card account",
    usesJwsSignature = true,
  ),
  GET_STATEMENT_CAMT052(
    operationId = "getAccountStatementMessagesCamt052",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts/{account-id}/statement-messages/camt052",
    tag = "Statement-messages",
    summary = "Intraday CAMT.052 statement messages (max 7 days history)",
    usesJwsSignature = true,
  ),
  GET_STATEMENT_CAMT053(
    operationId = "getAccountStatementMessagesCamt053",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts/{account-id}/statement-messages/camt053",
    tag = "Statement-messages",
    summary = "End-of-day CAMT.053 statement messages (max 18 months history)",
    usesJwsSignature = true,
  ),

  // Deprecated legacy endpoints documented in v8.1.1
  LIST_ACCOUNTS_V1(
    operationId = "listAccountsV1",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts",
    tag = "Account Details",
    summary = "Deprecated v1 account listing (use v2)",
    usesJwsSignature = false,
    deprecated = true,
  ),
  GET_BALANCES_V1(
    operationId = "getAccountBalanceV1",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts/{account-id}/balances",
    tag = "Account Balance",
    summary = "Deprecated v1 balance lookup (use v2)",
    usesJwsSignature = false,
    deprecated = true,
  ),
  GET_TRANSACTIONS_V1(
    operationId = "getAccountTransactionsV1",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts/{account-id}/transactions",
    tag = "Account Transactions",
    summary = "Deprecated v1 transactions lookup (use v3 standard)",
    usesJwsSignature = false,
    deprecated = true,
  ),
  GET_TRANSACTIONS_V2(
    operationId = "getAccountTransactionsV2",
    method = "GET",
    pathTemplate = "/v2/openbanking/accounts/{account-id}/transactions",
    tag = "Account Transactions",
    summary = "Deprecated v2 transactions lookup (use v3 extended)",
    usesJwsSignature = false,
    deprecated = true,
  ),
  GET_CARD_TRANSACTIONS_V1(
    operationId = "getCardAccountTransactionsV1",
    method = "GET",
    pathTemplate = "/v1/openbanking/card-accounts/{account-id}/transactions",
    tag = "Card Account Transactions",
    summary = "Deprecated v1 card transactions (use v2)",
    usesJwsSignature = false,
    deprecated = true,
  ),
  GET_STATEMENT_LEGACY(
    operationId = "getAccountStatementMessages",
    method = "GET",
    pathTemplate = "/v1/openbanking/accounts/{account-id}/statement-messages",
    tag = "Statement-messages",
    summary = "Deprecated statement messages endpoint (use camt052/camt053)",
    usesJwsSignature = true,
    deprecated = true,
  );

  companion object {
    val activeEndpoints: List<IngApiEndpoint> get() = entries.filterNot { it.deprecated }
    val deprecatedEndpoints: List<IngApiEndpoint> get() = entries.filter { it.deprecated }
  }
}

enum class IngBalanceType(val wireName: String, val displayLabel: String) {
  CLOSING_AVAILABLE("closingAvailable", "Closing Available"),
  CLOSING_BOOKED("closingBooked", "Closing Booked"),
  EXPECTED("expected", "Expected"),
  INTERIM_AVAILABLE("interimAvailable", "Interim Available"),
  INTERIM_BOOKED("interimBooked", "Interim Booked"),
  PREVIOUSLY_CLOSED_BOOKED("previouslyClosedBooked", "Prev. Closed Booked");

  companion object {
    fun fromWire(raw: String?): IngBalanceType =
      entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) } ?: INTERIM_AVAILABLE
  }
}

enum class IngTransactionStatus(val code: String, val label: String) {
  BOOK("BOOK", "Booked"),
  PDNG("PDNG", "Pending"),
  INFO("INFO", "Info");

  companion object {
    fun fromWire(raw: String?): IngTransactionStatus =
      entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: BOOK
  }
}

enum class IngMessageCategory {
  WARNING,
  ERROR;

  companion object {
    fun fromWire(raw: String?): IngMessageCategory =
      if (raw.equals("WARNING", ignoreCase = true)) WARNING else ERROR
  }
}

enum class IngTppErrorCode {
  FORMAT_ERROR,
  ING_ERROR,
  INVALID_HEADER,
  NOT_FOUND,
  PERIOD_INVALID,
  RESOURCE_UNKNOWN,
  REQUESTED_BALANCES_INVALID,
  REQUESTED_CURRENCY_INVALID,
  SERVICE_BLOCKED,
  SERVICE_UNAVAILABLE,
  THROTTLING_ERROR,
  UNKNOWN;

  companion object {
    fun fromWire(raw: String?): IngTppErrorCode =
      entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
  }
}

data class IngTppMessage(
  val code: IngTppErrorCode,
  val subcode: String? = null,
  val text: String? = null,
  val category: IngMessageCategory = IngMessageCategory.ERROR,
  val path: String? = null,
)

class IngTppErrorException(
  val httpStatus: Int,
  val messages: List<IngTppMessage>,
  val xRequestId: String? = null,
  val xJwsSignature: String? = null,
  override val message: String = messages.firstOrNull()?.let { m ->
    buildString {
      append(m.code.name)
      m.subcode?.let { append(" ($it)") }
      m.text?.takeIf { it.isNotBlank() }?.let { append(": $it") }
    }
  } ?: "ING Open Banking request failed (HTTP $httpStatus)",
) : RuntimeException(message)

data class IngOpenBankingResponseMeta(
  val xRequestId: String? = null,
  val xJwsSignature: String? = null,
  val xTransactionValidityPeriod: String? = null,
  val xAdjustedDateFrom: String? = null,
  val xNextPage: String? = null,
  val xNextBookdate: String? = null,
  val xFromDateTime: String? = null,
  val xToDateTime: String? = null,
)

data class IngAmount(
  val currency: String,
  val amount: BigDecimal,
) {
  /** Converts fractional ISO 4217 amount accurately to integer cents without floating-point drift. */
  fun toCents(): Long = amount
    .movePointRight(2)
    .setScale(0, RoundingMode.HALF_UP)
    .longValueExact()

  val isDebit: Boolean get() = amount.signum() < 0
}

data class IngCounterpartyAccount(
  val iban: String? = null,
  val bban: String? = null,
  val bic: String? = null,
) {
  fun maskedIdentifier(): String {
    val cleanIban = iban?.filterNot { it.isWhitespace() }?.takeIf { it.isNotEmpty() }
    if (cleanIban != null) {
      return if (cleanIban.length >= 8) {
        "${cleanIban.take(4)} •••• ${cleanIban.takeLast(4)}"
      } else {
        "•••• ${cleanIban.takeLast(4)}"
      }
    }
    val cleanBban = bban?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanBban != null) return "•••• ${cleanBban.takeLast(4)}"
    return "External Account"
  }
}

data class IngStructuredRemittance(
  val referenceType: String? = null,
  val referenceIssuer: String? = null,
  val reference: String? = null,
)

data class IngCurrencyExchange(
  val srcCcy: String,
  val xchgRate: BigDecimal,
)

data class IngAccountLinks(
  val balancesHref: String? = null,
  val transactionHrefs: List<String> = emptyList(),
)

data class IngAccount(
  val resourceId: String,
  val iban: String? = null,
  val name: String,
  val currency: String,
  val product: String,
  val links: IngAccountLinks = IngAccountLinks(),
) {
  fun maskedIban(): String {
    val clean = iban?.filterNot { it.isWhitespace() }.orEmpty()
    if (clean.isBlank()) return "Multi-currency / No IBAN"
    return if (clean.length >= 8) {
      "${clean.take(4)} •••• •••• ${clean.takeLast(4)}"
    } else {
      "•••• ${clean.takeLast(4)}"
    }
  }
}

data class IngAccountsResponse(
  val accounts: List<IngAccount>,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

data class IngAccountReference(
  val iban: String? = null,
  val maskedPan: String? = null,
  val currency: String? = null,
)

data class IngBalance(
  val balanceType: IngBalanceType,
  val balanceAmount: IngAmount,
  val lastChangeDateTime: String? = null,
  val referenceDate: String? = null,
)

data class IngBalancesResponse(
  val account: IngAccountReference? = null,
  val balances: List<IngBalance>,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

data class IngTransaction(
  val transactionId: String,
  val endToEndId: String,
  val bookingDate: String? = null,
  val valueDate: String? = null,
  val executionDateTime: String,
  val transactionAmount: IngAmount,
  val creditorName: String? = null,
  val creditorAccount: IngCounterpartyAccount? = null,
  val debtorName: String? = null,
  val debtorAccount: IngCounterpartyAccount? = null,
  val transactionType: String? = null,
  val remittanceInformationUnstructured: String? = null,
  val remittanceInformationStructured: IngStructuredRemittance? = null,
  val bucketStatus: IngTransactionStatus = IngTransactionStatus.BOOK,
) {
  fun displayCounterparty(): String = when {
    transactionAmount.isDebit -> creditorName ?: creditorAccount?.maskedIdentifier() ?: "Outgoing Transfer"
    else -> debtorName ?: debtorAccount?.maskedIdentifier() ?: "Incoming Transfer"
  }

  fun toBankTransaction(accountId: String, fallbackCurrency: CurrencyCode): BankTransaction {
    val currency = runCatching { CurrencyCode.fromRaw(transactionAmount.currency) }.getOrDefault(fallbackCurrency)
    val type = if (transactionAmount.isDebit) TransactionType.PAYOUT else TransactionType.DEPOSIT
    val status = when (bucketStatus) {
      IngTransactionStatus.PDNG -> TransactionStatus.PENDING
      IngTransactionStatus.BOOK,
      IngTransactionStatus.INFO,
      -> TransactionStatus.COMPLETED
    }
    val ref = endToEndId.takeIf { it.isNotBlank() && !it.equals("Not Provided", ignoreCase = true) }
      ?: transactionId
    return BankTransaction(
      id = "ing_${transactionId.take(40)}",
      title = displayCounterparty().take(80),
      txType = type.name,
      amountCents = kotlin.math.abs(transactionAmount.toCents()),
      currency = currency.name,
      category = transactionType?.takeIf { it.isNotBlank() }?.take(32) ?: "ING Open Banking",
      referenceCode = "ING-${ref.take(18)}",
      destinationLabel = if (type == TransactionType.PAYOUT) {
        creditorAccount?.maskedIdentifier() ?: creditorName
      } else {
        debtorAccount?.maskedIdentifier() ?: debtorName
      },
      sourceBlockName = "ING ${accountId.take(8)}",
      note = remittanceInformationUnstructured?.take(160)
        ?: remittanceInformationStructured?.reference?.take(160),
      status = status.name,
      createdAt = parseIsoTimestampOrNull(executionDateTime)?.let { Timestamp(it) },
    )
  }
}

data class IngTransactionsResponse(
  val account: IngAccountReference? = null,
  val booked: List<IngTransaction>,
  val pending: List<IngTransaction>,
  val info: List<IngTransaction>,
  val nextPageHref: String? = null,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

data class IngTransactionV2(
  val transactionId: String,
  val batchIndicator: Boolean = false,
  val batchNumberOfTransactions: Int? = null,
  val endToEndId: String? = null,
  val mandateId: String? = null,
  val checkId: String? = null,
  val creditorId: String? = null,
  val bookingDate: String? = null,
  val valueDate: String? = null,
  val executionDateTime: String,
  val transactionAmount: IngAmount,
  val currencyExchange: IngCurrencyExchange? = null,
  val creditorName: String? = null,
  val creditorAccount: IngCounterpartyAccount? = null,
  val creditorAgent: String? = null,
  val ultimateCreditor: String? = null,
  val debtorName: String? = null,
  val debtorAccount: IngCounterpartyAccount? = null,
  val debtorAgent: String? = null,
  val ultimateDebtor: String? = null,
  val transactionType: String? = null,
  val remittanceInformationUnstructured: String? = null,
  val remittanceInformationStructured: IngStructuredRemittance? = null,
  val purposeCode: String? = null,
  val bankTransactionCode: String? = null,
  val proprietaryBankTransactionCode: String? = null,
  val additionalInformation: String? = null,
  val bucketStatus: IngTransactionStatus = IngTransactionStatus.BOOK,
) {
  fun displayCounterparty(): String = when {
    transactionAmount.isDebit -> ultimateCreditor ?: creditorName ?: creditorAccount?.maskedIdentifier() ?: "Outgoing Transfer"
    else -> ultimateDebtor ?: debtorName ?: debtorAccount?.maskedIdentifier() ?: "Incoming Transfer"
  }

  fun toBankTransaction(accountId: String, fallbackCurrency: CurrencyCode): BankTransaction {
    val currency = runCatching { CurrencyCode.fromRaw(transactionAmount.currency) }.getOrDefault(fallbackCurrency)
    val type = if (transactionAmount.isDebit) TransactionType.PAYOUT else TransactionType.DEPOSIT
    val status = if (bucketStatus == IngTransactionStatus.PDNG) {
      TransactionStatus.PENDING
    } else {
      TransactionStatus.COMPLETED
    }
    val ref = endToEndId?.takeIf { it.isNotBlank() && !it.equals("Not Provided", ignoreCase = true) }
      ?: transactionId
    val noteParts = buildList {
      remittanceInformationUnstructured?.takeIf { it.isNotBlank() }?.let { add(it) }
      purposeCode?.takeIf { it.isNotBlank() }?.let { add("Purpose: $it") }
      bankTransactionCode?.takeIf { it.isNotBlank() }?.let { add("BTC: $it") }
      currencyExchange?.let { add("FX ${it.srcCcy} @ ${it.xchgRate.toPlainString()}") }
    }
    return BankTransaction(
      id = "ing_${transactionId.take(40)}",
      title = displayCounterparty().take(80),
      txType = type.name,
      amountCents = kotlin.math.abs(transactionAmount.toCents()),
      currency = currency.name,
      category = transactionType?.takeIf { it.isNotBlank() }?.take(32) ?: "ING Extended",
      referenceCode = "ING-${ref.take(18)}",
      destinationLabel = if (type == TransactionType.PAYOUT) {
        creditorAccount?.maskedIdentifier() ?: creditorName
      } else {
        debtorAccount?.maskedIdentifier() ?: debtorName
      },
      sourceBlockName = "ING ${accountId.take(8)}",
      note = noteParts.joinToString(" • ").take(160).ifBlank { null },
      status = status.name,
      createdAt = parseIsoTimestampOrNull(executionDateTime)?.let { Timestamp(it) },
    )
  }
}

data class IngTransactionsResponseV2(
  val account: IngAccountReference? = null,
  val booked: List<IngTransactionV2>,
  val pending: List<IngTransactionV2>,
  val info: List<IngTransactionV2>,
  val nextPageHref: String? = null,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

data class IngCardTransaction(
  val cardTransactionId: String? = null,
  val transactionDate: String? = null,
  val bookingDate: String? = null,
  val transactionAmount: IngAmount,
  val maskedPan: String? = null,
  val transactionDetails: String? = null,
  val bucketStatus: IngTransactionStatus = IngTransactionStatus.BOOK,
)

data class IngCardTransactionsResponse(
  val cardAccount: IngAccountReference? = null,
  val booked: List<IngCardTransaction>,
  val pending: List<IngCardTransaction>,
  val nextPageHref: String? = null,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

enum class IngStatementFormat(val label: String, val pathSuffix: String, val maxHistoryDays: Int) {
  CAMT052("CAMT.052 (Intraday)", "camt052", 7),
  CAMT053("CAMT.053 (End-of-Day)", "camt053", 548),
}

data class IngStatementMessagesResponse(
  val format: IngStatementFormat,
  val bookDate: String,
  val noContent: Boolean,
  val rawDocumentJson: String? = null,
  val meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
)

data class IngBackendSpecStatus(
  val title: String = IngOpenBankingSpec.TITLE,
  val version: String = IngOpenBankingSpec.VERSION,
  val baseUrl: String = IngOpenBankingSpec.PRODUCTION_BASE_URL,
  val scopes: List<String> = IngOpenBankingSpec.REQUIRED_SCOPES,
  val configured: Boolean = false,
  val oauthConfigured: Boolean = false,
  val oauthConnected: Boolean = false,
  val storeAdapter: String? = null,
  val missingRequirements: List<String> = emptyList(),
  val missingOAuthRequirements: List<String> = emptyList(),
)

data class IngOAuthStatus(
  val connected: Boolean = false,
  val hasRefreshToken: Boolean = false,
  val expiresAtMs: Long? = null,
  val expiresInSeconds: Long? = null,
  val scopes: List<String> = IngOpenBankingSpec.REQUIRED_SCOPES,
  val oauthConfigured: Boolean = false,
  val missingOAuthRequirements: List<String> = emptyList(),
  val staticTokenConfigured: Boolean = false,
  val updatedAtMs: Long? = null,
)

data class IngOAuthAuthorizeResponse(
  val authorizationUrl: String,
  val state: String,
  val redirectUri: String,
  val scopes: List<String>,
  val expiresAtMs: Long? = null,
)

data class IngLedgerEntryPayload(
  val id: String,
  val referenceCode: String,
  val remotePayoutId: String? = null,
  val amountCents: Long,
  val txType: String,
  val currency: String,
)

data class IngReconciliationSummary(
  val accountId: String,
  val currency: String,
  val bookedBalanceCents: Long? = null,
  val balanceType: String? = null,
  val matchedCount: Int = 0,
  val unmatchedIngCount: Int = 0,
  val unmatchedLedgerCount: Int = 0,
  val totalIngTransactions: Int = 0,
  val totalLedgerEntries: Int = 0,
  val ingNetCents: Long = 0L,
  val ledgerNetCents: Long = 0L,
  val discrepancyCents: Long = 0L,
  val lastSyncedAtIso: String = "",
)

/**
 * Strict JSON parser aligned with ING Real-time Account Reporting API v8.1.1 schemas.
 */
object IngJsonParser {

  fun parseAccountsResponse(
    json: JSONObject,
    meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
  ): IngAccountsResponse {
    val arr = json.optJSONArray("accounts") ?: JSONArray()
    val accounts = buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val resourceId = obj.optString("resourceId").takeIf { it.isNotBlank() } ?: continue
        val linksObj = obj.optJSONObject("_links")
        val balancesHref = linksObj?.optJSONObject("balances")?.optString("href")?.takeIf { it.isNotBlank() }
        val txHrefsArr = linksObj?.optJSONObject("transactions")?.optJSONArray("hrefs")
        val txHrefs = buildList {
          if (txHrefsArr != null) {
            for (j in 0 until txHrefsArr.length()) {
              val item = txHrefsArr.opt(j)
              when (item) {
                is String -> item.takeIf { it.isNotBlank() }?.let(::add)
                is JSONObject -> item.optString("href").takeIf { it.isNotBlank() }?.let(::add)
              }
            }
          }
        }
        add(
          IngAccount(
            resourceId = resourceId,
            iban = obj.optStringOrNull("iban"),
            name = obj.optString("name", "ING Account"),
            currency = obj.optString("currency", "EUR"),
            product = obj.optString("product", "Current Account"),
            links = IngAccountLinks(
              balancesHref = balancesHref,
              transactionHrefs = txHrefs,
            ),
          ),
        )
      }
    }
    return IngAccountsResponse(accounts = accounts, meta = meta)
  }

  fun parseBalancesResponse(
    json: JSONObject,
    meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
  ): IngBalancesResponse {
    val account = json.optJSONObject("account")?.let(::parseAccountReference)
    val arr = json.optJSONArray("balances") ?: JSONArray()
    val balances = buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val amountObj = obj.optJSONObject("balanceAmount") ?: continue
        val amount = parseAmount(amountObj) ?: continue
        add(
          IngBalance(
            balanceType = IngBalanceType.fromWire(obj.optString("balanceType")),
            balanceAmount = amount,
            lastChangeDateTime = obj.optStringOrNull("lastChangeDateTime"),
            referenceDate = obj.optStringOrNull("referenceDate"),
          ),
        )
      }
    }
    return IngBalancesResponse(account = account, balances = balances, meta = meta)
  }

  fun parseTransactionsResponse(
    json: JSONObject,
    meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
  ): IngTransactionsResponse {
    val account = json.optJSONObject("account")?.let(::parseAccountReference)
    val txRoot = json.optJSONObject("transactions") ?: JSONObject()
    val nextHref = txRoot.optJSONObject("_links")?.optJSONObject("next")?.optStringOrNull("href")
    return IngTransactionsResponse(
      account = account,
      booked = parseTxList(txRoot.optJSONArray("booked"), IngTransactionStatus.BOOK),
      pending = parseTxList(txRoot.optJSONArray("pending"), IngTransactionStatus.PDNG),
      info = parseTxList(txRoot.optJSONArray("info"), IngTransactionStatus.INFO),
      nextPageHref = nextHref,
      meta = meta,
    )
  }

  fun parseTransactionsResponseV2(
    json: JSONObject,
    meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
  ): IngTransactionsResponseV2 {
    val account = json.optJSONObject("account")?.let(::parseAccountReference)
    val txRoot = json.optJSONObject("transactions") ?: JSONObject()
    val nextHref = txRoot.optJSONObject("_links")?.optJSONObject("next")?.optStringOrNull("href")
    return IngTransactionsResponseV2(
      account = account,
      booked = parseTxV2List(txRoot.optJSONArray("booked"), IngTransactionStatus.BOOK),
      pending = parseTxV2List(txRoot.optJSONArray("pending"), IngTransactionStatus.PDNG),
      info = parseTxV2List(txRoot.optJSONArray("info"), IngTransactionStatus.INFO),
      nextPageHref = nextHref,
      meta = meta,
    )
  }

  fun parseCardTransactionsResponse(
    json: JSONObject,
    meta: IngOpenBankingResponseMeta = IngOpenBankingResponseMeta(),
  ): IngCardTransactionsResponse {
    val account = json.optJSONObject("cardAccount")?.let(::parseAccountReference)
    val root = json.optJSONObject("cardTransactions") ?: JSONObject()
    val nextHref = root.optJSONObject("_links")?.optJSONObject("next")?.optStringOrNull("href")
    return IngCardTransactionsResponse(
      cardAccount = account,
      booked = parseCardTxList(root.optJSONArray("booked"), IngTransactionStatus.BOOK),
      pending = parseCardTxList(root.optJSONArray("pending"), IngTransactionStatus.PDNG),
      nextPageHref = nextHref,
      meta = meta,
    )
  }

  fun parseTppMessages(json: JSONObject?): List<IngTppMessage> {
    val arr = json?.optJSONArray("tppMessages") ?: return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        add(
          IngTppMessage(
            code = IngTppErrorCode.fromWire(obj.optString("code")),
            subcode = obj.optStringOrNull("subcode"),
            text = obj.optStringOrNull("text"),
            category = IngMessageCategory.fromWire(obj.optString("category")),
            path = obj.optStringOrNull("path"),
          ),
        )
      }
    }
  }

  fun parseSpecStatus(json: JSONObject): IngBackendSpecStatus {
    val scopes = parseStringArray(json.optJSONArray("scopes")).ifEmpty { IngOpenBankingSpec.REQUIRED_SCOPES }
    val missing = parseStringArray(json.optJSONArray("missingRequirements"))
    val missingOAuth = parseStringArray(json.optJSONArray("missingOAuthRequirements"))
    return IngBackendSpecStatus(
      title = json.optString("title", IngOpenBankingSpec.TITLE),
      version = json.optString("version", IngOpenBankingSpec.VERSION),
      baseUrl = json.optString("baseUrl", IngOpenBankingSpec.PRODUCTION_BASE_URL),
      scopes = scopes,
      configured = json.optBoolean("configured", false),
      oauthConfigured = json.optBoolean("oauthConfigured", false),
      oauthConnected = json.optBoolean("oauthConnected", false),
      storeAdapter = json.optStringOrNull("storeAdapter"),
      missingRequirements = missing,
      missingOAuthRequirements = missingOAuth,
    )
  }

  fun parseOAuthStatus(json: JSONObject): IngOAuthStatus = IngOAuthStatus(
    connected = json.optBoolean("connected", false),
    hasRefreshToken = json.optBoolean("hasRefreshToken", false),
    expiresAtMs = if (json.has("expiresAtMs") && !json.isNull("expiresAtMs")) json.optLong("expiresAtMs") else null,
    expiresInSeconds = if (json.has("expiresInSeconds") && !json.isNull("expiresInSeconds")) json.optLong("expiresInSeconds") else null,
    scopes = parseStringArray(json.optJSONArray("scopes")).ifEmpty { IngOpenBankingSpec.REQUIRED_SCOPES },
    oauthConfigured = json.optBoolean("oauthConfigured", false),
    missingOAuthRequirements = parseStringArray(json.optJSONArray("missingOAuthRequirements")),
    staticTokenConfigured = json.optBoolean("staticTokenConfigured", false),
    updatedAtMs = if (json.has("updatedAtMs") && !json.isNull("updatedAtMs")) json.optLong("updatedAtMs") else null,
  )

  fun parseOAuthAuthorizeResponse(json: JSONObject): IngOAuthAuthorizeResponse =
    IngOAuthAuthorizeResponse(
      authorizationUrl = json.optString("authorizationUrl", ""),
      state = json.optString("state", ""),
      redirectUri = json.optString("redirectUri", ""),
      scopes = parseStringArray(json.optJSONArray("scopes")).ifEmpty { IngOpenBankingSpec.REQUIRED_SCOPES },
      expiresAtMs = if (json.has("expiresAtMs") && !json.isNull("expiresAtMs")) json.optLong("expiresAtMs") else null,
    )

  fun parseReconciliationSummary(json: JSONObject): IngReconciliationSummary =
    IngReconciliationSummary(
      accountId = json.optString("accountId", ""),
      currency = json.optString("currency", "EUR"),
      bookedBalanceCents = if (json.has("bookedBalanceCents") && !json.isNull("bookedBalanceCents")) {
        json.optLong("bookedBalanceCents")
      } else {
        null
      },
      balanceType = json.optStringOrNull("balanceType"),
      matchedCount = json.optInt("matchedCount", 0),
      unmatchedIngCount = json.optInt("unmatchedIngCount", 0),
      unmatchedLedgerCount = json.optInt("unmatchedLedgerCount", 0),
      totalIngTransactions = json.optInt("totalIngTransactions", 0),
      totalLedgerEntries = json.optInt("totalLedgerEntries", 0),
      ingNetCents = json.optLong("ingNetCents", 0L),
      ledgerNetCents = json.optLong("ledgerNetCents", 0L),
      discrepancyCents = json.optLong("discrepancyCents", 0L),
      lastSyncedAtIso = json.optString("lastSyncedAtIso", ""),
    )

  private fun parseStringArray(arr: JSONArray?): List<String> = buildList {
    if (arr != null) {
      for (i in 0 until arr.length()) {
        arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
      }
    }
  }

  private fun parseAccountReference(obj: JSONObject): IngAccountReference = IngAccountReference(
    iban = obj.optStringOrNull("iban"),
    maskedPan = obj.optStringOrNull("maskedPan"),
    currency = obj.optStringOrNull("currency"),
  )

  private fun parseAmount(obj: JSONObject): IngAmount? {
    val currency = obj.optStringOrNull("currency") ?: return null
    val rawVal = obj.opt("amount") ?: return null
    val amount = runCatching {
      when (rawVal) {
        is BigDecimal -> rawVal
        is Number -> BigDecimal(rawVal.toString())
        is String -> BigDecimal(rawVal.trim())
        else -> return null
      }
    }.getOrNull() ?: return null
    return IngAmount(currency = currency, amount = amount)
  }

  private fun parseCounterparty(obj: JSONObject?): IngCounterpartyAccount? {
    if (obj == null) return null
    return IngCounterpartyAccount(
      iban = obj.optStringOrNull("iban"),
      bban = obj.optStringOrNull("bban"),
      bic = obj.optStringOrNull("bic"),
    )
  }

  private fun parseStructuredRemittance(obj: JSONObject?): IngStructuredRemittance? {
    if (obj == null) return null
    return IngStructuredRemittance(
      referenceType = obj.optStringOrNull("referenceType"),
      referenceIssuer = obj.optStringOrNull("referenceIssuer"),
      reference = obj.optStringOrNull("reference"),
    )
  }

  private fun parseTxList(arr: JSONArray?, status: IngTransactionStatus): List<IngTransaction> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val txId = obj.optStringOrNull("transactionId") ?: continue
        val amount = obj.optJSONObject("transactionAmount")?.let(::parseAmount) ?: continue
        add(
          IngTransaction(
            transactionId = txId,
            endToEndId = obj.optString("endToEndId", "Not Provided"),
            bookingDate = obj.optStringOrNull("bookingDate"),
            valueDate = obj.optStringOrNull("valueDate"),
            executionDateTime = obj.optString("executionDateTime", ""),
            transactionAmount = amount,
            creditorName = obj.optStringOrNull("creditorName"),
            creditorAccount = parseCounterparty(obj.optJSONObject("creditorAccount")),
            debtorName = obj.optStringOrNull("debtorName"),
            debtorAccount = parseCounterparty(obj.optJSONObject("debtorAccount")),
            transactionType = obj.optStringOrNull("transactionType"),
            remittanceInformationUnstructured = obj.optStringOrNull("remittanceInformationUnstructured"),
            remittanceInformationStructured = parseStructuredRemittance(
              obj.optJSONObject("remittanceInformationStructured"),
            ),
            bucketStatus = status,
          ),
        )
      }
    }
  }

  private fun parseTxV2List(arr: JSONArray?, status: IngTransactionStatus): List<IngTransactionV2> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val txId = obj.optStringOrNull("transactionId") ?: continue
        val amount = obj.optJSONObject("transactionAmount")?.let(::parseAmount) ?: continue
        val fx = obj.optJSONObject("currencyExchange")?.let { fxObj ->
          val src = fxObj.optStringOrNull("srcCcy")
          val rateRaw = fxObj.opt("xchgRate")?.toString()
          val rate = rateRaw?.let { runCatching { BigDecimal(it) }.getOrNull() }
          if (src != null && rate != null) IngCurrencyExchange(src, rate) else null
        }
        add(
          IngTransactionV2(
            transactionId = txId,
            batchIndicator = obj.optBoolean("batchIndicator", false),
            batchNumberOfTransactions = if (obj.has("batchNumberOfTransactions") && !obj.isNull("batchNumberOfTransactions")) {
              obj.optInt("batchNumberOfTransactions")
            } else {
              null
            },
            endToEndId = obj.optStringOrNull("endToEndId"),
            mandateId = obj.optStringOrNull("mandateId"),
            checkId = obj.optStringOrNull("checkId"),
            creditorId = obj.optStringOrNull("creditorId"),
            bookingDate = obj.optStringOrNull("bookingDate"),
            valueDate = obj.optStringOrNull("valueDate"),
            executionDateTime = obj.optString("executionDateTime", ""),
            transactionAmount = amount,
            currencyExchange = fx,
            creditorName = obj.optStringOrNull("creditorName"),
            creditorAccount = parseCounterparty(obj.optJSONObject("creditorAccount")),
            creditorAgent = obj.optStringOrNull("creditorAgent"),
            ultimateCreditor = obj.optStringOrNull("ultimateCreditor"),
            debtorName = obj.optStringOrNull("debtorName"),
            debtorAccount = parseCounterparty(obj.optJSONObject("debtorAccount")),
            debtorAgent = obj.optStringOrNull("debtorAgent"),
            ultimateDebtor = obj.optStringOrNull("ultimateDebtor"),
            transactionType = obj.optStringOrNull("transactionType"),
            remittanceInformationUnstructured = obj.optStringOrNull("remittanceInformationUnstructured"),
            remittanceInformationStructured = parseStructuredRemittance(
              obj.optJSONObject("remittanceInformationStructured"),
            ),
            purposeCode = obj.optStringOrNull("purposeCode"),
            bankTransactionCode = obj.optStringOrNull("bankTransactionCode"),
            proprietaryBankTransactionCode = obj.optStringOrNull("proprietaryBankTransactionCode"),
            additionalInformation = obj.optStringOrNull("additionalInformation"),
            bucketStatus = status,
          ),
        )
      }
    }
  }

  private fun parseCardTxList(arr: JSONArray?, status: IngTransactionStatus): List<IngCardTransaction> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val amount = obj.optJSONObject("transactionAmount")?.let(::parseAmount) ?: continue
        add(
          IngCardTransaction(
            cardTransactionId = obj.optStringOrNull("cardTransactionId"),
            transactionDate = obj.optStringOrNull("transactionDate"),
            bookingDate = obj.optStringOrNull("bookingDate"),
            transactionAmount = amount,
            maskedPan = obj.optStringOrNull("maskedPan"),
            transactionDetails = obj.optStringOrNull("transactionDetails"),
            bucketStatus = status,
          ),
        )
      }
    }
  }

  private fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = optString(key)
    return value.takeIf { it.isNotBlank() && it != "null" }
  }
}

internal fun parseIsoTimestampOrNull(raw: String?): Date? {
  if (raw.isNullOrBlank()) return null
  val patterns = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd",
  )
  for (pattern in patterns) {
    val parsed = runCatching {
      SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
      }.parse(raw.trim())
    }.getOrNull()
    if (parsed != null) return parsed
  }
  return null
}
