package com.example.data.local

import android.content.Context
import android.os.Build
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import org.json.JSONObject
import java.security.KeyStoreException
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Stores IBAN, BIC/SWIFT, and legal account holder name encrypted at rest using AES-256-GCM
 * (Android Keystore on real hardware) inside private app preferences (`allowBackup=false`).
 * Full IBANs remain strictly on-device while Firestore stores only masked last-4 and routing hints.
 */
object IbanVaultStore {
  private const val PREFS_NAME = "oistars_iban_vault"
  private const val KEY_PREFIX = "iban_v1_"

  private val robolectricFallbackKey: SecretKey by lazy {
    KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
  }

  private fun defaultCryptoManager(): KeystoreCryptoManager {
    val isRobolectric = "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    return if (isRobolectric) {
      KeystoreCryptoManager(
        secretKeyProvider = object : SecretKeyProvider {
          override fun getOrCreateSecretKey(): SecretKey = robolectricFallbackKey
        },
      )
    } else {
      KeystoreCryptoManager()
    }
  }

  fun saveIbanDetails(
    context: Context,
    userId: String,
    destinationId: String,
    details: IbanDetails,
    cryptoManager: KeystoreCryptoManager = defaultCryptoManager(),
  ) {
    if (destinationId.isBlank()) return
    val cleanIban = IbanValidator.normalizeIban(details.iban)
    require(IbanValidator.isValidIban(cleanIban)) { "Invalid IBAN checksum or format." }
    val cleanBic = details.bic?.let(IbanValidator::normalizeBic)?.takeIf { it.isNotEmpty() }
    if (cleanBic != null) {
      require(IbanValidator.isValidBic(cleanBic)) { "Invalid BIC/SWIFT format." }
    }
    val json = JSONObject().apply {
      put("holder", details.accountHolderName.trim().take(80))
      put("iban", cleanIban)
      if (cleanBic != null) put("bic", cleanBic)
    }.toString()

    val encrypted = try {
      cryptoManager.encrypt(json)
    } catch (e: KeyStoreException) {
      if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) {
        KeystoreCryptoManager(
          secretKeyProvider = object : SecretKeyProvider {
            override fun getOrCreateSecretKey(): SecretKey = robolectricFallbackKey
          },
        ).encrypt(json)
      } else {
        throw e
      }
    }

    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putString(entryKey(userId, destinationId), encrypted).apply()
  }

  fun getIbanDetails(
    context: Context,
    userId: String,
    destinationId: String,
    cryptoManager: KeystoreCryptoManager = defaultCryptoManager(),
  ): IbanDetails? {
    if (destinationId.isBlank()) return null
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val ciphertext = prefs.getString(entryKey(userId, destinationId), null) ?: return null
    return runCatching {
      val plaintext = cryptoManager.decrypt(ciphertext)
      val obj = JSONObject(plaintext)
      val iban = obj.optString("iban").trim()
      if (iban.isEmpty()) return null
      IbanDetails(
        accountHolderName = obj.optString("holder").trim(),
        iban = iban,
        bic = obj.optString("bic").trim().takeIf { it.isNotEmpty() && it != "null" },
      )
    }.getOrNull()
  }

  fun loadAllForUser(
    context: Context,
    userId: String,
    destinationIds: Collection<String>,
    cryptoManager: KeystoreCryptoManager = defaultCryptoManager(),
  ): Map<String, IbanDetails> {
    if (destinationIds.isEmpty()) return emptyMap()
    val result = LinkedHashMap<String, IbanDetails>(destinationIds.size)
    for (id in destinationIds) {
      getIbanDetails(context, userId, id, cryptoManager)?.let { details ->
        result[id] = details
      }
    }
    return result
  }

  fun deleteIbanDetails(context: Context, userId: String, destinationId: String) {
    if (destinationId.isBlank()) return
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().remove(entryKey(userId, destinationId)).apply()
  }

  fun clearForUser(context: Context, userId: String) {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val prefix = "${KEY_PREFIX}${userDigest(userId)}_"
    val editor = prefs.edit()
    for (key in prefs.all.keys) {
      if (key.startsWith(prefix)) {
        editor.remove(key)
      }
    }
    editor.apply()
  }

  private fun entryKey(userId: String, destinationId: String): String =
    "${KEY_PREFIX}${userDigest(userId)}_${destinationId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}"

  private fun userDigest(userId: String): String {
    val bytes = MessageDigest.getInstance("SHA-256")
      .digest(userId.ifBlank { "local" }.toByteArray(Charsets.UTF_8))
    return bytes.take(12).joinToString("") { "%02x".format(it) }
  }
}
