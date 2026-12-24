package com.example.data.network

import androidx.compose.ui.graphics.Color
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldYield
import com.example.ui.theme.VaultGold
import com.example.ui.theme.VioletEscrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.concurrent.TimeUnit

data class FxRatesSnapshot(
  val baseCurrency: String,
  val rates: Map<String, Double>,
  val asOfDate: String,
  val fetchedAtMs: Long = System.currentTimeMillis(),
) {
  /** Returns rate such that 1 [baseCurrency] = rate [currencyCode]. */
  fun rateFromBase(currencyCode: String): Double? {
    val clean = currencyCode.trim().uppercase(Locale.US)
    if (clean == baseCurrency.uppercase(Locale.US)) return 1.0
    return rates[clean]?.takeIf { it.isFinite() && it > 0.0 }
  }

  /** Returns inverse rate such that 1 [currencyCode] = inv [baseCurrency]. */
  fun rateToBase(currencyCode: String): Double? {
    val fromBase = rateFromBase(currencyCode) ?: return null
    return 1.0 / fromBase
  }

  /** Converts integer cents in [fromCurrency] into [baseCurrency] integer cents using HALF_UP rounding. */
  fun convertToBaseCents(amountCents: Long, fromCurrency: String): Long? {
    val rate = rateFromBase(fromCurrency) ?: return null
    if (fromCurrency.equals(baseCurrency, ignoreCase = true)) return amountCents
    return BigDecimal.valueOf(amountCents)
      .divide(BigDecimal.valueOf(rate), 0, RoundingMode.HALF_UP)
      .longValueExact()
  }

  /** Converts integer cents between any two currencies present in this snapshot. */
  fun convertBetweenCents(
    amountCents: Long,
    fromCurrency: String,
    toCurrency: String,
  ): Long? {
    val cleanFrom = fromCurrency.trim().uppercase(Locale.US)
    val cleanTo = toCurrency.trim().uppercase(Locale.US)
    if (cleanFrom == cleanTo) return amountCents
    val fromRate = rateFromBase(cleanFrom) ?: return null
    val toRate = rateFromBase(cleanTo) ?: return null
    return BigDecimal.valueOf(amountCents)
      .multiply(BigDecimal.valueOf(toRate))
      .divide(BigDecimal.valueOf(fromRate), 0, RoundingMode.HALF_UP)
      .longValueExact()
  }

  /** Returns cross rate such that 1 [fromCurrency] = cross [toCurrency]. */
  fun crossRate(fromCurrency: String, toCurrency: String): Double? {
    val fromRate = rateFromBase(fromCurrency) ?: return null
    val toRate = rateFromBase(toCurrency) ?: return null
    return toRate / fromRate
  }
}

data class FxRateHistoryPoint(
  val date: String,
  val rate: Double,
)

data class FxRateSeries(
  val baseCurrency: String,
  val quoteCurrency: String,
  val points: List<FxRateHistoryPoint>,
  val days: Int,
) {
  val startRate: Double? get() = points.firstOrNull()?.rate
  val endRate: Double? get() = points.lastOrNull()?.rate
  val minRate: Double? get() = points.minOfOrNull { it.rate }
  val maxRate: Double? get() = points.maxOfOrNull { it.rate }
  val deltaPercent: Double?
    get() {
      val s = startRate ?: return null
      val e = endRate ?: return null
      if (s <= 0.0) return null
      return ((e - s) / s) * 100.0
    }
}

data class FxHistoricalBundle(
  val baseCurrency: String,
  val days: Int,
  val startDate: String,
  val endDate: String,
  val seriesByDate: Map<String, Map<String, Double>>,
) {
  /** Builds a cross-currency historical series for [fromCurrency]/[toCurrency] from the fetched bundle. */
  fun buildPairSeries(fromCurrency: String, toCurrency: String): FxRateSeries? {
    val from = fromCurrency.trim().uppercase(Locale.US)
    val to = toCurrency.trim().uppercase(Locale.US)
    val base = baseCurrency.trim().uppercase(Locale.US)
    if (from == to) return null
    val points = seriesByDate.entries
      .sortedBy { it.key }
      .mapNotNull { (date, dayRates) ->
        val fromRate = if (from == base) 1.0 else dayRates[from]
        val toRate = if (to == base) 1.0 else dayRates[to]
        if (fromRate != null && fromRate > 0.0 && toRate != null && toRate > 0.0) {
          FxRateHistoryPoint(date = date, rate = toRate / fromRate)
        } else {
          null
        }
      }
    if (points.isEmpty()) return null
    return FxRateSeries(
      baseCurrency = from,
      quoteCurrency = to,
      points = points,
      days = days,
    )
  }
}

