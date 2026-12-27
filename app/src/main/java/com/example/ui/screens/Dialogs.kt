package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.data.local.ReceiptStorageManager
import com.example.data.model.AccentColorKey
import kotlinx.coroutines.launch
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanDetails
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.export.VatCategory
import com.example.data.export.VatClassifier
import com.example.data.model.formatCents
import com.example.data.network.FxRatesSnapshot
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun BlockEditorDialog(
  existingBlock: BankingBlock?,
  nextOrderIndex: Long,
  defaultCurrency: CurrencyCode,
  onDismiss: () -> Unit,
  onConfirmCreate: (
    name: String,
    type: BlockType,
    balanceCents: Long,
    limitCents: Long,
    currency: CurrencyCode,
    accent: AccentColorKey,
    depthDp: Long,
  ) -> Unit,
  onConfirmEdit: (
    blockId: String,
    name: String,
    type: BlockType,
    limitCents: Long,
    currency: CurrencyCode,
    accent: AccentColorKey,
    depthDp: Long,
    status: BlockStatus,
  ) -> Unit,
  onConfirmCreateWithCap: ((
    name: String,
    type: BlockType,
    balanceCents: Long,
    limitCents: Long,
    currency: CurrencyCode,
    accent: AccentColorKey,
    depthDp: Long,
    monthlyCapCents: Long?,
    alertThresholdPercent: Long,
  ) -> Unit)? = null,
  onConfirmEditWithCap: ((
    blockId: String,
    name: String,
    type: BlockType,
    limitCents: Long,
    currency: CurrencyCode,
    accent: AccentColorKey,
    depthDp: Long,
    status: BlockStatus,
    monthlyCapCents: Long?,
    alertThresholdPercent: Long,
  ) -> Unit)? = null,
) {
  var name by remember(existingBlock) { mutableStateOf(existingBlock?.blockName ?: "") }
  var selectedType by remember(existingBlock) {
    mutableStateOf(existingBlock?.blockTypeEnum ?: BlockType.OPERATING)
  }
  var balanceInput by remember(existingBlock) {
    mutableStateOf(
      if (existingBlock != null) (existingBlock.balanceCents / 100.0).toString() else "5000.00",
    )
  }
  var limitInput by remember(existingBlock) {
    mutableStateOf(
      if (existingBlock != null) (existingBlock.allocatedLimitCents / 100.0).toString() else "25000.00",
    )
  }
  var monthlyCapInput by remember(existingBlock) {
    mutableStateOf(
      existingBlock?.monthlySpendingCapCents?.takeIf { it > 0L }?.let { (it / 100.0).toString() }.orEmpty(),
    )
  }
  var alertThreshold by remember(existingBlock) {
    mutableStateOf(existingBlock?.alertThresholdPercent?.coerceIn(50L, 100L) ?: 80L)
  }
  var currency by remember(existingBlock) {
    mutableStateOf(existingBlock?.currencyEnum ?: defaultCurrency)
  }
  var accent by remember(existingBlock) {
    mutableStateOf(existingBlock?.accentEnum ?: AccentColorKey.CYAN)
  }
  var depthSlider by remember(existingBlock) {
    mutableFloatStateOf((existingBlock?.spatialDepthDp ?: (40L + nextOrderIndex * 35L)).toFloat().coerceIn(0f, 300f))
  }
  var status by remember(existingBlock) {
    mutableStateOf(existingBlock?.statusEnum ?: BlockStatus.ACTIVE)
  }
  var validationError by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = if (existingBlock == null) "Create XR Banking Block" else "Edit Banking Block",
        style = MaterialTheme.typography.headlineSmall,
      )
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it.take(60); validationError = null },
          label = { Text("Block Name") },
          placeholder = { Text("e.g., Operating Treasury") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("block_name_input"),
        )

        Text("Block Role", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          BlockType.entries.forEach { type ->
            FilterChip(
              selected = selectedType == type,
              onClick = { selectedType = type },
              label = { Text(type.label) },
            )
          }
        }

        if (existingBlock == null) {
          OutlinedTextField(
            value = balanceInput,
            onValueChange = { balanceInput = it; validationError = null },
            label = { Text("Initial Funding (${currency.symbol})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("block_balance_input"),
          )
        }

        OutlinedTextField(
          value = limitInput,
          onValueChange = { limitInput = it; validationError = null },
          label = { Text("Allocated Capacity (${currency.symbol})") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("block_limit_input"),
        )

        OutlinedTextField(
          value = monthlyCapInput,
          onValueChange = { monthlyCapInput = it; validationError = null },
          label = { Text("Monthly Spending Cap (${currency.symbol}, optional)") },
          placeholder = { Text("Leave blank for no cap") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("block_monthly_cap_input"),
        )

        Text("Alert Threshold", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(70L, 80L, 90L).forEach { pct ->
            FilterChip(
              selected = alertThreshold == pct,
              onClick = { alertThreshold = pct },
              label = { Text("$pct%") },
              modifier = Modifier.testTag("block_alert_threshold_$pct"),
            )
          }
        }

        Text("Currency", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CurrencyCode.entries.forEach { code ->
            FilterChip(
              selected = currency == code,
              onClick = { currency = code },
              label = { Text(code.name) },
            )
          }
        }

        Text("Spatial Block Accent", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          AccentColorKey.entries.forEach { key ->
            val selected = accent == key
            Surface(
              shape = CircleShape,
              border = if (selected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.onSurface) else null,
              modifier = Modifier
                .size(48.dp)
                .clickable { accent = key },
            ) {
              Box(
                modifier = Modifier
                  .padding(6.dp)
                  .clip(CircleShape)
                  .background(key.color),
              )
            }
          }
        }

        Text(
          text = "OpenXR Z-Depth Offset: ${depthSlider.roundToLong()} dp",
          style = MaterialTheme.typography.labelLarge,
        )
        Slider(
          value = depthSlider,
          onValueChange = { depthSlider = it },
          valueRange = 0f..300f,
        )

        if (existingBlock != null) {
          Text("Block State", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockStatus.entries.forEach { s ->
              FilterChip(
                selected = status == s,
                onClick = { status = s },
                label = { Text(s.label) },
              )
            }
          }
        }

        if (validationError != null) {
          Text(
            text = validationError.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanName = name.trim()
          val balDollars = balanceInput.toDoubleOrNull()
          val limDollars = limitInput.toDoubleOrNull()
          if (cleanName.isEmpty()) {
            validationError = "Please enter a block name."
            return@Button
          }
          if (existingBlock == null && (balDollars == null || balDollars < 0.0)) {
            validationError = "Enter a valid non-negative initial balance."
            return@Button
          }
          if (limDollars == null || limDollars < 0.0) {
            validationError = "Enter a valid capacity limit."
            return@Button
          }
          val balCents = ((balDollars ?: 0.0) * 100.0).roundToLong().coerceAtLeast(0L)
          val limCents = (limDollars * 100.0).roundToLong().coerceAtLeast(balCents)
          val capTrimmed = monthlyCapInput.trim()
          val capCents = if (capTrimmed.isEmpty()) {
            null
          } else {
            val parsedCap = capTrimmed.toDoubleOrNull()
            if (parsedCap == null || parsedCap <= 0.0) {
              validationError = "Monthly spending cap must be positive or left blank."
              return@Button
            }
            (parsedCap * 100.0).roundToLong().coerceAtLeast(1L)
          }
          if (existingBlock == null) {
            if (onConfirmCreateWithCap != null) {
              onConfirmCreateWithCap(
                cleanName,
                selectedType,
                balCents,
                limCents,
                currency,
                accent,
                depthSlider.roundToLong(),
                capCents,
                alertThreshold,
              )
            } else {
              onConfirmCreate(
                cleanName,
                selectedType,
                balCents,
                limCents,
                currency,
                accent,
                depthSlider.roundToLong(),
              )
            }
          } else {
            if (onConfirmEditWithCap != null) {
              onConfirmEditWithCap(
                existingBlock.id,
                cleanName,
                selectedType,
                limCents,
                currency,
                accent,
                depthSlider.roundToLong(),
                status,
                capCents,
                alertThreshold,
              )
            } else {
              onConfirmEdit(
                existingBlock.id,
                cleanName,
                selectedType,
                limCents,
                currency,
                accent,
                depthSlider.roundToLong(),
                status,
              )
            }
          }
          onDismiss()
        },
        modifier = Modifier.testTag("confirm_block_button"),
      ) {
        Text(if (existingBlock == null) "Create Block" else "Save Changes")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
fun PayoutDestinationDialog(
  existing: PayoutDestination?,
  defaultCurrency: CurrencyCode,
  initialRail: PayoutRailType = PayoutRailType.ACH,
  isBackendConfigured: Boolean = false,
  existingIban: IbanDetails? = null,
  onDismiss: () -> Unit,
  onConfirmCreate: (
    label: String,
    institution: String,
    rail: PayoutRailType,
    last4: String,
    routingHint: String?,
    currency: CurrencyCode,
    primaryDefault: Boolean,
    stripeExternalAccountId: String?,
    stripeBankToken: String?,
  ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onConfirmUpdate: (
    id: String,
    label: String,
    institution: String,
    rail: PayoutRailType,
    last4: String,
    routingHint: String?,
    currency: CurrencyCode,
    stripeExternalAccountId: String?,
  ) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onConfirmCreateWithIban: ((
    label: String,
    institution: String,
    rail: PayoutRailType,
    last4: String,
    routingHint: String?,
    currency: CurrencyCode,
    primaryDefault: Boolean,
    stripeExternalAccountId: String?,
    stripeBankToken: String?,
    iban: String?,
    bic: String?,
    accountHolderName: String?,
  ) -> Unit)? = null,
  onConfirmUpdateWithIban: ((
    id: String,
    label: String,
    institution: String,
    rail: PayoutRailType,
    last4: String,
    routingHint: String?,
    currency: CurrencyCode,
    stripeExternalAccountId: String?,
    iban: String?,
    bic: String?,
    accountHolderName: String?,
  ) -> Unit)? = null,
) {
  var label by remember(existing, initialRail) {
    mutableStateOf(
      existing?.label
        ?: when (initialRail) {
          PayoutRailType.STRIPE -> "Stripe Connect Treasury"
          PayoutRailType.SEPA -> "Jürgen Paul Westerveld · ING IBAN"
          else -> ""
        },
    )
  }
  var institution by remember(existing, initialRail) {
    mutableStateOf(
      existing?.institutionName
        ?: when (initialRail) {
          PayoutRailType.STRIPE -> "Stripe Express Treasury"
          PayoutRailType.SEPA -> "ING Bank, Netherlands"
          else -> ""
        },
    )
  }
  var rail by remember(existing, initialRail) {
    mutableStateOf(existing?.railEnum ?: initialRail)
  }
  var last4 by remember(existing) { mutableStateOf(existing?.accountLast4 ?: "") }
  var routingHint by remember(existing) { mutableStateOf(existing?.routingHint ?: "") }
  var stripeAccountOrToken by remember(existing) {
    mutableStateOf(existing?.stripeExternalAccountId ?: "")
  }
  var accountHolderName by remember(existing, existingIban) {
    mutableStateOf(existingIban?.accountHolderName ?: "")
  }
  var ibanInput by remember(existing, existingIban) {
    mutableStateOf(existingIban?.iban?.let(IbanValidator::formatIban) ?: "")
  }
  var bicInput by remember(existing, existingIban) {
    mutableStateOf(existingIban?.bic ?: "")
  }
  var currency by remember(existing, initialRail) {
    mutableStateOf(
      existing?.currencyEnum
        ?: if (initialRail == PayoutRailType.SEPA) CurrencyCode.EUR else defaultCurrency,
    )
  }
  var primaryDefault by remember(existing, initialRail) {
    mutableStateOf(existing?.primaryDefault ?: (initialRail == PayoutRailType.SEPA))
  }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = when {
          existing != null -> "Edit Payout Destination"
          rail == PayoutRailType.STRIPE -> "Link Stripe Payout Destination"
          rail == PayoutRailType.SEPA -> "Link IBAN Payout Destination"
          else -> "Add Payout Destination"
        },
        style = MaterialTheme.typography.headlineSmall,
      )
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedTextField(
          value = label,
          onValueChange = { label = it.take(60); errorText = null },
          label = { Text("Destination Label") },
          placeholder = {
            Text(
              when (rail) {
                PayoutRailType.STRIPE -> "e.g., Stripe Connect Treasury"
                PayoutRailType.SEPA -> "e.g., Jürgen Paul Westerveld · ING IBAN"
                else -> "e.g., Chase Operating Checking"
              },
            )
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("destination_label_input"),
        )
        OutlinedTextField(
          value = institution,
          onValueChange = { institution = it.take(60); errorText = null },
          label = { Text("Bank or Settlement Institution") },
          placeholder = {
            Text(
              when (rail) {
                PayoutRailType.STRIPE -> "e.g., Stripe Express Treasury"
                PayoutRailType.SEPA -> "e.g., ING Bank, Netherlands"
                else -> "e.g., JPMorgan Chase"
              },
            )
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("destination_institution_input"),
        )

        Text("Settlement Rail", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PayoutRailType.entries.forEach { item ->
            FilterChip(
              selected = rail == item,
              onClick = {
                rail = item
                errorText = null
                if (item == PayoutRailType.STRIPE && institution.isBlank()) {
                  institution = "Stripe Express Treasury"
                } else if (item == PayoutRailType.SEPA) {
                  currency = CurrencyCode.EUR
                  if (institution.isBlank()) institution = "ING Bank, Netherlands"
                }
              },
              label = { Text(item.label) },
              modifier = Modifier.testTag("rail_chip_${item.name.lowercase()}"),
            )
          }
        }

        if (rail == PayoutRailType.SEPA) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = "IBAN & BIC are validated via ISO 13616 Mod-97 and encrypted on-device with AES-256-GCM. Only masked last-4 and BIC sync to cloud.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
              )
              if (existing == null) {
                FilterChip(
                  selected = IbanValidator.normalizeIban(ibanInput) == "NL43INGB0006372146",
                  onClick = {
                    accountHolderName = "Jürgen Paul Westerveld"
                    label = "Jürgen Paul Westerveld · ING IBAN"
                    institution = "ING Bank, Netherlands"
                    ibanInput = "NL43 INGB 0006 3721 46"
                    bicInput = "INGBLA2XXX"
                    last4 = "2146"
                    routingHint = IbanValidator.buildMaskedRoutingHint("NL43INGB0006372146", "INGBLA2XXX")
                    currency = CurrencyCode.EUR
                    primaryDefault = true
                    errorText = null
                  },
                  label = { Text("Fill ING NL · Jürgen Paul Westerveld") },
                  modifier = Modifier.testTag("prefill_ing_iban_chip"),
                )
              }
            }
          }

          OutlinedTextField(
            value = accountHolderName,
            onValueChange = { accountHolderName = it.take(80); errorText = null },
            label = { Text("Legal Account Holder") },
            placeholder = { Text("Jürgen Paul Westerveld") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("destination_holder_input"),
          )

          OutlinedTextField(
            value = ibanInput,
            onValueChange = { raw ->
              val filtered = raw.filter { it.isLetterOrDigit() || it == ' ' }.uppercase().take(42)
              ibanInput = filtered
              val normalized = IbanValidator.normalizeIban(filtered)
              if (normalized.length >= 4) {
                last4 = normalized.takeLast(4)
                routingHint = IbanValidator.buildMaskedRoutingHint(normalized, bicInput)
              }
              errorText = null
            },
            label = { Text("IBAN") },
            placeholder = { Text("NL43 INGB 0006 3721 46") },
            supportingText = {
              val normalized = IbanValidator.normalizeIban(ibanInput)
              val statusHint = when {
                normalized.isEmpty() -> "Enter full IBAN (e.g., NL43INGB0006372146)"
                IbanValidator.isValidIban(normalized) -> "Valid ISO 13616 IBAN · Masked: ${IbanValidator.maskIban(normalized)}"
                else -> "Checking ISO 13616 Mod-97 checksum..."
              }
              Text(statusHint)
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("destination_iban_input"),
          )

          OutlinedTextField(
            value = bicInput,
            onValueChange = { raw ->
              val clean = raw.filter { it.isLetterOrDigit() }.uppercase().take(11)
              bicInput = clean
              val normalizedIban = IbanValidator.normalizeIban(ibanInput)
              if (normalizedIban.length >= 4) {
                routingHint = IbanValidator.buildMaskedRoutingHint(normalizedIban, clean)
              }
              errorText = null
            },
            label = { Text("BIC / SWIFT") },
            placeholder = { Text("INGBLA2XXX") },
            supportingText = { Text("8–11 character bank identifier code") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("destination_bic_input"),
          )
        }

        if (rail == PayoutRailType.STRIPE) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (isBackendConfigured) {
                "Live Stripe Billing Gateway connected. Enter a Stripe external account (ba_*/card_*/acct_*) or bank token (btok_*) to route payouts directly via Stripe."
              } else {
                "Enter a tokenized Stripe external account (ba_*/card_*/acct_*) + last 4 digits. Set STRIPE_BACKED_URL or OISTARS_BACKEND_URL & Stripe keys in Secrets to route live transfers."
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(10.dp),
            )
          }
          OutlinedTextField(
            value = stripeAccountOrToken,
            onValueChange = { stripeAccountOrToken = it.trim().take(64); errorText = null },
            label = { Text("Stripe Account ID or Bank Token") },
            placeholder = { Text("ba_... or btok_...") },
            supportingText = { Text("Accepts ba_*, card_*, acct_*, or btok_* tokens (never secret keys)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("destination_stripe_id_input"),
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = last4,
            onValueChange = { raw ->
              val alphanumeric = raw.filter { ch -> ch.isLetterOrDigit() }.uppercase()
              last4 = if (alphanumeric.length > 4) alphanumeric.takeLast(4) else alphanumeric
              errorText = null
            },
            label = { Text("Last 4") },
            placeholder = { Text("2146") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("destination_last4_input"),
          )
          OutlinedTextField(
            value = routingHint,
            onValueChange = { routingHint = it.take(32) },
            label = { Text("Routing Hint") },
            placeholder = {
              Text(if (rail == PayoutRailType.STRIPE) "Stripe Connect" else "NL43••2146 · BIC INGBLA2XXX")
            },
            singleLine = true,
            modifier = Modifier.weight(1.4f).testTag("destination_routing_input"),
          )
        }

        Text("Currency", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CurrencyCode.entries.forEach { code ->
            FilterChip(
              selected = currency == code,
              onClick = { currency = code },
              label = { Text(code.name) },
            )
          }
        }

        if (existing == null) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { primaryDefault = !primaryDefault },
          ) {
            Checkbox(
              checked = primaryDefault,
              onCheckedChange = { primaryDefault = it },
            )
            Text("Set as primary default payout rail", style = MaterialTheme.typography.bodyMedium)
          }
        }

        if (errorText != null) {
          Text(
            text = errorText.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (label.trim().length < 2) {
            errorText = "Label must be at least 2 characters."
            return@Button
          }
          if (institution.trim().length < 2) {
            errorText = "Institution name must be at least 2 characters."
            return@Button
          }
          val trimmedStripeInput = stripeAccountOrToken.trim()
          val isTokenInput = rail == PayoutRailType.STRIPE &&
            SensitiveInputValidator.isValidStripeBankToken(trimmedStripeInput)
          val isExternalIdInput = rail == PayoutRailType.STRIPE &&
            SensitiveInputValidator.isValidStripeExternalAccountId(trimmedStripeInput)

          if (rail == PayoutRailType.STRIPE) {
            if (trimmedStripeInput.isEmpty()) {
              errorText = "Enter a Stripe ID (ba_*, card_*, acct_*) or bank token (btok_*)."
              return@Button
            }
            if (SensitiveInputValidator.containsDisallowedSensitiveData(trimmedStripeInput)) {
              errorText = "Never enter Stripe secret keys (sk_*/rk_*), raw cards, or raw IBANs."
              return@Button
            }
            if (!isTokenInput && !isExternalIdInput) {
              errorText = "Stripe ID must start with ba_, card_, acct_, btok_, or tok_."
              return@Button
            }
            if (isTokenInput && existing != null) {
              errorText = "Bank tokens (btok_*) can only be attached when creating a new Stripe destination."
              return@Button
            }
            if (isTokenInput && !isBackendConfigured) {
              errorText = "Configure STRIPE_BACKED_URL or OISTARS_BACKEND_URL to attach a btok_* token via Stripe."
              return@Button
            }
          }

          val normalizedIban = if (rail == PayoutRailType.SEPA) {
            IbanValidator.normalizeIban(ibanInput).takeIf { it.isNotEmpty() }
          } else {
            null
          }
          val normalizedBic = if (rail == PayoutRailType.SEPA) {
            IbanValidator.normalizeBic(bicInput).takeIf { it.isNotEmpty() }
          } else {
            null
          }
          val normalizedHolder = if (rail == PayoutRailType.SEPA) {
            accountHolderName.trim().take(80).takeIf { it.isNotEmpty() }
          } else {
            null
          }

          if (rail == PayoutRailType.SEPA && (normalizedIban != null || normalizedBic != null)) {
            if (normalizedIban == null || !IbanValidator.isValidIban(normalizedIban)) {
              errorText = "Enter a valid IBAN (ISO 13616 Mod-97 check failed)."
              return@Button
            }
            if (normalizedBic != null && !IbanValidator.isValidBic(normalizedBic)) {
              errorText = "BIC/SWIFT must be 8 to 11 alphanumeric characters."
              return@Button
            }
          }

          val derivedLast4 = normalizedIban?.takeLast(4) ?: last4.trim()
          val derivedHint = if (normalizedIban != null) {
            IbanValidator.buildMaskedRoutingHint(normalizedIban, normalizedBic)
          } else {
            routingHint.trim().takeIf { it.isNotEmpty() }
          }

          if (!isTokenInput && derivedLast4.length != 4) {
            errorText = "Account last 4 must be exactly 4 characters."
            return@Button
          }
          if (SensitiveInputValidator.containsDisallowedSensitiveData(label) ||
            SensitiveInputValidator.containsDisallowedSensitiveData(institution) ||
            SensitiveInputValidator.containsDisallowedSensitiveData(derivedHint)
          ) {
            errorText = "Enter only last 4 digits and a masked hint—never full card, IBAN, or secret keys."
            return@Button
          }

          val finalExtId = if (rail == PayoutRailType.STRIPE && isExternalIdInput) trimmedStripeInput else null
          val finalToken = if (rail == PayoutRailType.STRIPE && isTokenInput) trimmedStripeInput else null
          val resolvedLast4 = derivedLast4.ifBlank { "0000" }

          if (existing == null) {
            if (onConfirmCreateWithIban != null) {
              onConfirmCreateWithIban(
                label.trim(),
                institution.trim(),
                rail,
                resolvedLast4,
                derivedHint,
                currency,
                primaryDefault,
                finalExtId,
                finalToken,
                normalizedIban,
                normalizedBic,
                normalizedHolder,
              )
            } else {
              onConfirmCreate(
                label.trim(),
                institution.trim(),
                rail,
                resolvedLast4,
                derivedHint,
                currency,
                primaryDefault,
                finalExtId,
                finalToken,
              )
            }
          } else {
            if (onConfirmUpdateWithIban != null) {
              onConfirmUpdateWithIban(
                existing.id,
                label.trim(),
                institution.trim(),
                rail,
                resolvedLast4,
                derivedHint,
                currency,
                finalExtId,
                normalizedIban,
                normalizedBic,
                normalizedHolder,
              )
            } else {
              onConfirmUpdate(
                existing.id,
                label.trim(),
                institution.trim(),
                rail,
                resolvedLast4,
                derivedHint,
                currency,
                finalExtId,
              )
            }
          }
          onDismiss()
        },
        modifier = Modifier.testTag("confirm_destination_button"),
      ) {
        Text(if (existing == null) "Save Destination" else "Update")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
fun ExecuteTransactionDialog(
  initialType: TransactionType,
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  defaultCurrency: CurrencyCode,
  onDismiss: () -> Unit,
  onExecute: (
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock?,
    destination: PayoutDestination?,
    category: String,
    note: String?,
    status: TransactionStatus,
  ) -> Unit,
  fxRatesSnapshot: FxRatesSnapshot? = null,
  onExecuteWithFx: ((
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock?,
    destination: PayoutDestination?,
    category: String,
    note: String?,
    status: TransactionStatus,
    targetAmountCents: Long?,
  ) -> Unit)? = null,
) {
  var txType by remember { mutableStateOf(initialType) }
  var title by remember { mutableStateOf("") }
  var amountText by remember { mutableStateOf("") }
  var category by remember { mutableStateOf(initialType.label) }
  var note by remember { mutableStateOf("") }
  var selectedSource by remember { mutableStateOf(blocks.firstOrNull()) }
  var selectedTarget by remember { mutableStateOf(blocks.getOrNull(1)) }
  var selectedDestination by remember {
    mutableStateOf(destinations.firstOrNull { it.primaryDefault } ?: destinations.firstOrNull())
  }
  var scheduleAsPending by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("New Financial Movement", style = MaterialTheme.typography.headlineSmall) },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          TransactionType.entries.forEach { t ->
            FilterChip(
              selected = txType == t,
              onClick = {
                txType = t
                category = t.label
                errorMessage = null
              },
              label = { Text(t.label) },
            )
          }
        }

        OutlinedTextField(
          value = title,
          onValueChange = { title = it.take(80); errorMessage = null },
          label = { Text("Title / Description") },
          placeholder = { Text("e.g., Vendor Settlement Batch") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("tx_title_input"),
        )

        OutlinedTextField(
          value = amountText,
          onValueChange = { amountText = it; errorMessage = null },
          label = { Text("Amount (${(selectedSource?.currencyEnum ?: defaultCurrency).symbol})") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("tx_amount_input"),
        )

        if (blocks.isNotEmpty()) {
          Text(
            text = if (txType == TransactionType.DEPOSIT) "Target Banking Block" else "Source Banking Block",
            style = MaterialTheme.typography.labelLarge,
          )
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            blocks.forEach { block ->
              FilterChip(
                selected = selectedSource?.id == block.id,
                onClick = { selectedSource = block },
                label = {
                  Text("${block.blockName} (${formatCents(block.balanceCents, block.currencyEnum)})")
                },
              )
            }
          }
        }

        if (txType == TransactionType.BLOCK_TRANSFER && blocks.size >= 2) {
          Text("Destination Banking Block", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            blocks.filter { it.id != selectedSource?.id }.forEach { block ->
              FilterChip(
                selected = selectedTarget?.id == block.id,
                onClick = { selectedTarget = block },
                label = { Text("${block.blockName} (${block.currencyEnum.name})") },
              )
            }
          }
          val srcBlk = selectedSource
          val dstBlk = selectedTarget
          if (srcBlk != null && dstBlk != null && srcBlk.currencyEnum != dstBlk.currencyEnum) {
            val amountCentsPreview = amountText.trim().replace(",", ".").toDoubleOrNull()
              ?.takeIf { it > 0.0 }?.let { (it * 100.0).roundToLong() }
            val cross = fxRatesSnapshot?.crossRate(srcBlk.currencyEnum.name, dstBlk.currencyEnum.name)
            val convertedPreview = if (amountCentsPreview != null && fxRatesSnapshot != null) {
              fxRatesSnapshot.convertBetweenCents(amountCentsPreview, srcBlk.currencyEnum.name, dstBlk.currencyEnum.name)
            } else {
              null
            }
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              border = BorderStroke(
                width = 1.dp,
                color = if (cross != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("tx_fx_conversion_preview"),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                if (cross != null && fxRatesSnapshot != null) {
                  Text(
                    text = "Cross-Currency FX · 1 ${srcBlk.currencyEnum.name} = ${"%.4f".format(Locale.US, cross)} ${dstBlk.currencyEnum.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  if (convertedPreview != null) {
                    Text(
                      text = "Recipient receives: ${formatCents(convertedPreview, dstBlk.currencyEnum)}",
                      style = MaterialTheme.typography.bodyMedium,
                    )
                  }
                } else {
                  Text(
                    text = "Live FX rate unavailable for ${srcBlk.currencyEnum.name}/${dstBlk.currencyEnum.name}. Refresh FX rates in the cockpit first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }

        if ((txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) &&
          destinations.isNotEmpty()
        ) {
          Text("Payout Destination Rail", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            destinations.forEach { dest ->
              FilterChip(
                selected = selectedDestination?.id == dest.id,
                onClick = { selectedDestination = dest },
                label = { Text("${dest.label} ••${dest.accountLast4}") },
              )
            }
          }
        }

        OutlinedTextField(
          value = category,
          onValueChange = { category = it.take(40) },
          label = { Text("Category") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
          value = note,
          onValueChange = { note = it.take(200) },
          label = { Text("Memo Note (Optional)") },
          maxLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )

        if (txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { scheduleAsPending = !scheduleAsPending },
          ) {
            Checkbox(
              checked = scheduleAsPending,
              onCheckedChange = { scheduleAsPending = it },
            )
            Text("Stage as Pending Authorization", style = MaterialTheme.typography.bodyMedium)
          }
        }

        if (errorMessage != null) {
          Text(
            text = errorMessage.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanTitle = title.trim()
          val amountDouble = amountText.toDoubleOrNull()
          if (cleanTitle.isEmpty()) {
            errorMessage = "Enter a transaction description."
            return@Button
          }
          if (amountDouble == null || amountDouble <= 0.0) {
            errorMessage = "Enter an amount greater than 0."
            return@Button
          }
          val cents = (amountDouble * 100.0).roundToLong()
          if (txType == TransactionType.BLOCK_TRANSFER && (selectedSource == null || selectedTarget == null || selectedSource?.id == selectedTarget?.id)) {
            errorMessage = "Select two distinct banking blocks to transfer between."
            return@Button
          }
          if ((txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) &&
            selectedSource != null && selectedSource!!.balanceCents < cents
          ) {
            errorMessage = "Insufficient balance in ${selectedSource!!.blockName}."
            return@Button
          }
          var computedTargetCents: Long? = null
          var enrichedNote: String? = note.trim().takeIf { it.isNotEmpty() }
          if (txType == TransactionType.BLOCK_TRANSFER) {
            val src = selectedSource
            val dst = selectedTarget
            if (src != null && dst != null && src.currencyEnum != dst.currencyEnum) {
              val converted = fxRatesSnapshot?.convertBetweenCents(
                amountCents = cents,
                fromCurrency = src.currencyEnum.name,
                toCurrency = dst.currencyEnum.name,
              )
              val cross = fxRatesSnapshot?.crossRate(src.currencyEnum.name, dst.currencyEnum.name)
              if (converted == null || converted <= 0L || cross == null) {
                errorMessage = "Live FX rate unavailable for ${src.currencyEnum.name}/${dst.currencyEnum.name}."
                return@Button
              }
              computedTargetCents = converted
              val fxMemo = "FX 1 ${src.currencyEnum.name}=${"%.4f".format(Locale.US, cross)} ${dst.currencyEnum.name} → ${formatCents(converted, dst.currencyEnum)}"
              enrichedNote = listOfNotNull(enrichedNote, fxMemo).joinToString(" • ").take(200)
            }
          }
          val finalStatus = if (scheduleAsPending) TransactionStatus.PENDING else TransactionStatus.COMPLETED
          val finalCat = category.trim().ifBlank { txType.label }
          if (onExecuteWithFx != null) {
            onExecuteWithFx(
              cleanTitle,
              txType,
              cents,
              selectedSource?.currencyEnum ?: defaultCurrency,
              selectedSource,
              if (txType == TransactionType.BLOCK_TRANSFER) selectedTarget else null,
              if (txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) selectedDestination else null,
              finalCat,
              enrichedNote,
              finalStatus,
              computedTargetCents,
            )
          } else {
            onExecute(
              cleanTitle,
              txType,
              cents,
              selectedSource?.currencyEnum ?: defaultCurrency,
              selectedSource,
              if (txType == TransactionType.BLOCK_TRANSFER) selectedTarget else null,
              if (txType == TransactionType.PAYOUT || txType == TransactionType.BILLING_SETTLEMENT) selectedDestination else null,
              finalCat,
              enrichedNote,
              finalStatus,
            )
          }
          onDismiss()
        },
        modifier = Modifier.testTag("confirm_tx_button"),
      ) {
        Text("Confirm")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
fun TransactionDetailDialog(
  tx: BankTransaction,
  onDismiss: () -> Unit,
  onSettle: () -> Unit,
  onCancelPending: () -> Unit,
  onSaveNote: (String) -> Unit,
  onDelete: () -> Unit,
  onReconcile: (() -> Unit)? = null,
  onSaveNoteAndVat: ((note: String, vatCategoryOverride: String?) -> Unit)? = null,
  userId: String = "local",
  onReceiptAttachmentChanged: ((attachmentId: String?, fileName: String?) -> Unit)? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var noteText by remember(tx) { mutableStateOf(tx.note.orEmpty()) }
  var selectedVatOverride by remember(tx) {
    mutableStateOf(VatCategory.fromRaw(tx.vatCategoryOverride))
  }
  var receiptVersion by remember(tx.id) { mutableIntStateOf(0) }
  var receiptStatusMessage by remember(tx.id) { mutableStateOf<String?>(null) }
  var showFullReceiptPreview by remember(tx.id) { mutableStateOf(false) }

  val receiptFile = remember(userId, tx.id, receiptVersion, tx.receiptAttachmentId) {
    ReceiptStorageManager.existingReceiptFile(context, userId, tx.id)
  }

  val receiptPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        ReceiptStorageManager.saveReceiptFromUri(context, userId, tx.id, uri)
          .onSuccess { savedFile ->
            receiptVersion += 1
            receiptStatusMessage = "Receipt saved (${ReceiptStorageManager.formatFileSize(savedFile.length())})"
            SpatialAudioFeedback.play(SpatialAudioCue.TX_CONFIRM)
            onReceiptAttachmentChanged?.invoke(tx.id, savedFile.name)
          }
          .onFailure { err ->
            receiptStatusMessage = err.localizedMessage ?: "Could not attach receipt photo"
            SpatialAudioFeedback.play(SpatialAudioCue.TX_BLOCK_OR_REJECT)
          }
      }
    }
  }

  val inferredVat = remember(tx, selectedVatOverride) {
    selectedVatOverride ?: VatClassifier.inferVatCategory(tx.copy(vatCategoryOverride = null))
  }

  if (showFullReceiptPreview && receiptFile != null) {
    AlertDialog(
      onDismissRequest = { showFullReceiptPreview = false },
      title = { Text(tx.receiptFileName ?: "Receipt Preview") },
      text = {
        AsyncImage(
          model = ImageRequest.Builder(context)
            .data(receiptFile)
            .crossfade(true)
            .build(),
          contentDescription = "Full receipt photo for ${tx.title}",
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 420.dp)
            .clip(RoundedCornerShape(12.dp)),
        )
      },
      confirmButton = {
        TextButton(
          onClick = { showFullReceiptPreview = false },
          modifier = Modifier.height(48.dp),
        ) {
          Text("Close")
        }
      },
    )
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(tx.title, style = MaterialTheme.typography.headlineSmall) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = formatCents(tx.amountCents, tx.currencyEnum),
          style = MaterialTheme.typography.displayLarge,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = "Ref ${tx.referenceCode} • ${tx.txTypeEnum.label} • ${tx.statusEnum.label}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        tx.sourceBlockName?.let {
          Text("Source Block: $it", style = MaterialTheme.typography.bodyMedium)
        }
        tx.destinationLabel?.let {
          Text("Destination: $it", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Category: ${tx.category}", style = MaterialTheme.typography.bodyMedium)

        if (!tx.reconciledIngTxId.isNullOrBlank()) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "Reconciled with ING (${tx.reconciledIngTxId.take(14)})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
          }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = if (selectedVatOverride == null) {
              "VAT Category (Auto: ${inferredVat.label})"
            } else {
              "VAT Category (Manual: ${selectedVatOverride!!.label})"
            },
            style = MaterialTheme.typography.labelLarge,
          )
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = selectedVatOverride == null,
              onClick = { selectedVatOverride = null },
              label = { Text("Auto") },
              modifier = Modifier.height(48.dp).testTag("vat_override_auto"),
            )
            VatCategory.entries.forEach { cat ->
              FilterChip(
                selected = selectedVatOverride == cat,
                onClick = { selectedVatOverride = cat },
                label = { Text(cat.label) },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("vat_override_${cat.name.lowercase(Locale.US)}"),
              )
            }
          }
        }

        // Receipt Photo Attachment (Zero-Permission Android Photo Picker)
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("receipt_attachment_card"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Receipt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
              Text("Receipt Photo", style = MaterialTheme.typography.labelLarge)
            }
            if (receiptFile != null) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                AsyncImage(
                  model = ImageRequest.Builder(context)
                    .data(receiptFile)
                    .crossfade(true)
                    .build(),
                  contentDescription = "Receipt thumbnail for ${tx.title}",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showFullReceiptPreview = true }
                    .testTag("receipt_thumbnail_preview"),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = tx.receiptFileName ?: receiptFile.name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                  )
                  Text(
                    text = "${ReceiptStorageManager.formatFileSize(receiptFile.length())} • Tap to preview",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                onClick = {
                  receiptPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                  )
                },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("attach_receipt_button"),
              ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (receiptFile != null) "Replace Photo" else "Attach Receipt")
              }
              if (receiptFile != null || !tx.receiptAttachmentId.isNullOrBlank()) {
                TextButton(
                  onClick = {
                    scope.launch {
                      ReceiptStorageManager.deleteReceipt(context, userId, tx.id)
                      receiptVersion += 1
                      receiptStatusMessage = "Receipt removed"
                      SpatialAudioFeedback.play(SpatialAudioCue.LAYER_TOGGLE)
                      onReceiptAttachmentChanged?.invoke(null, null)
                    }
                  },
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("remove_receipt_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove receipt",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Remove", color = MaterialTheme.colorScheme.error)
                }
              }
            }
            receiptStatusMessage?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
          value = noteText,
          onValueChange = { noteText = it.take(200) },
          label = { Text("Audit Memo Note") },
          maxLines = 3,
          modifier = Modifier.fillMaxWidth(),
        )

        if (tx.statusEnum == TransactionStatus.PENDING) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSettle(); onDismiss() }, modifier = Modifier.weight(1f)) {
              Text("Settle Now")
            }
            TextButton(onClick = { onCancelPending(); onDismiss() }, modifier = Modifier.weight(1f)) {
              Text("Cancel Payout", color = MaterialTheme.colorScheme.error)
            }
          }
          if (onReconcile != null && !tx.remotePayoutId.isNullOrBlank()) {
            TextButton(onClick = { onReconcile(); onDismiss() }) {
              Text("Reconcile Status with Server")
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (onSaveNoteAndVat != null) {
            onSaveNoteAndVat(noteText, selectedVatOverride?.name)
          } else {
            onSaveNote(noteText)
          }
          onDismiss()
        },
        modifier = Modifier.height(48.dp).testTag("save_tx_detail_button"),
      ) {
        Text(if (onSaveNoteAndVat != null) "Save" else "Save Note")
      }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onDelete(); onDismiss() }) {
          Text("Delete", color = MaterialTheme.colorScheme.error)
        }
        TextButton(onClick = onDismiss) { Text("Close") }
      }
    },
  )
}
