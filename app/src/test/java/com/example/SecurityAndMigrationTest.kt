package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.auth.BiometricAuthManager
import com.example.data.local.AvatarStorageManager
import com.example.data.local.KeystoreCryptoManager
import com.example.data.local.OistarsLocalDatabase
import com.example.data.local.SecretKeyProvider
import com.example.data.model.SensitiveInputValidator
import com.example.data.network.BillingBackendClient
import kotlinx.coroutines.runBlocking
import okhttp3.logging.HttpLoggingInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndMigrationTest {

  @Test
  fun `manifest disables cloud backup for sensitive payout cache`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val flags = context.applicationInfo.flags
    assertEquals(0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
  }

  @Test
  fun `keystore crypto manager encrypts and roundtrips without exposing plaintext`() {
    val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
    val testKey: SecretKey = keyGen.generateKey()
    val manager = KeystoreCryptoManager(
      secretKeyProvider = object : SecretKeyProvider {
        override fun getOrCreateSecretKey(): SecretKey = testKey
      },
    )

    val original = "Cloud GPU Payout • Chase •••• 4829"
    val ciphertext = manager.encrypt(original)
    assertTrue(ciphertext.startsWith("enc:v1:"))
    assertFalse(ciphertext.contains("4829"))
    assertNotEquals(original, ciphertext)
    assertEquals(original, manager.decrypt(ciphertext))
  }

  @Test
  fun `sensitive input validator rejects raw PAN IBAN and stripe secret keys`() {
    assertTrue(SensitiveInputValidator.containsDisallowedSensitiveData("4111 2222 3333 4444"))
    assertTrue(SensitiveInputValidator.containsDisallowedSensitiveData("DE89370400440532013000"))
    assertTrue(SensitiveInputValidator.containsDisallowedSensitiveData("sk_live_51N9xTestSecretKey999"))
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData("Chase Treasury •••• 4829"))
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData("•••• 0210"))
  }

  @Test
  fun `release okhttp client disables HTTP logging and parses rotation pins`() {
    val releaseClient = BillingBackendClient.buildOkHttpClient(
      baseUrl = "https://billing.oistars.example",
      certPinsCsv = "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=,sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
      isDebugBuild = false,
    )
    assertTrue(releaseClient.interceptors.none { it is HttpLoggingInterceptor })
    assertNotEquals(okhttp3.CertificatePinner.DEFAULT, releaseClient.certificatePinner)

    val pins = BillingBackendClient.parsePins(
      "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=, invalid_pin , sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
    )
    assertEquals(2, pins.size)
  }

  @Test
  fun `room migration 1 to 2 preserves payout audit records`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbFile = File(context.cacheDir, "migration_test_${System.nanoTime()}.db")
    try {
      // Seed v1 database schema manually via SupportSQLiteOpenHelper
      val helper = FrameworkSQLiteOpenHelperFactory().create(
        SupportSQLiteOpenHelper.Configuration.builder(context)
          .name(dbFile.absolutePath)
          .callback(
            object : SupportSQLiteOpenHelper.Callback(1) {
              override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                  """
                  CREATE TABLE IF NOT EXISTS `cached_payout_audits` (
                    `id` TEXT NOT NULL,
                    `userId` TEXT NOT NULL,
                    `amountCents` INTEGER NOT NULL,
                    `currency` TEXT NOT NULL,
                    `encryptedSummary` TEXT NOT NULL,
                    `encryptedReference` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `createdAtEpochMs` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                  )
                  """.trimIndent(),
                )
              }

              override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            },
          )
          .build(),
      )
      helper.writableDatabase.use { v1Db ->
        v1Db.execSQL(
          """
          INSERT INTO `cached_payout_audits`
          (`id`, `userId`, `amountCents`, `currency`, `encryptedSummary`, `encryptedReference`, `status`, `createdAtEpochMs`)
          VALUES ('tx_1', 'user_abc', 125000, 'USD', 'enc:v1:abc', 'enc:v1:ref', 'PENDING', 1734000000000)
          """.trimIndent(),
        )
      }
      helper.close()

      // Re-open with Room v2 applying MIGRATION_1_2 (no fallbackToDestructiveMigration)
      val roomDb = Room.databaseBuilder(context, OistarsLocalDatabase::class.java, dbFile.absolutePath)
        .addMigrations(OistarsLocalDatabase.MIGRATION_1_2)
        .allowMainThreadQueries()
        .build()
      try {
        val migrated = runBlocking { roomDb.localCacheDao().getPayoutAudits("user_abc") }
        assertEquals(1, migrated.size)
        assertEquals("tx_1", migrated.first().id)
        assertEquals(125000L, migrated.first().amountCents)
        assertEquals("PENDING", migrated.first().status)
      } finally {
        roomDb.close()
      }
    } finally {
      dbFile.delete()
    }
  }

  @Test
  fun `biometric authenticators require strong biometric on API 30 plus`() {
    val expected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
      BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }
    assertEquals(expected, BiometricAuthManager.allowedAuthenticators())
  }

  @Test
  fun `avatar storage center crops and scales rectangular bitmaps cleanly`() {
    val wide = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
    val scaled = AvatarStorageManager.centerCropAndScale(wide, 256)
    try {
      assertEquals(256, scaled.width)
      assertEquals(256, scaled.height)
    } finally {
      wide.recycle()
      if (!scaled.isRecycled) {
        scaled.recycle()
      }
    }
  }
}