data class FxCurrencyNodeSummary(
  val currencyCode: String,
  val symbol: String,
  val accentColor: Color,
  val nativeTotalCents: Long,
  val convertedToBaseCents: Long?,
  val shareFraction: Float,
  val blockCount: Int,
  val ingAccountCount: Int,
  val isBaseCurrency: Boolean,
  val rateFromBase: Double?,
  val rateToBase: Double?,
  val hasLiveRate: Boolean,
) {
  val totalSourceCount: Int get() = blockCount + ingAccountCount
}

fun currencyAccentColor(code: String): Color = when (code.trim().uppercase(Locale.US)) {
  "EUR" -> ElectricCyan
  "USD" -> EmeraldYield
  "GBP" -> VioletEscrow
  "CHF" -> VaultGold
  "JPY" -> CoralAlert
  "CAD" -> Color(0xFF38BDF8)
  "AUD" -> Color(0xFF34D399)
  else -> ElectricCyan
}

fun currencyDisplaySymbol(code: String): String = when (code.trim().uppercase(Locale.US)) {
  "EUR" -> "€"
  "USD" -> "$"
  "GBP" -> "£"
  "CHF" -> "Fr"
  "JPY" -> "¥"
  "CAD" -> "C$"
  "AUD" -> "A$"
  else -> code.trim().uppercase(Locale.US).take(3)
}

fun buildCurrencyNodeSummaries(
  blocks: List<BankingBlock>,
  ingAccounts: List<IngAccount>,
  ingBalances: List<IngBalance>,
  selectedIngAccountId: String?,
  baseCurrency: CurrencyCode,
  fxSnapshot: FxRatesSnapshot?,
): List<FxCurrencyNodeSummary> {
  val baseCode = baseCurrency.name.uppercase(Locale.US)
  val nativeTotals = linkedMapOf<String, Long>()
  val blockCounts = linkedMapOf<String, Int>()
  val ingCounts = linkedMapOf<String, Int>()

  blocks.forEach { block ->
    val code = block.currency.trim().uppercase(Locale.US).ifBlank { baseCode }
    nativeTotals[code] = (nativeTotals[code] ?: 0L) + block.balanceCents
    blockCounts[code] = (blockCounts[code] ?: 0) + 1
  }

  val preferredIngBal = ingBalances.firstOrNull { it.balanceType == IngBalanceType.CLOSING_BOOKED }
    ?: ingBalances.firstOrNull { it.balanceType == IngBalanceType.INTERIM_AVAILABLE }
    ?: ingBalances.firstOrNull()

  ingAccounts.forEach { acct ->
    val code = acct.currency.trim().uppercase(Locale.US).ifBlank { baseCode }
    ingCounts[code] = (ingCounts[code] ?: 0) + 1
    val shouldAddBalance = preferredIngBal != null &&
      (acct.resourceId == selectedIngAccountId || (selectedIngAccountId == null && ingAccounts.size == 1))
    val balCents = if (shouldAddBalance && preferredIngBal.balanceAmount.currency.equals(code, ignoreCase = true)) {
      preferredIngBal.balanceAmount.toCents()
    } else {
      0L
    }
    nativeTotals[code] = (nativeTotals[code] ?: 0L) + balCents
  }

  if (nativeTotals.isEmpty()) {
    nativeTotals[baseCode] = 0L
  }

  // Ensure live reference currencies are always present when snapshot is loaded and only 1 currency exists?
  // Keep strictly real user currencies + base currency so we don't invent fake zero-balance holdings;
  // if the user only has 1 currency AND live FX rates exist, surface top 2 FX reference peers as 0-balance FX rate nodes?
  // Better: only include currencies with actual blocks/ING accounts, plus base currency if empty,
  // and let the ticker strip show cross-rates for EUR/USD/GBP/CHF/JPY.
  val rawEntries = nativeTotals.keys.map { code ->
    val native = nativeTotals[code] ?: 0L
    val isBase = code == baseCode
    val rateFromBase = when {
      isBase -> 1.0
      fxSnapshot != null && fxSnapshot.baseCurrency.equals(baseCode, ignoreCase = true) -> fxSnapshot.rateFromBase(code)
      fxSnapshot != null -> fxSnapshot.crossRate(baseCode, code)
      else -> null
    }
    val rateToBase = rateFromBase?.takeIf { it > 0.0 }?.let { 1.0 / it }
    val converted = when {
      isBase -> native
      rateFromBase != null && rateFromBase > 0.0 -> BigDecimal.valueOf(native)
        .divide(BigDecimal.valueOf(rateFromBase), 0, RoundingMode.HALF_UP)
        .longValueExact()
      else -> null
    }
    Triple(code, native, Pair(rateFromBase, rateToBase)) to converted
  }

  val totalConverted = rawEntries.sumOf { (meta, converted) ->
    (converted ?: meta.second).coerceAtLeast(0L)
  }.coerceAtLeast(1L)

  return rawEntries.map { (meta, converted) ->
    val (code, native, ratesPair) = meta
    val isBase = code == baseCode
    val magnitude = (converted ?: native).coerceAtLeast(0L)
    FxCurrencyNodeSummary(
      currencyCode = code,
      symbol = currencyDisplaySymbol(code),
      accentColor = currencyAccentColor(code),
      nativeTotalCents = native,
      convertedToBaseCents = converted,
      shareFraction = if (rawEntries.size == 1 && magnitude == 0L) 1f else (magnitude.toFloat() / totalConverted.toFloat()).coerceIn(0f, 1f),
      blockCount = blockCounts[code] ?: 0,
      ingAccountCount = ingCounts[code] ?: 0,
      isBaseCurrency = isBase,
      rateFromBase = ratesPair.first,
      rateToBase = ratesPair.second,
      hasLiveRate = isBase || ratesPair.first != null,
    )
  }.sortedWith(
    compareByDescending<FxCurrencyNodeSummary> { it.isBaseCurrency }
      .thenByDescending { it.convertedToBaseCents ?: it.nativeTotalCents },
  )
}

