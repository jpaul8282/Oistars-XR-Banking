package com.example.auth

import android.content.Context

enum class AutoLockTimeout(val label: String, val durationMs: Long) {
  ON_EXIT("On Exit", 0L),
  MIN_1("1 min", 60_000L),
  MIN_5("5 min", 300_000L),
  MIN_15("15 min", 900_000L),
  MIN_30("30 min", 1_800_000L);

  companion object {
    val DEFAULT = MIN_5

    fun fromRaw(raw: String?): AutoLockTimeout =
      entries.firstOrNull { it.name == raw } ?: DEFAULT
  }
}

/**
 * Manages the single-unlock session preference and auto-lock timing logic.
 * Once the user unlocks the vault (via PIN or biometric), all protected surfaces
 * (Vault, Payouts, Profile, XR floating panels) stay unlocked until either:
 *  - inactivity exceeds the chosen [AutoLockTimeout],
 *  - the app returns from background after the timeout (or immediately for [AutoLockTimeout.ON_EXIT]),
 *  - or the user manually taps Lock Session.
 */
object SessionSecurityManager {
  private const val PREFS_NAME = "oistars_session_security"
  private const val KEY_TIMEOUT_PREFIX = "auto_lock_timeout_"

  fun getAutoLockTimeout(context: Context, userId: String): AutoLockTimeout {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return AutoLockTimeout.fromRaw(prefs.getString("$KEY_TIMEOUT_PREFIX$userId", AutoLockTimeout.DEFAULT.name))
  }

  fun setAutoLockTimeout(context: Context, userId: String, timeout: AutoLockTimeout) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString("$KEY_TIMEOUT_PREFIX$userId", timeout.name)
      .apply()
  }

  fun shouldAutoLock(
    lastActiveEpochMs: Long,
    nowEpochMs: Long,
    timeout: AutoLockTimeout,
    returnedFromBackground: Boolean,
  ): Boolean {
    if (lastActiveEpochMs <= 0L) return false
    if (timeout == AutoLockTimeout.ON_EXIT) return returnedFromBackground
    val elapsed = nowEpochMs - lastActiveEpochMs
    return elapsed >= timeout.durationMs
  }

  fun remainingMillis(
    lastActiveEpochMs: Long,
    nowEpochMs: Long,
    timeout: AutoLockTimeout,
  ): Long {
    if (timeout == AutoLockTimeout.ON_EXIT) return 0L
    if (lastActiveEpochMs <= 0L) return timeout.durationMs
    val elapsed = (nowEpochMs - lastActiveEpochMs).coerceAtLeast(0L)
    return (timeout.durationMs - elapsed).coerceAtLeast(0L)
  }

  fun formatCountdown(remainingMs: Long, timeout: AutoLockTimeout): String {
    if (timeout == AutoLockTimeout.ON_EXIT) return "Locks on exit"
    val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0L) {
      "${mins}m ${secs.toString().padStart(2, '0')}s"
    } else {
      "${secs}s"
    }
  }
}
