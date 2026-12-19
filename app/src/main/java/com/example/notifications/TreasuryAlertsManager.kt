package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SpendingCapStatus
import com.example.data.model.computeBlockSpendingHealth
import com.example.data.network.FxRatesSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class TreasuryAlertKind {
  CAP_WARNING,
  CAP_EXCEEDED,
  SCHEDULE_DUE,
  FX_TARGET_HIT,
}

data class TreasuryAlert(
  val dedupKey: String,
  val kind: TreasuryAlertKind,
  val title: String,
  val body: String,
  val isCritical: Boolean = false,
)

enum class FxAlertDirection(val symbol: String, val label: String) {
  AT_OR_ABOVE(">=", "At or above"),
  AT_OR_BELOW("<=", "At or below"),
}

data class FxRateAlert(
  val id: String,
  val baseCurrency: String,
  val quoteCurrency: String,
  val direction: FxAlertDirection,
  val targetRate: Double,
  val enabled: Boolean = true,
) {
  fun pairLabel(): String = "$baseCurrency/$quoteCurrency"

  fun isTriggeredBy(snapshot: FxRatesSnapshot): Boolean {
    if (!enabled) return false
    val current = snapshot.crossRate(baseCurrency, quoteCurrency) ?: return false
    return when (direction) {
      FxAlertDirection.AT_OR_ABOVE -> current >= targetRate
      FxAlertDirection.AT_OR_BELOW -> current <= targetRate
    }
  }
}

object FxRateAlertStore {
  private const val PREFS_NAME = "oistars_fx_rate_alerts"
  private const val ISO_REGEX = "^[A-Z]{3}$"

  private fun prefsKey(userId: String) = "alerts_$userId"