object FxRatesParser {
  private val ISO_CURRENCY_REGEX = Regex("^[A-Z]{3}$")

  fun parseLatest(json: JSONObject, fetchedAtMs: Long = System.currentTimeMillis()): FxRatesSnapshot {
    val base = json.optString("base").trim().uppercase(Locale.US)
    require(ISO_CURRENCY_REGEX.matches(base)) {
      "Invalid base currency in FX response."
    }
    val date = json.optString("date").trim().ifBlank { "latest" }
    val ratesObj = json.optJSONObject("rates") ?: JSONObject()
    val parsedRates = linkedMapOf<String, Double>()
    val keys = ratesObj.keys()
    while (keys.hasNext()) {
      val key = keys.next().trim().uppercase(Locale.US)
      if (!ISO_CURRENCY_REGEX.matches(key)) continue
      val value = ratesObj.optDouble(key, Double.NaN)
      if (value.isFinite() && value > 0.0) {
        parsedRates[key] = value
      }
    }
    return FxRatesSnapshot(
      baseCurrency = base,
      rates = parsedRates,
      asOfDate = date,
      fetchedAtMs = fetchedAtMs,
    )
  }

  fun parseTimeSeries(json: JSONObject, requestedDays: Int): FxHistoricalBundle {
    val base = json.optString("base").trim().uppercase(Locale.US)
    require(ISO_CURRENCY_REGEX.matches(base)) {
      "Invalid base currency in FX history response."
    }
    val startDate = json.optString("start_date").trim()
    val endDate = json.optString("end_date").trim()
    val ratesByDateObj = json.optJSONObject("rates") ?: JSONObject()
    val sortedDates = buildList {
      val dateKeys = ratesByDateObj.keys()
      while (dateKeys.hasNext()) {
        add(dateKeys.next())
      }
    }.sorted()

    val parsed = linkedMapOf<String, Map<String, Double>>()
    sortedDates.forEach { dateStr ->
      val dayObj = ratesByDateObj.optJSONObject(dateStr) ?: return@forEach
      val dayRates = linkedMapOf<String, Double>()
      val currKeys = dayObj.keys()
      while (currKeys.hasNext()) {
        val code = currKeys.next().trim().uppercase(Locale.US)
        if (!ISO_CURRENCY_REGEX.matches(code)) continue
        val rate = dayObj.optDouble(code, Double.NaN)
        if (rate.isFinite() && rate > 0.0) {
          dayRates[code] = rate
        }
      }
      if (dayRates.isNotEmpty()) {
        parsed[dateStr] = dayRates
      }
    }

    return FxHistoricalBundle(
      baseCurrency = base,
      days = requestedDays,
      startDate = startDate,
      endDate = endDate,
      seriesByDate = parsed,
    )
  }
}

