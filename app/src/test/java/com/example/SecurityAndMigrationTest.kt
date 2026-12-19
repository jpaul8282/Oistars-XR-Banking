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
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.PayoutDestination
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.VerificationStatus
import com.example.data.network.BillingBackendClient
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.google.firebase.Timestamp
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

  @Test
  fun `aegis security layer blocks DLP leaks script payloads locked blocks and daily cap breaches`() {
    val activeBlock = BankingBlock(id = "blk_1", blockName = "Operating", status = BlockStatus.ACTIVE.name)
    val lockedBlock = BankingBlock(id = "blk_locked", blockName = "Escrow", status = BlockStatus.LOCKED.name)
    val verifiedDest = PayoutDestination(
      id = "dst_1",
      label = "Chase Treasury",
      verificationStatus = VerificationStatus.VERIFIED.name,
    )

    val panBlocked = AegisSecurityLayer.evaluateTransaction(
      title = "Payout to 4111 2222 3333 4444",
      txType = TransactionType.PAYOUT,
      amountCents = 5_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 250_000L,
    )
    assertEquals(AegisDecision.BLOCK, panBlocked.decision)
    assertTrue(panBlocked.riskScore >= 95)

    val secretBlocked = AegisSecurityLayer.evaluateTransaction(
      title = "Vendor Settlement",
      txType = TransactionType.PAYOUT,
      amountCents = 5_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = "token=sk_live_51N9xTestSecretKey999",
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 250_000L,
    )
    assertEquals(AegisDecision.BLOCK, secretBlocked.decision)

    val xssBlocked = AegisSecurityLayer.evaluateTransaction(
      title = "<script>alert(1)</script>",
      txType = TransactionType.DEPOSIT,
      amountCents = 5_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = null,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 250_000L,
    )
    assertEquals(AegisDecision.BLOCK, xssBlocked.decision)

    val lockedBlocked = AegisSecurityLayer.evaluateTransaction(
      title = "Locked Outflow",
      txType = TransactionType.PAYOUT,
      amountCents = 5_000L,
      sourceBlock = lockedBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 250_000L,
    )
    assertEquals(AegisDecision.BLOCK, lockedBlocked.decision)

    val nowMs = 1_734_000_000_000L
    val capBlocked = AegisSecurityLayer.evaluateTransaction(
      title = "Cap Exceeding Payout",
      txType = TransactionType.PAYOUT,
      amountCents = 60_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = null,
      recentTransactions = listOf(
        BankTransaction(
          id = "tx_prev",
          txType = TransactionType.PAYOUT.name,
          amountCents = 200_000L,
          status = TransactionStatus.COMPLETED.name,
          createdAt = Timestamp(nowMs / 1000L - 60L, 0),
        ),
      ),
      dailyPayoutLimitCents = 250_000L,
      nowEpochMs = nowMs,
    )
    assertEquals(AegisDecision.BLOCK, capBlocked.decision)
  }

  @Test
  fun `aegis challenges velocity bursts and high-cap payouts while allowing clean deposits`() {
    val activeBlock = BankingBlock(id = "blk_1", blockName = "Operating", status = BlockStatus.ACTIVE.name)
    val verifiedDest = PayoutDestination(
      id = "dst_1",
      label = "Chase Treasury",
      verificationStatus = VerificationStatus.VERIFIED.name,
    )
    val nowMs = 1_734_000_000_000L

    val burstTxs = (1..3).map { idx ->
      BankTransaction(
        id = "burst_$idx",
        txType = TransactionType.PAYOUT.name,
        amountCents = 1_000L,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(nowMs / 1000L - (idx * 30L), 0),
      )
    }
    val burstVerdict = AegisSecurityLayer.evaluateTransaction(
      title = "Rapid Supplier Run",
      txType = TransactionType.PAYOUT,
      amountCents = 5_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = null,
      recentTransactions = burstTxs,
      dailyPayoutLimitCents = 1_000_000L,
      nowEpochMs = nowMs,
    )
    assertEquals(AegisDecision.CHALLENGE, burstVerdict.decision)
    assertTrue(burstVerdict.reasons.any { it.contains("Velocity spike") })

    val highCapVerdict = AegisSecurityLayer.evaluateTransaction(
      title = "Large Treasury Draw",
      txType = TransactionType.PAYOUT,
      amountCents = 80_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = verifiedDest,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 100_000L,
      nowEpochMs = nowMs,
    )
    assertEquals(AegisDecision.CHALLENGE, highCapVerdict.decision)
    assertTrue(highCapVerdict.reasons.any { it.contains("75%") })

    val cleanDeposit = AegisSecurityLayer.evaluateTransaction(
      title = "Stripe Settlement Inflow",
      txType = TransactionType.DEPOSIT,
      amountCents = 50_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = null,
      note = "Monthly SaaS clearing",
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 100_000L,
      nowEpochMs = nowMs,
    )
    assertEquals(AegisDecision.ALLOW, cleanDeposit.decision)
  }

  @Test
  fun `aegis recordVerdict maintains hash-chained audit trail and posture scores 5 checks`() {
    AegisSecurityLayer.clearEvents()
    val first = AegisSecurityLayer.recordVerdict(
      actionType = TransactionType.DEPOSIT.name,
      verdict = com.example.security.AegisVerdict(AegisDecision.ALLOW, 5, listOf("Clean")),
      summary = "Deposit #1",
      timestampMs = 1_734_000_000_000L,
    )
    val second = AegisSecurityLayer.recordVerdict(
      actionType = TransactionType.PAYOUT.name,
      verdict = com.example.security.AegisVerdict(AegisDecision.CHALLENGE, 40, listOf("Step-up")),
      summary = "Payout #2",
      timestampMs = 1_734_000_001_000L,
    )
    assertEquals(64, first.chainHash.length)
    assertEquals(64, second.chainHash.length)
    assertNotEquals(first.chainHash, second.chainHash)
    assertEquals(2, AegisSecurityLayer.events.value.size)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val posture = AegisSecurityLayer.assessDeviceIntegrity(
      context = context,
      biometricGateEnabled = true,
      isBackendConfigured = true,
      isCertificatePinningActive = true,
    )
    assertEquals(5, posture.checks.size)
    assertTrue(posture.score in 0..100)
    assertTrue(posture.checks.first { it.name == "Cloud Backup Isolation" }.passed)
    assertTrue(posture.checks.first { it.name == "Gateway Transport Pinning" }.passed)
  }

  @Test
  fun `masked ING Bank Netherlands SEPA destination passes DLP and AEGIS while raw IBAN is blocked`() {
    val ingDest = PayoutDestination(
      id = "ing_bank_nv_2146",
      label = "Jurgen Paul Westerveld · ING",
      institutionName = "ING Bank, Netherlands",
      railType = "SEPA",
      accountLast4 = "2146",
      routingHint = "BIC INGBLA2XXX",
      currency = "EUR",
      primaryDefault = true,
      verificationStatus = VerificationStatus.VERIFIED.name,
    )
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData(ingDest.label))
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData(ingDest.institutionName))
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData(ingDest.routingHint))

    val syntheticNlIban = listOf("NL43", "INGB0006", "370000").joinToString("")
    assertTrue(SensitiveInputValidator.containsDisallowedSensitiveData(syntheticNlIban))

    val activeBlock = BankingBlock(id = "blk_1", blockName = "Operating", status = BlockStatus.ACTIVE.name)
    val verdict = AegisSecurityLayer.evaluateTransaction(
      title = "ING Supplier Settlement",
      txType = TransactionType.PAYOUT,
      amountCents = 25_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = ingDest,
      note = "SEPA clearing",
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
    )
    assertNotEquals(AegisDecision.BLOCK, verdict.decision)

    val blockedIbanVerdict = AegisSecurityLayer.evaluateTransaction(
      title = "Payout $syntheticNlIban",
      txType = TransactionType.PAYOUT,
      amountCents = 25_000L,
      sourceBlock = activeBlock,
      targetBlock = null,
      destination = ingDest,
      note = null,
      recentTransactions = emptyList(),
      dailyPayoutLimitCents = 2_500_000L,
    )
    assertEquals(AegisDecision.BLOCK, blockedIbanVerdict.decision)
  }
}