  fun loadAlerts(context: Context, userId: String): List<FxRateAlert> {
    val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getString(prefsKey(userId), null) ?: return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val base = obj.optString("base").uppercase(Locale.US)
          val quote = obj.optString("quote").uppercase(Locale.US)
          val rate = obj.optDouble("targetRate", Double.NaN)
          if (!Regex(ISO_REGEX).matches(base) || !Regex(ISO_REGEX).matches(quote) || base == quote) continue
          if (!rate.isFinite() || rate <= 0.0) continue
          val dir = if (obj.optString("direction") == FxAlertDirection.AT_OR_BELOW.name) {
            FxAlertDirection.AT_OR_BELOW
          } else {
            FxAlertDirection.AT_OR_ABOVE
          }
          add(
            FxRateAlert(
              id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
              baseCurrency = base,
              quoteCurrency = quote,
              direction = dir,
              targetRate = rate,
              enabled = obj.optBoolean("enabled", true),
            ),
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  fun saveAlert(
    context: Context,
    userId: String,
    baseCurrency: String,
    quoteCurrency: String,
    direction: FxAlertDirection,
    targetRate: Double,
  ): List<FxRateAlert> {
    val cleanBase = baseCurrency.trim().uppercase(Locale.US)
    val cleanQuote = quoteCurrency.trim().uppercase(Locale.US)
    require(Regex(ISO_REGEX).matches(cleanBase) && Regex(ISO_REGEX).matches(cleanQuote) && cleanBase != cleanQuote) {
      "Select two distinct 3-letter currency codes."
    }
    require(targetRate.isFinite() && targetRate > 0.0) {
      "Enter a positive target FX rate."
    }
    val existing = loadAlerts(context, userId).toMutableList()
    existing.removeAll { it.baseCurrency == cleanBase && it.quoteCurrency == cleanQuote && it.direction == direction }
    existing.add(
      FxRateAlert(
        id = UUID.randomUUID().toString(),
        baseCurrency = cleanBase,
        quoteCurrency = cleanQuote,
        direction = direction,
        targetRate = targetRate,
        enabled = true,
      ),
    )
    persist(context, userId, existing)
    return existing
  }

  fun deleteAlert(context: Context, userId: String, alertId: String): List<FxRateAlert> {
    val updated = loadAlerts(context, userId).filterNot { it.id == alertId }
    persist(context, userId, updated)
    return updated
  }

  private fun persist(context: Context, userId: String, alerts: List<FxRateAlert>) {
    val arr = JSONArray()
    alerts.take(25).forEach { alert ->
      arr.put(
        JSONObject().apply {
          put("id", alert.id)
          put("base", alert.baseCurrency)
          put("quote", alert.quoteCurrency)
          put("direction", alert.direction.name)
          put("targetRate", alert.targetRate)
          put("enabled", alert.enabled)
        },
      )
    }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(prefsKey(userId), arr.toString())
      .apply()
  }
}

object TreasuryAlertsManager {
  const val CHANNEL_ID = "oistars_treasury_alerts"
  private const val PREFS_SENT = "oistars_sent_alerts"
  private const val DUE_WINDOW_MS = 86_400_000L // 24 hours

  fun evaluateTreasuryAlerts(
    blocks: List<BankingBlock>,
    transactions: List<BankTransaction>,
    schedules: List<ScheduledTransfer>,
    fxSnapshot: FxRatesSnapshot? = null,
    fxAlerts: List<FxRateAlert> = emptyList(),
    nowMs: Long = System.currentTimeMillis(),
  ): List<TreasuryAlert> {
    val monthKey = SimpleDateFormat("yyyy-MM", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(nowMs))
    val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(nowMs))

    return buildList {
      // 1. Spending cap alerts
      blocks.forEach { block ->
        val health = computeBlockSpendingHealth(block, transactions, nowMs)
        when (health.status) {
          SpendingCapStatus.EXCEEDED -> add(
            TreasuryAlert(
              dedupKey = "cap_${block.id}_exceeded_$monthKey",
              kind = TreasuryAlertKind.CAP_EXCEEDED,
              title = "${block.blockName} exceeded monthly cap",
              body = "${health.utilizationPercent}% of monthly cap used.",
              isCritical = true,
            ),
          )
          SpendingCapStatus.WARNING -> add(
            TreasuryAlert(
              dedupKey = "cap_${block.id}_warning_$monthKey",
              kind = TreasuryAlertKind.CAP_WARNING,
              title = "${block.blockName} approaching cap",
              body = "${health.utilizationPercent}% used (alert at ${health.thresholdPercent}%).",
              isCritical = false,
            ),
          )
          else -> Unit
        }
      }

      // 2. Due / overdue recurring schedules (within next 24h)
      schedules.forEach { sched ->
        if (sched.statusEnum == ScheduleStatus.ACTIVE && sched.nextRunEpochMs in 1L..(nowMs + DUE_WINDOW_MS)) {
          val isOverdue = sched.nextRunEpochMs < nowMs
          add(
            TreasuryAlert(
              dedupKey = "sched_${sched.id}_$dayKey",
              kind = TreasuryAlertKind.SCHEDULE_DUE,
              title = if (isOverdue) "Overdue schedule: ${sched.title}" else "Schedule due soon: ${sched.title}",
              body = "${sched.frequencyEnum.label} transfer ready for review.",
              isCritical = isOverdue,
            ),
          )
        }
      }

      // 3. Target FX rate alerts
      if (fxSnapshot != null) {
        fxAlerts.forEach { alert ->
          if (alert.isTriggeredBy(fxSnapshot)) {
            val live = fxSnapshot.crossRate(alert.baseCurrency, alert.quoteCurrency) ?: return@forEach
            val fmt = if (alert.quoteCurrency == "JPY") "%.2f" else "%.4f"
            add(
              TreasuryAlert(
                dedupKey = "fx_${alert.id}_${fxSnapshot.asOfDate}",
                kind = TreasuryAlertKind.FX_TARGET_HIT,
                title = "FX target hit: ${alert.pairLabel()}",
                body = "Live ${fmt.format(Locale.US, live)} (${alert.direction.symbol} ${fmt.format(Locale.US, alert.targetRate)})",
                isCritical = false,
              ),
            )
          }
        }
      }
    }
  }

  fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
  }

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          "Treasury & FX Alerts",
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = "Monthly spending cap warnings, due recurring schedules, and FX target rate alerts."
        }
        manager.createNotificationChannel(channel)
      }
    }
  }

  /** Dispatches unseen alerts as local notifications if permission is granted. Returns newly posted count. */
  fun dispatchNewLocalAlerts(
    context: Context,
    userId: String,
    alerts: List<TreasuryAlert>,
  ): Int {
    if (alerts.isEmpty() || !hasNotificationPermission(context)) return 0
    ensureChannel(context)
    val prefs = context.getSharedPreferences(PREFS_SENT, Context.MODE_PRIVATE)
    val sentKey = "sent_$userId"
    val alreadySent = prefs.getStringSet(sentKey, emptySet())?.toMutableSet() ?: mutableSetOf()
    val nm = NotificationManagerCompat.from(context)
    var posted = 0

    alerts.forEach { alert ->
      if (alert.dedupKey in alreadySent) return@forEach
      val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(alert.title)
        .setContentText(alert.body)
        .setPriority(
          if (alert.isCritical) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
        )
        .setAutoCancel(true)
        .build()
      try {
        nm.notify(alert.dedupKey.hashCode(), notification)
        alreadySent.add(alert.dedupKey)
        posted++
      } catch (_: SecurityException) {
        return posted
      }
    }

    if (posted > 0) {
      val trimmed = if (alreadySent.size > 200) alreadySent.toList().takeLast(200).toSet() else alreadySent
      prefs.edit().putStringSet(sentKey, trimmed).apply()
    }
    return posted
  }
}