/**
 * Fetches live ECB reference FX conversion rates from the keyless HTTPS Frankfurter API.
 * Strictly validates ISO 4217 currency codes and HTTPS transport.
 */
class FxRatesClient(
  private val baseUrl: String = DEFAULT_BASE_URL,
  customClient: OkHttpClient? = null,
) {
  private val client: OkHttpClient = customClient ?: OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

  suspend fun fetchLatestRates(
    baseCurrency: String,
    targetCurrencies: Collection<String> = DEFAULT_TARGET_CURRENCIES,
  ): Result<FxRatesSnapshot> {
    return try {
      val validBase = validateIsoCurrency(baseCurrency)
      val targets = targetCurrencies
        .map { it.trim().uppercase(Locale.US) }
        .filter { ISO_CURRENCY_REGEX.matches(it) && it != validBase }
        .distinct()
        .sorted()

      val parsedBaseUrl = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid FX rates endpoint URL."))
      if (!parsedBaseUrl.isHttps) {
        return Result.failure(IllegalStateException("FX rates endpoint must use HTTPS."))
      }

      val url = parsedBaseUrl.newBuilder()
        .addPathSegments("v1/latest")
        .addQueryParameter("from", validBase)
        .apply {
          if (targets.isNotEmpty()) {
            addQueryParameter("to", targets.joinToString(","))
          }
        }
        .build()

      withContext(Dispatchers.IO) {
        val request = Request.Builder()
          .url(url)
          .get()
          .header("Accept", "application/json")
          .build()

        client.newCall(request).execute().use { response ->
          val body = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            throw IllegalStateException("FX rates unavailable (HTTP ${response.code})")
          }
          if (body.isBlank()) {
            throw IllegalStateException("Empty FX rates response")
          }
          Result.success(FxRatesParser.parseLatest(JSONObject(body)))
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun fetchHistoricalRates(
    baseCurrency: String,
    days: Int = 30,
    targetCurrencies: Collection<String> = DEFAULT_TARGET_CURRENCIES,
    todayEpochMs: Long = System.currentTimeMillis(),
  ): Result<FxHistoricalBundle> {
    return try {
      val safeDays = days.coerceIn(7, 90)
      val validBase = validateIsoCurrency(baseCurrency)
      val targets = targetCurrencies
        .map { it.trim().uppercase(Locale.US) }
        .filter { ISO_CURRENCY_REGEX.matches(it) && it != validBase }
        .distinct()
        .sorted()

      val parsedBaseUrl = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid FX rates endpoint URL."))
      if (!parsedBaseUrl.isHttps) {
        return Result.failure(IllegalStateException("FX rates endpoint must use HTTPS."))
      }

      val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
      }
      val endStr = fmt.format(java.util.Date(todayEpochMs))
      val startStr = fmt.format(java.util.Date(todayEpochMs - safeDays * 86_400_000L))

      val url = parsedBaseUrl.newBuilder()
        .addPathSegments("v1/$startStr..$endStr")
        .addQueryParameter("from", validBase)
        .apply {
          if (targets.isNotEmpty()) {
            addQueryParameter("to", targets.joinToString(","))
          }
        }
        .build()

      withContext(Dispatchers.IO) {
        val request = Request.Builder()
          .url(url)
          .get()
          .header("Accept", "application/json")
          .build()

        client.newCall(request).execute().use { response ->
          val body = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            throw IllegalStateException("FX history unavailable (HTTP ${response.code})")
          }
          if (body.isBlank()) {
            throw IllegalStateException("Empty FX history response")
          }
          Result.success(FxRatesParser.parseTimeSeries(JSONObject(body), safeDays))
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  companion object {
    const val DEFAULT_BASE_URL = "https://api.frankfurter.dev"
    val DEFAULT_TARGET_CURRENCIES = listOf("EUR", "USD", "GBP", "CHF", "JPY", "CAD", "AUD")
    private val ISO_CURRENCY_REGEX = Regex("^[A-Z]{3}$")

    fun validateIsoCurrency(raw: String): String {
      val upper = raw.trim().uppercase(Locale.US)
      require(ISO_CURRENCY_REGEX.matches(upper)) {
        "Currency must be a 3-letter ISO 4217 code."
      }
      return upper
    }
  }
}
