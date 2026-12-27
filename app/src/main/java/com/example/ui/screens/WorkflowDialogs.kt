package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.BankingBlock
import com.example.data.model.Beneficiary
import com.example.data.model.BeneficiaryRelationship
import com.example.data.model.CurrencyCode
import com.example.data.model.IbanValidator
import com.example.data.model.PayoutDestination
import com.example.data.model.PayoutRailType
import com.example.data.model.ScheduleFrequency
import com.example.data.model.ScheduledTransfer
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.TransactionType
import kotlin.math.roundToLong

@Composable
fun ScheduleTransferDialog(
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  beneficiaries: List<Beneficiary>,
  defaultCurrency: CurrencyCode,
  initialBeneficiary: Beneficiary? = null,
  editingSchedule: ScheduledTransfer? = null,
  onDismiss: () -> Unit,
  onConfirm: (
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    frequency: ScheduleFrequency,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock?,
    destination: PayoutDestination?,
    beneficiaryName: String?,
    category: String,
    note: String?,
    firstRunEpochMs: Long,
    requiresApproval: Boolean,
  ) -> Unit,
  onConfirmWithAutoExecute: ((
    title: String,
    txType: TransactionType,
    amountCents: Long,
    currency: CurrencyCode,
    frequency: ScheduleFrequency,
    sourceBlock: BankingBlock?,
    targetBlock: BankingBlock?,
    destination: PayoutDestination?,
    beneficiaryName: String?,
    category: String,
    note: String?,
    firstRunEpochMs: Long,
    requiresApproval: Boolean,
    autoExecuteEnabled: Boolean,
  ) -> Unit)? = null,
) {
  var title by remember(initialBeneficiary, editingSchedule) {
    mutableStateOf(
      editingSchedule?.title
        ?: initialBeneficiary?.let { "Recurring Payout · ${it.name}" }
        ?: "",
    )
  }
  var txType by remember(editingSchedule) {
    mutableStateOf(editingSchedule?.txTypeEnum ?: TransactionType.PAYOUT)
  }
  var amountText by remember(initialBeneficiary, editingSchedule) {
    mutableStateOf(
      editingSchedule?.amountCents?.let { "%.2f".format(it / 100.0) }
        ?: initialBeneficiary?.defaultAmountCents?.let { "%.2f".format(it / 100.0) }
        ?: "",
    )
  }
  var currency by remember(initialBeneficiary, editingSchedule) {
    mutableStateOf(editingSchedule?.currencyEnum ?: initialBeneficiary?.currencyEnum ?: defaultCurrency)
  }
  var frequency by remember(editingSchedule) {
    mutableStateOf(editingSchedule?.frequencyEnum ?: ScheduleFrequency.MONTHLY)
  }
  var selectedSourceId by remember(blocks, editingSchedule) {
    mutableStateOf(editingSchedule?.sourceBlockId ?: blocks.firstOrNull()?.id)
  }
  var selectedTargetId by remember(blocks, editingSchedule) {
    mutableStateOf(editingSchedule?.targetBlockId ?: blocks.getOrNull(1)?.id)
  }
  var selectedDestId by remember(destinations, initialBeneficiary, editingSchedule) {
    mutableStateOf(
      editingSchedule?.destinationId
        ?: initialBeneficiary?.destinationId
        ?: destinations.firstOrNull { it.primaryDefault }?.id
        ?: destinations.firstOrNull()?.id,
    )
  }
  var selectedBeneficiaryId by remember(initialBeneficiary, editingSchedule) {
    mutableStateOf(
      initialBeneficiary?.id
        ?: editingSchedule?.beneficiaryName?.let { bName -> beneficiaries.firstOrNull { it.name == bName }?.id },
    )
  }
  var category by remember(editingSchedule) { mutableStateOf(editingSchedule?.category ?: "Recurring") }
  var note by remember(editingSchedule) { mutableStateOf(editingSchedule?.note.orEmpty()) }
  var startsInDays by remember { mutableIntStateOf(1) }
  var requiresApproval by remember(editingSchedule) { mutableStateOf(editingSchedule?.requiresApproval ?: true) }
  var autoExecuteEnabled by remember(editingSchedule) { mutableStateOf(editingSchedule?.autoExecuteEnabled ?: false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  val selectedBeneficiary = beneficiaries.firstOrNull { it.id == selectedBeneficiaryId }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (editingSchedule != null) "Edit Recurring Schedule" else "Schedule Recurring Transfer") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Type", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(TransactionType.PAYOUT, TransactionType.BLOCK_TRANSFER, TransactionType.DEPOSIT).forEach { type ->
            FilterChip(
              selected = txType == type,
              onClick = { txType = type },
              label = { Text(type.label) },
              modifier = Modifier
                .height(48.dp)
                .testTag("schedule_type_${type.name.lowercase()}"),
            )
          }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Auto-Execute When Due", style = MaterialTheme.typography.bodyMedium)
              Text(
                if (requiresApproval) {
                  "Automatically queue in Approvals when due date arrives"
                } else {
                  "Automatically run in background and on app launch when due"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = autoExecuteEnabled,
              onCheckedChange = { autoExecuteEnabled = it },
              modifier = Modifier.testTag("schedule_auto_execute_switch"),
            )
          }
        }

        OutlinedTextField(
          value = title,
          onValueChange = { title = it.take(80); errorMessage = null },
          label = { Text("Schedule Title") },
          placeholder = { Text("e.g., Monthly Cloud Retainer") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_title_input"),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' }; errorMessage = null },
            label = { Text("Amount (${currency.symbol})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("schedule_amount_input"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CurrencyCode.entries.forEach { code ->
              FilterChip(
                selected = currency == code,
                onClick = { currency = code },
                label = { Text(code.name) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        Text("Cadence", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ScheduleFrequency.entries.forEach { freq ->
            FilterChip(
              selected = frequency == freq,
              onClick = { frequency = freq },
              label = { Text(freq.label) },
              modifier = Modifier
                .height(48.dp)
                .testTag("schedule_freq_${freq.name.lowercase()}"),
            )
          }
        }

        Text("First Run", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(1 to "Tomorrow", 7 to "In 7d", 14 to "In 14d", 30 to "In 30d").forEach { (days, lbl) ->
            FilterChip(
              selected = startsInDays == days,
              onClick = { startsInDays = days },
              label = { Text(lbl) },
              modifier = Modifier.height(48.dp),
            )
          }
        }

        if (blocks.isNotEmpty()) {
          Text(
            text = if (txType == TransactionType.DEPOSIT) "Target Block" else "Source Block",
            style = MaterialTheme.typography.labelLarge,
          )
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            blocks.forEach { blk ->
              FilterChip(
                selected = selectedSourceId == blk.id,
                onClick = { selectedSourceId = blk.id },
                label = { Text(blk.blockName) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        if (txType == TransactionType.BLOCK_TRANSFER && blocks.size > 1) {
          Text("Destination Block", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            blocks.filter { it.id != selectedSourceId }.forEach { blk ->
              FilterChip(
                selected = selectedTargetId == blk.id,
                onClick = { selectedTargetId = blk.id },
                label = { Text(blk.blockName) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        if (txType == TransactionType.PAYOUT) {
          if (beneficiaries.isNotEmpty()) {
            Text("Saved Beneficiary (Optional)", style = MaterialTheme.typography.labelLarge)
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              FilterChip(
                selected = selectedBeneficiaryId == null,
                onClick = { selectedBeneficiaryId = null },
                label = { Text("None") },
                modifier = Modifier.height(48.dp),
              )
              beneficiaries.forEach { ben ->
                FilterChip(
                  selected = selectedBeneficiaryId == ben.id,
                  onClick = {
                    selectedBeneficiaryId = ben.id
                    if (ben.destinationId != null) selectedDestId = ben.destinationId
                  },
                  label = { Text(ben.name) },
                  modifier = Modifier.height(48.dp),
                )
              }
            }
          }

          if (destinations.isNotEmpty()) {
            Text("Payout Rail", style = MaterialTheme.typography.labelLarge)
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              destinations.forEach { dest ->
                FilterChip(
                  selected = selectedDestId == dest.id,
                  onClick = { selectedDestId = dest.id },
                  label = { Text("${dest.label.take(18)} •${dest.accountLast4}") },
                  modifier = Modifier.height(48.dp),
                )
              }
            }
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Route to Approval Queue", style = MaterialTheme.typography.bodyMedium)
              Text(
                "Hold each run as Pending until manually approved",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = requiresApproval,
              onCheckedChange = { requiresApproval = it },
              modifier = Modifier.testTag("schedule_requires_approval_switch"),
            )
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
          onValueChange = { note = it.take(180) },
          label = { Text("Note (Optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        errorMessage?.let {
          Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanTitle = title.trim()
          val parsedAmount = amountText.toDoubleOrNull()
          val cents = parsedAmount?.let { (it * 100.0).roundToLong() } ?: 0L
          val src = blocks.firstOrNull { it.id == selectedSourceId }
          val dstBlk = if (txType == TransactionType.BLOCK_TRANSFER) {
            blocks.firstOrNull { it.id == selectedTargetId && it.id != src?.id }
          } else null
          val dest = if (txType == TransactionType.PAYOUT) {
            destinations.firstOrNull { it.id == selectedDestId }
          } else null

          when {
            cleanTitle.isEmpty() -> errorMessage = "Enter a schedule title."
            cents <= 0L -> errorMessage = "Enter a positive amount."
            SensitiveInputValidator.containsDisallowedSensitiveData(cleanTitle) ||
              SensitiveInputValidator.containsDisallowedSensitiveData(note) ->
              errorMessage = "Do not include full IBANs, PANs, or secret keys."
            txType == TransactionType.BLOCK_TRANSFER && (src == null || dstBlk == null) ->
              errorMessage = "Select two different banking blocks."
            else -> {
              val firstRunMs = editingSchedule?.nextRunEpochMs?.takeIf { it > 0L }
                ?: (System.currentTimeMillis() + startsInDays * 86_400_000L)
              val benName = selectedBeneficiary?.name ?: editingSchedule?.beneficiaryName
              val cleanCat = category.trim().ifBlank { "Recurring" }
              val cleanNote = note.trim().takeIf { it.isNotEmpty() }
              if (onConfirmWithAutoExecute != null) {
                onConfirmWithAutoExecute(
                  cleanTitle,
                  txType,
                  cents,
                  currency,
                  frequency,
                  src,
                  dstBlk,
                  dest,
                  benName,
                  cleanCat,
                  cleanNote,
                  firstRunMs,
                  requiresApproval,
                  autoExecuteEnabled,
                )
              } else {
                onConfirm(
                  cleanTitle,
                  txType,
                  cents,
                  currency,
                  frequency,
                  src,
                  dstBlk,
                  dest,
                  benName,
                  cleanCat,
                  cleanNote,
                  firstRunMs,
                  requiresApproval,
                )
              }
              onDismiss()
            }
          }
        },
        modifier = Modifier
          .height(48.dp)
          .testTag("confirm_create_schedule_button"),
      ) {
        Text(if (editingSchedule != null) "Update Schedule" else "Save Schedule")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
        Text("Cancel")
      }
    },
  )
}

@Composable
fun BeneficiaryEditorDialog(
  defaultCurrency: CurrencyCode,
  destinations: List<PayoutDestination>,
  onDismiss: () -> Unit,
  onConfirm: (
    name: String,
    relationship: BeneficiaryRelationship,
    bankName: String,
    railType: PayoutRailType,
    accountLast4: String,
    routingHint: String?,
    currency: CurrencyCode,
    destinationId: String?,
    defaultAmountCents: Long?,
    trusted: Boolean,
    notes: String?,
    iban: String?,
    bic: String?,
  ) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var relationship by remember { mutableStateOf(BeneficiaryRelationship.VENDOR) }
  var bankName by remember { mutableStateOf("") }
  var railType by remember { mutableStateOf(PayoutRailType.SEPA) }
  var iban by remember { mutableStateOf("") }
  var bic by remember { mutableStateOf("") }
  var accountLast4 by remember { mutableStateOf("") }
  var routingHint by remember { mutableStateOf("") }
  var defaultAmountText by remember { mutableStateOf("") }
  var currency by remember { mutableStateOf(defaultCurrency) }
  var linkedDestId by remember { mutableStateOf<String?>(null) }
  var trusted by remember { mutableStateOf(false) }
  var notes by remember { mutableStateOf("") }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Save Beneficiary") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it.take(60); errorMessage = null },
          label = { Text("Beneficiary / Payee Name") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("beneficiary_name_input"),
        )

        Text("Relationship", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          BeneficiaryRelationship.entries.forEach { rel ->
            FilterChip(
              selected = relationship == rel,
              onClick = { relationship = rel },
              label = { Text(rel.label) },
              modifier = Modifier.height(48.dp),
            )
          }
        }

        OutlinedTextField(
          value = bankName,
          onValueChange = { bankName = it.take(60); errorMessage = null },
          label = { Text("Bank / Institution") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("beneficiary_bank_input"),
        )

        Text("Payout Rail", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(PayoutRailType.SEPA, PayoutRailType.ACH, PayoutRailType.WIRE, PayoutRailType.STRIPE).forEach { rail ->
            FilterChip(
              selected = railType == rail,
              onClick = { railType = rail },
              label = { Text(rail.name) },
              modifier = Modifier.height(48.dp),
            )
          }
        }

        if (railType == PayoutRailType.SEPA) {
          OutlinedTextField(
            value = iban,
            onValueChange = { iban = it.uppercase().take(42); errorMessage = null },
            label = { Text("IBAN (Encrypted on device)") },
            placeholder = { Text("NL43INGB0006372146") },
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("beneficiary_iban_input"),
          )
          OutlinedTextField(
            value = bic,
            onValueChange = { bic = it.uppercase().take(11); errorMessage = null },
            label = { Text("BIC / SWIFT (Optional)") },
            placeholder = { Text("INGBLA2XXX") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        } else {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = accountLast4,
              onValueChange = { accountLast4 = it.filter { c -> c.isLetterOrDigit() }.take(4); errorMessage = null },
              label = { Text("Account Last 4") },
              singleLine = true,
              modifier = Modifier
                .weight(1f)
                .testTag("beneficiary_last4_input"),
            )
            OutlinedTextField(
              value = routingHint,
              onValueChange = { routingHint = it.take(32) },
              label = { Text("Routing Hint") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = defaultAmountText,
            onValueChange = { defaultAmountText = it.filter { c -> c.isDigit() || c == '.' } },
            label = { Text("Default (${currency.symbol}, optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CurrencyCode.entries.forEach { code ->
              FilterChip(
                selected = currency == code,
                onClick = { currency = code },
                label = { Text(code.name) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        if (destinations.isNotEmpty()) {
          Text("Link to Verified Rail (Optional)", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = linkedDestId == null,
              onClick = { linkedDestId = null },
              label = { Text("None") },
              modifier = Modifier.height(48.dp),
            )
            destinations.forEach { dest ->
              FilterChip(
                selected = linkedDestId == dest.id,
                onClick = { linkedDestId = dest.id },
                label = { Text("${dest.label.take(14)} •${dest.accountLast4}") },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Mark as Trusted", style = MaterialTheme.typography.bodyMedium)
            Text(
              "Badge as pre-verified recipient for fast payouts",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(checked = trusted, onCheckedChange = { trusted = it })
        }

        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it.take(160) },
          label = { Text("Notes (Optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        errorMessage?.let {
          Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanName = name.trim()
          val cleanBank = bankName.trim()
          val cleanIban = iban.takeIf { railType == PayoutRailType.SEPA && it.isNotBlank() }?.let(IbanValidator::normalizeIban)
          val cleanBic = bic.takeIf { railType == PayoutRailType.SEPA && it.isNotBlank() }?.let(IbanValidator::normalizeBic)
          val resolvedLast4 = cleanIban?.takeLast(4) ?: accountLast4.trim()
          val defaultCents = defaultAmountText.toDoubleOrNull()?.let { (it * 100.0).roundToLong() }?.takeIf { it > 0L }

          when {
            cleanName.length < 2 -> errorMessage = "Enter a beneficiary name (min 2 chars)."
            cleanBank.length < 2 -> errorMessage = "Enter a bank or institution name."
            cleanIban != null && !IbanValidator.isValidIban(cleanIban) -> errorMessage = "Enter a valid IBAN."
            cleanBic != null && !IbanValidator.isValidBic(cleanBic) -> errorMessage = "Invalid BIC/SWIFT format."
            resolvedLast4.length != 4 -> errorMessage = "Enter an IBAN or 4-character account last-4."
            SensitiveInputValidator.containsDisallowedSensitiveData(cleanName) ||
              SensitiveInputValidator.containsDisallowedSensitiveData(notes) ->
              errorMessage = "Do not place full IBANs or PANs in name or notes."
            else -> {
              onConfirm(
                cleanName,
                relationship,
                cleanBank,
                railType,
                resolvedLast4,
                routingHint.trim().takeIf { it.isNotEmpty() },
                currency,
                linkedDestId,
                defaultCents,
                trusted,
                notes.trim().takeIf { it.isNotEmpty() },
                cleanIban,
                cleanBic,
              )
              onDismiss()
            }
          }
        },
        modifier = Modifier
          .height(48.dp)
          .testTag("confirm_save_beneficiary_button"),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
        Text("Cancel")
      }
    },
  )
}
