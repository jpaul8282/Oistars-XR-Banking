package com.example.auth

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class PinLockoutStatus(
  val isLockedOut: Boolean,
  val remainingSeconds: Long,
  val failedAttempts: Int,
)

sealed interface PinVerifyResult {
  data object Success : PinVerifyResult
  data class InvalidPin(val failedAttempts: Int, val attemptsRemainingBeforeLockout: Int) : PinVerifyResult
  data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
  data object NotEnrolled : PinVerifyResult
}

/**
 * Stores and verifies per-user vault PINs using a random 16-byte salt and PBKDF2-HMAC-SHA256
 * inside private app preferences (allowBackup=false). Plaintext PINs are never persisted.
 */
object PinCredentialManager {
  private const val PREFS_NAME = "oistars_pin_vault"
  private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
  private const val PBKDF2_ITERATIONS = 120_000
  private const val KEY_LENGTH_BITS = 256
  private const val SALT_BYTES = 16
  private const val MAX_ATTEMPTS_PER_WINDOW = 5
  private const val BASE_LOCKOUT_MS = 30_000L
  private const val MAX_LOCKOUT_MS = 300_000L

  const val MIN_PIN_LENGTH = 4
  const val MAX_PIN_LENGTH = 6

  fun isValidPinFormat(pin: CharArray): Boolean =
    pin.size in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

  fun isValidPinFormat(pin: String): Boolean =
    pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

  fun hasPinEnrolled(context: Context, userId: String): Boolean {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val prefix = keyPrefix(userId)
    val hash = prefs.getString("${prefix}_hash", null)
    val salt = prefs.getString("${prefix}_salt", null)
    return !hash.isNullOrBlank() && !salt.isNullOrBlank()
  }

  fun enrollPin(context: Context, userId: String, pin: CharArray): Boolean {
    if (!isValidPinFormat(pin)) {
      pin.fill('\u0000')
      return false
    }
    val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
    val digest = deriveKey(pin, salt)
    return try {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val prefix = keyPrefix(userId)
      prefs.edit()
        .putString("${prefix}_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
        .putString("${prefix}_hash", Base64.encodeToString(digest, Base64.NO_WRAP))
        .putInt("${prefix}_failures", 0)
        .putLong("${prefix}_lock_until", 0L)
        .putInt("${prefix}_lock_tier", 0)
        .apply()
      true
    } finally {
      pin.fill('\u0000')
      digest.fill(0)
      salt.fill(0)
    }
  }

  fun lockoutStatus(
    context: Context,
    userId: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): PinLockoutStatus {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val prefix = keyPrefix(userId)
    val lockUntil = prefs.getLong("${prefix}_lock_until", 0L)
    val failures = prefs.getInt("${prefix}_failures", 0)
    val remainingMs = (lockUntil - nowEpochMs).coerceAtLeast(0L)
    return PinLockoutStatus(
      isLockedOut = remainingMs > 0L,
      remainingSeconds = if (remainingMs > 0L) ((remainingMs + 999L) / 1000L) else 0L,
      failedAttempts = failures,
    )
  }

  fun verifyPin(
    context: Context,
    userId: String,
    candidatePin: CharArray,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): PinVerifyResult {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val prefix = keyPrefix(userId)
    val lockStatus = lockoutStatus(context, userId, nowEpochMs)
    if (lockStatus.isLockedOut) {
      candidatePin.fill('\u0000')
      return PinVerifyResult.LockedOut(lockStatus.remainingSeconds)
    }

    val storedSaltB64 = prefs.getString("${prefix}_salt", null)
    val storedHashB64 = prefs.getString("${prefix}_hash", null)
    if (storedSaltB64.isNullOrBlank() || storedHashB64.isNullOrBlank()) {
      candidatePin.fill('\u0000')
      return PinVerifyResult.NotEnrolled
    }

    val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
    val expectedHash = Base64.decode(storedHashB64, Base64.NO_WRAP)
    val actualHash = deriveKey(candidatePin, salt)

    return try {
      val matches = isValidPinFormat(candidatePin) && MessageDigest.isEqual(expectedHash, actualHash)
      if (matches) {
        prefs.edit()
          .putInt("${prefix}_failures", 0)
          .putLong("${prefix}_lock_until", 0L)
          .putInt("${prefix}_lock_tier", 0)
          .apply()
        PinVerifyResult.Success
      } else {
        val nextFailures = prefs.getInt("${prefix}_failures", 0) + 1
        if (nextFailures >= MAX_ATTEMPTS_PER_WINDOW) {
          val tier = prefs.getInt("${prefix}_lock_tier", 0).coerceAtMost(4)
          val durationMs = (BASE_LOCKOUT_MS * (1L shl tier)).coerceAtMost(MAX_LOCKOUT_MS)
          prefs.edit()
            .putInt("${prefix}_failures", 0)
            .putLong("${prefix}_lock_until", nowEpochMs + durationMs)
            .putInt("${prefix}_lock_tier", tier + 1)
            .apply()
          PinVerifyResult.LockedOut((durationMs + 999L) / 1000L)
        } else {
          prefs.edit()
            .putInt("${prefix}_failures", nextFailures)
            .apply()
          PinVerifyResult.InvalidPin(
            failedAttempts = nextFailures,
            attemptsRemainingBeforeLockout = MAX_ATTEMPTS_PER_WINDOW - nextFailures,
          )
        }
      }
    } finally {
      candidatePin.fill('\u0000')
      actualHash.fill(0)
      expectedHash.fill(0)
      salt.fill(0)
    }
  }

  fun clearPin(context: Context, userId: String) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val prefix = keyPrefix(userId)
    prefs.edit()
      .remove("${prefix}_salt")
      .remove("${prefix}_hash")
      .remove("${prefix}_failures")
      .remove("${prefix}_lock_until")
      .remove("${prefix}_lock_tier")
      .apply()
  }

  private fun deriveKey(pin: CharArray, salt: ByteArray): ByteArray {
    return try {
      val spec = PBEKeySpec(pin, salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
      val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
      val encoded = factory.generateSecret(spec).encoded
      spec.clearPassword()
      encoded
    } catch (_: Exception) {
      val md = MessageDigest.getInstance("SHA-256")
      val pinBytes = String(pin).toByteArray(Charsets.UTF_8)
      try {
        var digest = md.digest(salt + pinBytes)
        repeat(4_096) {
          md.reset()
          digest = md.digest(digest + salt)
        }
        digest
      } finally {
        pinBytes.fill(0)
      }
    }
  }

  private fun keyPrefix(userId: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(userId.ifBlank { "local" }.toByteArray(Charsets.UTF_8))
    return digest.take(12).joinToString("") { "%02x".format(it) }
  }
}
