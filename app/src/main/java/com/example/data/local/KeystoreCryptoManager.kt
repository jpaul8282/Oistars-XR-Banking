package com.example.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretKeyProvider {
  fun getOrCreateSecretKey(): SecretKey
}

class AndroidKeystoreSecretKeyProvider(
  private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretKeyProvider {
  override fun getOrCreateSecretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
    if (existing != null) {
      return existing.secretKey
    }
    val keyGenerator = KeyGenerator.getInstance(
      KeyProperties.KEY_ALGORITHM_AES,
      ANDROID_KEYSTORE,
    )
    val spec = KeyGenParameterSpec.Builder(
      keyAlias,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  private companion object {
    const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val DEFAULT_KEY_ALIAS = "oistars_local_cache_aes256"
  }
}

/**
 * Encrypts sensitive local cache fields at rest using AES-256-GCM backed by Android Keystore.
 * Ciphertext format: Base64(12-byte IV || ciphertext+GCM tag).
 */
class KeystoreCryptoManager(
  private val secretKeyProvider: SecretKeyProvider = AndroidKeystoreSecretKeyProvider(),
) {
  fun encrypt(plaintext: String): String {
    if (plaintext.isEmpty()) return ""
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, secretKeyProvider.getOrCreateSecretKey())
    val iv = cipher.iv
    val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    val combined = ByteArray(iv.size + encrypted.size)
    System.arraycopy(iv, 0, combined, 0, iv.size)
    System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
    return PREFIX_V1 + Base64.encodeToString(combined, Base64.NO_WRAP)
  }

  fun decrypt(ciphertext: String): String {
    if (ciphertext.isEmpty()) return ""
    if (!ciphertext.startsWith(PREFIX_V1)) {
      throw IllegalArgumentException("Unsupported encrypted cache format.")
    }
    val combined = Base64.decode(ciphertext.removePrefix(PREFIX_V1), Base64.NO_WRAP)
    require(combined.size > GCM_IV_LENGTH_BYTES) { "Corrupted encrypted payload." }
    val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
    val payload = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(
      Cipher.DECRYPT_MODE,
      secretKeyProvider.getOrCreateSecretKey(),
      GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
    )
    return String(cipher.doFinal(payload), Charsets.UTF_8)
  }

  private companion object {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_IV_LENGTH_BYTES = 12
    const val GCM_TAG_LENGTH_BITS = 128
    const val PREFIX_V1 = "enc:v1:"
  }
}
