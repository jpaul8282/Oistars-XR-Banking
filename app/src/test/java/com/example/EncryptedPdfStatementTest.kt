package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.security.EncryptedPdfStatementGenerator
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.theme.OistarsXrTheme
import com.google.firebase.Timestamp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EncryptedPdfStatementTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `availableMonths and buildMonthlySummary filter by month and compute accurate totals`() {
    val cal = Calendar.getInstance().apply {
      set(2026, Calendar.DECEMBER, 14, 10, 0, 0)
      set(Calendar.MILLISECOND, 0)
    }
    val decNowMs = cal.timeInMillis

    val decDepositTime = Calendar.getInstance().apply {
      set(2026, Calendar.DECEMBER, 5, 12, 0, 0)
    }.time
    val decPayoutTime = Calendar.getInstance().apply {
      set(2026, Calendar.DECEMBER, 8, 15, 30, 0)
    }.time
    val decCancelledTime = Calendar.getInstance().apply {
      set(2026, Calendar.DECEMBER, 9, 9, 0, 0)
    }.time
    val novPayoutTime = Calendar.getInstance().apply {
      set(2026, Calendar.NOVEMBER, 20, 14, 0, 0)
    }.time

    val transactions = listOf(
      BankTransaction(
        id = "tx_dec_1",
        title = "Enterprise Retainer",
        referenceCode = "DEP-1001",
        txType = TransactionType.DEPOSIT.name,
        amountCents = 250_000L,
        currency = CurrencyCode.EUR.name,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(decDepositTime),
      ),
      BankTransaction(
        id = "tx_dec_2",
        title = "Vendor Settlement",
        referenceCode = "PAY-1002",
        txType = TransactionType.PAYOUT.name,
        amountCents = 75_000L,
        currency = CurrencyCode.EUR.name,
        destinationLabel = "ING Bank N.V.",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(decPayoutTime),
      ),
      BankTransaction(
        id = "tx_dec_3",
        title = "Cancelled Payout",
        referenceCode = "PAY-1003",
        txType = TransactionType.PAYOUT.name,
        amountCents = 500_000L,
        currency = CurrencyCode.EUR.name,
        status = TransactionStatus.CANCELLED.name,
        createdAt = Timestamp(decCancelledTime),
      ),
      BankTransaction(
        id = "tx_nov_1",
        title = "Prior Month Payout",
        referenceCode = "PAY-0901",
        txType = TransactionType.PAYOUT.name,
        amountCents = 40_000L,
        currency = CurrencyCode.EUR.name,
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(novPayoutTime),
      ),
    )

    val blocks = listOf(
      BankingBlock(
        id = "blk_1",
        blockName = "Euro Treasury",
        balanceCents = 925_000L,
        currency = CurrencyCode.EUR.name,
        status = BlockStatus.ACTIVE.name,
      ),
    )

    val months = EncryptedPdfStatementGenerator.availableMonths(
      transactions = transactions,
      nowEpochMs = decNowMs,
      trailingCount = 6,
    )
    assertTrue(months.size >= 6)
    val decOption = months.first { it.fileSlug == "2026-12" }
    val novOption = months.first { it.fileSlug == "2026-11" }
    assertEquals(3, decOption.txCount)
    assertEquals(1, novOption.txCount)

    val decSummary = EncryptedPdfStatementGenerator.buildMonthlySummary(
      monthOption = decOption,
      accountHolder = "Ada Lovelace",
      businessEntity = "Oistars Treasury EU",
      accountEmail = "ada@oistars.example",
      currency = CurrencyCode.EUR,
      transactions = transactions,
      blocks = blocks,
      nowEpochMs = decNowMs,
    )

    assertEquals(3, decSummary.transactions.size)
    assertEquals(250_000L, decSummary.totalInflowCents)
    assertEquals(75_000L, decSummary.totalOutflowCents)
    assertEquals(175_000L, decSummary.netFlowCents)
    assertEquals(925_000L, decSummary.totalVaultBalanceCents)
    assertEquals(64, decSummary.integritySha256.length)
  }

  @Test
  fun `generateEncryptedStatementBytes encrypts stream with AES-128-CBC and round-trips decryption`() {
    val decDate = Calendar.getInstance().apply {
      set(2026, Calendar.DECEMBER, 10, 11, 15, 0)
    }.time
    val txs = listOf(
      BankTransaction(
        id = "tx_secret_1",
        title = "Confidential Vendor Payout",
        referenceCode = "PAY-9941",
        txType = TransactionType.PAYOUT.name,
        amountCents = 123_456L,
        currency = CurrencyCode.EUR.name,
        destinationLabel = "ING Bank N.V.",
        status = TransactionStatus.COMPLETED.name,
        createdAt = Timestamp(decDate),
      ),
    )
    val blocks = listOf(
      BankingBlock(
        id = "blk_main",
        blockName = "Primary Vault",
        balanceCents = 450_000L,
        currency = CurrencyCode.EUR.name,
      ),
    )
    val months = EncryptedPdfStatementGenerator.availableMonths(txs, nowEpochMs = decDate.time)
    val summary = EncryptedPdfStatementGenerator.buildMonthlySummary(
      monthOption = months.first(),
      accountHolder = "Test User",
      businessEntity = "Oistars Labs",
      accountEmail = "test@oistars.example",
      currency = CurrencyCode.EUR,
      transactions = txs,
      blocks = blocks,
      nowEpochMs = decDate.time,
    )

    val passphrase = "VaultPassword#2026"
    val pdfBytes = EncryptedPdfStatementGenerator.generateEncryptedStatementBytes(
      summary = summary,
      userPassword = passphrase,
      generatedEpochMs = decDate.time,
    )

    val pdfAscii = String(pdfBytes, Charsets.ISO_8859_1)
    assertTrue(pdfAscii.startsWith("%PDF-1.6"))
    assertTrue(pdfAscii.contains("/Filter /Standard /V 4 /R 4 /Length 128"))
    assertTrue(pdfAscii.contains("/CFM /AESV2"))
    assertTrue(pdfAscii.contains("xref"))
    assertTrue(pdfAscii.trimEnd().endsWith("%%EOF"))

    // Sensitive content must NOT appear in plaintext inside the raw PDF bytes
    assertFalse(pdfAscii.contains("Confidential Vendor Payout"))
    assertFalse(pdfAscii.contains("OISTARS XR - MONTHLY ENCRYPTED STATEMENT"))

    // Extract /O, /U, /P, and /ID from the generated PDF to verify cryptographic decryption
    val oHex = Regex("""/O <([0-9a-fA-F]{64})>""").find(pdfAscii)!!.groupValues[1]
    val uHex = Regex("""/U <([0-9a-fA-F]{64})>""").find(pdfAscii)!!.groupValues[1]
    val pVal = Regex("""/P (-?\d+)""").find(pdfAscii)!!.groupValues[1].toInt()
    val idHex = Regex("""/ID \[<([0-9a-fA-F]{32})>""").find(pdfAscii)!!.groupValues[1]

    val oBytes = hexToBytes(oHex)
    val uBytes = hexToBytes(uHex)
    val fileId = hexToBytes(idHex)

    val derivedKey = EncryptedPdfStatementGenerator.computeEncryptionKey(
      userPass = passphrase.toByteArray(Charsets.UTF_8),
      oValue = oBytes,
      permissions = pVal,
      fileId = fileId,
    )
    val verifiedU = EncryptedPdfStatementGenerator.computeUValue(derivedKey, fileId)
    assertArrayEquals(uBytes.copyOf(16), verifiedU.copyOf(16))

    // Wrong password must NOT match /U
    val wrongKey = EncryptedPdfStatementGenerator.computeEncryptionKey(
      userPass = "WrongPassword!".toByteArray(Charsets.UTF_8),
      oValue = oBytes,
      permissions = pVal,
      fileId = fileId,
    )
    val wrongU = EncryptedPdfStatementGenerator.computeUValue(wrongKey, fileId)
    assertFalse(uBytes.copyOf(16).contentEquals(wrongU.copyOf(16)))

    // Locate content stream object 9 and decrypt with AES-128-CBC using derived object key
    val objHeader = "9 0 obj\n"
    val objStart = pdfAscii.indexOf(objHeader)
    assertTrue(objStart >= 0)
    val streamMarker = "\nstream\n"
    val streamStart = pdfAscii.indexOf(streamMarker, objStart) + streamMarker.length
    val endStreamMarker = "\nendstream"
    val streamEnd = pdfAscii.indexOf(endStreamMarker, streamStart)
    val encryptedPayload = pdfBytes.copyOfRange(streamStart, streamEnd)

    val iv = encryptedPayload.copyOfRange(0, 16)
    val ciphertext = encryptedPayload.copyOfRange(16, encryptedPayload.size)
    val objKey = EncryptedPdfStatementGenerator.deriveObjectKeyAesV2(derivedKey, objNum = 9, genNum = 0)
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(objKey, "AES"), IvParameterSpec(iv))
    val decryptedText = String(cipher.doFinal(ciphertext), Charsets.ISO_8859_1)

    assertTrue(decryptedText.contains("OISTARS XR - MONTHLY ENCRYPTED STATEMENT"))
    assertTrue(decryptedText.contains("Confidential Vendor Payout"))
    assertTrue(decryptedText.contains("AEGIS Checksum: SHA-256"))
  }

  @Test
  fun `profile settings displays statement export card and validates encryption password dialog`() {
    val tx = BankTransaction(
      id = "tx_ui_1",
      title = "Monthly Treasury Sweep",
      referenceCode = "DEP-2044",
      txType = TransactionType.DEPOSIT.name,
      amountCents = 88_000L,
      currency = CurrencyCode.USD.name,
      status = TransactionStatus.COMPLETED.name,
      createdAt = Timestamp(Date()),
    )
    val authCalled = AtomicBoolean(false)

    composeRule.setContent {
      OistarsXrTheme {
        ProfileSettingsScreen(
          firebaseUser = null,
          profile = null,
          isSpatialUiEnabled = false,
          isContent3dEnabled = true,
          transactions = listOf(tx),
          blocks = emptyList(),
          onAuthorizeStatementExport = {
            authCalled.set(true)
          },
          onSaveProfile = { _, _, _, _, _, _, _, _, _, _ -> },
          onSignOut = {},
        )
      }
    }

    composeRule.onNodeWithTag("profile_settings_list")
      .performScrollToNode(hasTestTag("monthly_statements_card"))
    composeRule.onNodeWithTag("monthly_statements_card").assertIsDisplayed()
    composeRule.onNodeWithTag("profile_settings_list")
      .performScrollToNode(hasTestTag("download_statement_button"))
    composeRule.onNodeWithTag("download_statement_button").assertIsDisplayed()
    composeRule.onNodeWithTag("download_statement_button").performClick()

    composeRule.onNodeWithTag("statement_password_input").assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_statement_export_button").assertIsDisplayed()

    // Short password should trigger length validation
    composeRule.onNodeWithTag("statement_password_input").performTextInput("123")
    composeRule.onNodeWithTag("confirm_statement_export_button").performClick()
    composeRule.onNodeWithText("Password must be at least 6 characters.").assertIsDisplayed()
    assertFalse(authCalled.get())

    // Mismatched passwords should trigger mismatch validation
    composeRule.onNodeWithTag("statement_password_input").performTextInput("4567")
    composeRule.onNodeWithTag("statement_password_confirm_input").performTextInput("mismatch")
    composeRule.onNodeWithTag("confirm_statement_export_button").performClick()
    composeRule.onNodeWithText("Passwords do not match.").assertIsDisplayed()
    assertFalse(authCalled.get())

    // Matching valid password should invoke biometric export authorization
    composeRule.onNodeWithTag("statement_password_confirm_input")
      .performTextReplacement("1234567")
    composeRule.onNodeWithTag("confirm_statement_export_button").performClick()
    assertTrue(authCalled.get())
  }

  private fun hexToBytes(hex: String): ByteArray =
    ByteArray(hex.length / 2) { i ->
      hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}
