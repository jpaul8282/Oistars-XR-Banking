package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IbanVaultStore
import com.example.data.local.KeystoreCryptoManager
import com.example.data.local.SecretKeyProvider
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.VerificationStatus
import com.example.ui.screens.PayoutDestinationDialog
import com.example.ui.screens.PayoutDestinationsScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class IbanPayoutDestinationTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val context: Context
    get() = ApplicationProvider.getApplicationContext()

  @Test
  fun `iban validator verifies NL43INGB0006372146 and INGBLA2XXX and builds firestore safe masked hint`() {
    assertTrue(IbanValidator.isValidIban("NL43INGB0006372146"))
    assertTrue(IbanValidator.isValidIban("nl43 ingb 0006 3721 46"))
    assertFalse(IbanValidator.isValidIban("NL44INGB0006372146"))
    assertFalse(IbanValidator.isValidIban("NL43"))

    assertTrue(IbanValidator.isValidBic("INGBLA2XXX"))
    assertFalse(IbanValidator.isValidBic("1234"))

    assertEquals("NL43 INGB 0006 3721 46", IbanValidator.formatIban("NL43INGB0006372146"))
    assertEquals("NL43 •••• •••• 2146", IbanValidator.maskIban("NL43INGB0006372146"))

    val hint = IbanValidator.buildMaskedRoutingHint("NL43INGB0006372146", "INGBLA2XXX")
    assertEquals("NL43••2146 · BIC INGBLA2XXX", hint)
    assertTrue(hint.length <= 32)
    assertFalse(SensitiveInputValidator.containsDisallowedSensitiveData(hint))
  }

  @Test
  fun `iban vault store encrypts IBAN details at rest and clears cleanly`() {
    val testKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    val crypto = KeystoreCryptoManager(
      secretKeyProvider = object : SecretKeyProvider {
        override fun getOrCreateSecretKey(): SecretKey = testKey
      },
    )

    val uid = "uid_iban_vault_test"
    val destId = "ing_bank_nv_2146"
    val details = IbanDetails(
      accountHolderName = "Jürgen Paul Westerveld",
      iban = "NL43INGB0006372146",
      bic = "INGBLA2XXX",
    )

    IbanVaultStore.saveIbanDetails(context, uid, destId, details, crypto)

    // Raw SharedPreferences must never contain plaintext IBAN
    val prefs = context.getSharedPreferences("oistars_iban_vault", Context.MODE_PRIVATE)
    assertTrue(prefs.all.values.none { it.toString().contains("NL43INGB0006372146") })

    val loaded = IbanVaultStore.getIbanDetails(context, uid, destId, crypto)
    assertNotNull(loaded)
    assertEquals("Jürgen Paul Westerveld", loaded?.accountHolderName)
    assertEquals("NL43INGB0006372146", loaded?.iban)
    assertEquals("INGBLA2XXX", loaded?.bic)

    IbanVaultStore.clearForUser(context, uid)
    assertNull(IbanVaultStore.getIbanDetails(context, uid, destId, crypto))
  }

  @Test
  fun `payout destination dialog validates and submits IBAN BIC and legal holder`() {
    var capturedLabel: String? = null
    var capturedInstitution: String? = null
    var capturedRail: PayoutRailType? = null
    var capturedLast4: String? = null
    var capturedHint: String? = null
    var capturedCurrency: CurrencyCode? = null
    var capturedPrimary = false
    var capturedIban: String? = null
    var capturedBic: String? = null
    var capturedHolder: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationDialog(
          existing = null,
          defaultCurrency = CurrencyCode.EUR,
          initialRail = PayoutRailType.SEPA,
          onDismiss = {},
          onConfirmCreateWithIban = { label, inst, rail, last4, hint, curr, primary, _, _, iban, bic, holder ->
            capturedLabel = label
            capturedInstitution = inst
            capturedRail = rail
            capturedLast4 = last4
            capturedHint = hint
            capturedCurrency = curr
            capturedPrimary = primary
            capturedIban = iban
            capturedBic = bic
            capturedHolder = holder
          },
        )
      }
    }

    // Enter invalid IBAN first -> blocked inline
    composeRule.onNodeWithTag("destination_iban_input")
      .performScrollTo()
      .performTextReplacement("NL44INGB0006372146")
    composeRule.onNodeWithTag("confirm_destination_button").performClick()
    composeRule.onNodeWithText("Enter a valid IBAN (ISO 13616 Mod-97 check failed).")
      .performScrollTo()
      .assertIsDisplayed()
    assertNull(capturedIban)

    // Enter valid holder, IBAN, and BIC
    composeRule.onNodeWithTag("destination_holder_input")
      .performScrollTo()
      .performTextReplacement("Jürgen Paul Westerveld")
    composeRule.onNodeWithTag("destination_iban_input")
      .performScrollTo()
      .performTextReplacement("NL43INGB0006372146")
    composeRule.onNodeWithTag("destination_bic_input")
      .performScrollTo()
      .performTextReplacement("INGBLA2XXX")

    composeRule.onNodeWithTag("confirm_destination_button").performClick()

    assertEquals("Jürgen Paul Westerveld · ING IBAN", capturedLabel)
    assertEquals("ING Bank, Netherlands", capturedInstitution)
    assertEquals(PayoutRailType.SEPA, capturedRail)
    assertEquals("2146", capturedLast4)
    assertEquals("NL43••2146 · BIC INGBLA2XXX", capturedHint)
    assertEquals(CurrencyCode.EUR, capturedCurrency)
    assertTrue(capturedPrimary)
    assertEquals("NL43INGB0006372146", capturedIban)
    assertEquals("INGBLA2XXX", capturedBic)
    assertEquals("Jürgen Paul Westerveld", capturedHolder)
  }

  @Test
  fun `payout destinations screen masks primary IBAN by default and reveals formatted IBAN on toggle`() {
    val primaryDest = PayoutDestination(
      id = "ing_bank_nv_2146",
      label = "Jürgen Paul Westerveld · ING IBAN",
      institutionName = "ING Bank, Netherlands",
      railType = PayoutRailType.SEPA.name,
      accountLast4 = "2146",
      routingHint = "NL43••2146 · BIC INGBLA2XXX",
      currency = CurrencyCode.EUR.name,
      primaryDefault = true,
      verificationStatus = VerificationStatus.VERIFIED.name,
    )
    val ibanMap = mapOf(
      "ing_bank_nv_2146" to IbanDetails(
        accountHolderName = "Jürgen Paul Westerveld",
        iban = "NL43INGB0006372146",
        bic = "INGBLA2XXX",
      ),
    )

    composeRule.setContent {
      OistarsXrTheme {
        PayoutDestinationsScreen(
          destinationsState = UiState.Success(listOf(primaryDest)),
          ibanDetailsByDestId = ibanMap,
          onAddDestination = {},
          onEditDestination = {},
          onSetPrimary = {},
          onDeleteDestination = {},
          onInitiatePayout = {},
        )
      }
    }

    composeRule.onNodeWithTag("primary_iban_summary_card").assertIsDisplayed()
    composeRule.onNodeWithText("IBAN: NL43 •••• •••• 2146").assertIsDisplayed()
    composeRule.onNodeWithText("Holder: Jürgen Paul Westerveld · BIC INGBLA2XXX").assertIsDisplayed()

    composeRule.onNodeWithTag("toggle_primary_iban_visibility").performClick()
    composeRule.onNodeWithText("IBAN: NL43 INGB 0006 3721 46").assertIsDisplayed()
  }
}
