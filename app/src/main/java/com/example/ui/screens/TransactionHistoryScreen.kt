package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BankTransaction
import com.example.data.model.CurrencyCode
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.formatCents
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.example.data.export.AccountantExportPacker
import com.example.data.export.CsvStatementExporter
import com.example.data.export.QuarterKey
import com.example.data.export.QuarterlyVatSummary
import com.example.data.export.VatCategory
import com.example.data.export.VatClassifier
import com.example.ui.state.UiState
import com.example.ui.xr.SpatialAnalyticsChart3D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun TransactionHistoryScreen(
  transactionsState: UiState<List<BankTransaction>>,
  destinations: List<PayoutDestination> = emptyList(),
  defaultCurrency: CurrencyCode = CurrencyCode.USD,
  userId: String = "",
  companyName: String = "Oistars Webshopbrands Inc.",
  isSpatialSessionActive: Boolean = false,
  onNewTransaction: () -> Unit,
  onSelectTransaction: (BankTransaction) -> Unit,
  onExportMessage: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var searchQuery by remember { mutableStateOf("") }
  var selectedTypeFilter by remember { mutableStateOf<TransactionType?>(null) }
  var selectedVatFilter by remember { mutableStateOf<VatCategory?>(null) }
  var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
  var show3dChart by rememberSaveable { mutableStateOf(true) }
  var pendingCsvPayload by remember { mutableStateOf<String?>(null) }
  var pendingZipRequest by remember { mutableStateOf<Pair<QuarterKey, List<BankTransaction>>?>(null) }

  val csvExportLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/csv"),
  ) { uri: Uri? ->
    val payload = pendingCsvPayload
    pendingCsvPayload = null
    if (uri != null && payload != null) {
      scope.launch {
        runCatching {
          withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri)
              ?: throw IllegalStateException("Could not open CSV output file.")
            stream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
          }
        }.onSuccess {
          onExportMessage("Exported filtered ledger CSV")
        }.onFailure { err ->
          onExportMessage(err.localizedMessage ?: "CSV export failed")
        }
      }
    }
  }

  val zipExportLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/zip"),
  ) { uri: Uri? ->
    val request = pendingZipRequest
    pendingZipRequest = null
    if (uri != null && request != null) {
      val (quarter, txList) = request
      scope.launch {
        runCatching {
          withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri)
              ?: throw IllegalStateException("Could not open ZIP output file.")
            stream.use { out ->
              AccountantExportPacker.writePackForUser(
                context = context,
                userId = userId,
                outputStream = out,
                transactions = txList,
                quarter = quarter,
                currency = defaultCurrency,
                companyName = companyName,
              )
            }
          }
        }.onSuccess { stats ->
          val receiptLabel = if (stats.receiptCount == 1) "1 receipt" else "${stats.receiptCount} receipts"
          onExportMessage("Exported ${stats.quarterLabel} ZIP (${stats.transactionCount} entries, $receiptLabel)")
        }.onFailure { err ->
          onExportMessage(err.localizedMessage ?: "Accountant ZIP export failed")
        }
      }
    }
  }

  when (transactionsState) {
    is UiState.Loading -> {
      Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    }

    is UiState.Error -> {
      Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
          text = transactionsState.message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodyLarge,
        )
      }
    }

    is UiState.Success -> {
      val allTransactions = transactionsState.data
      val availableQuarters = remember(allTransactions) {
        VatClassifier.availableQuarters(allTransactions)
      }
      var selectedQuarter by remember(availableQuarters) {
        mutableStateOf(availableQuarters.firstOrNull() ?: QuarterKey.fromEpochMs(System.currentTimeMillis()))
      }
      val quarterlyVat = remember(allTransactions, selectedQuarter) {
        VatClassifier.buildQuarterlySummary(allTransactions, selectedQuarter)
      }
      val filtered = remember(allTransactions, searchQuery, selectedTypeFilter, selectedVatFilter, selectedCategoryFilter) {
        allTransactions.filter { tx ->
          val matchesType = selectedTypeFilter == null || tx.txTypeEnum == selectedTypeFilter
          val matchesVat = selectedVatFilter == null || VatClassifier.inferVatCategory(tx) == selectedVatFilter
          val catFilter = selectedCategoryFilter
          val matchesCategory = catFilter == null ||
            tx.category.trim().ifBlank { tx.txTypeEnum.label }.equals(catFilter, ignoreCase = true)
          val q = searchQuery.trim().lowercase()
          val matchesQuery = q.isEmpty() ||
            tx.title.lowercase().contains(q) ||
            tx.referenceCode.lowercase().contains(q) ||
            tx.category.lowercase().contains(q) ||
            (tx.destinationLabel?.lowercase()?.contains(q) == true) ||
            (tx.sourceBlockName?.lowercase()?.contains(q) == true)
          matchesType && matchesVat && matchesCategory && matchesQuery
        }
      }

      LazyColumn(
        modifier = modifier.fillMaxSize().testTag("transaction_ledger_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Transaction Ledger",
                style = MaterialTheme.typography.headlineSmall,
              )
              Text(
                text = "${allTransactions.size} total movements",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              IconButton(
                onClick = { show3dChart = !show3dChart },
                modifier = Modifier.size(48.dp).testTag("toggle_3d_chart_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.ViewInAr,
                  contentDescription = if (show3dChart) "Hide 3D analytics graph" else "Show 3D analytics graph",
                  tint = if (show3dChart) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              OutlinedButton(
                onClick = {
                  val csv = CsvStatementExporter.buildCsvContent(filtered)
                  pendingCsvPayload = csv
                  val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                  }.format(Date())
                  csvExportLauncher.launch("oistars_ledger_$stamp.csv")
                },
                enabled = filtered.isNotEmpty(),
                modifier = Modifier
                  .height(48.dp)
                  .testTag("export_csv_button"),
              ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("CSV")
              }
              FilledTonalButton(
                onClick = onNewTransaction,
                modifier = Modifier.height(48.dp).testTag("new_transaction_button"),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Record")
              }
            }
          }
        }

        item {
          QuarterlyVatSummaryCard(
            availableQuarters = availableQuarters,
            selectedQuarter = selectedQuarter,
            summary = quarterlyVat,
            defaultCurrency = defaultCurrency,
            activeVatFilter = selectedVatFilter,
            onSelectQuarter = { selectedQuarter = it },
            onSelectVatCategory = { cat ->
              selectedVatFilter = if (selectedVatFilter == cat) null else cat
            },
            onExportPack = {
              pendingZipRequest = selectedQuarter to allTransactions
              zipExportLauncher.launch(AccountantExportPacker.suggestZipFileName(selectedQuarter))
            },
          )
        }

        if (show3dChart) {
          item {
            SpatialAnalyticsChart3D(
              transactions = allTransactions,
              destinations = destinations,
              defaultCurrency = defaultCurrency,
              isSpatialSessionActive = isSpatialSessionActive,
              onSelectCategoryFilter = { category -> selectedCategoryFilter = category },
              onSelectTransaction = onSelectTransaction,
            )
          }
        }

        item {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search reference, destination, or block...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().testTag("transaction_search_input"),
          )
        }

        item {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (selectedCategoryFilter != null) {
              FilterChip(
                selected = true,
                onClick = { selectedCategoryFilter = null },
                label = { Text("Category: $selectedCategoryFilter ×") },
              )
            }
            FilterChip(
              selected = selectedTypeFilter == null,
              onClick = { selectedTypeFilter = null },
              label = { Text("All") },
            )
            TransactionType.entries.forEach { type ->
              FilterChip(
                selected = selectedTypeFilter == type,
                onClick = {
                  selectedTypeFilter = if (selectedTypeFilter == type) null else type
                },
                label = { Text(type.label) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }

        // VAT Category Filter Row
        item {
          Row(
            modifier = Modifier
              .horizontalScroll(rememberScrollState())
              .testTag("vat_filter_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = selectedVatFilter == null,
              onClick = { selectedVatFilter = null },
              label = { Text("All VAT") },
              modifier = Modifier
                .height(48.dp)
                .testTag("vat_filter_all"),
            )
            VatCategory.entries.forEach { vat ->
              FilterChip(
                selected = selectedVatFilter == vat,
                onClick = {
                  selectedVatFilter = if (selectedVatFilter == vat) null else vat
                },
                label = { Text(vat.label) },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("vat_filter_${vat.name.lowercase(Locale.US)}"),
              )
            }
          }
        }

        if (filtered.isEmpty()) {
          item {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(42.dp),
                )
                Text(
                  text = stringResource(R.string.empty_ledger_title),
                  style = MaterialTheme.typography.titleLarge,
                )
                Text(
                  text = stringResource(R.string.empty_ledger_subtitle),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onNewTransaction) {
                  Text("New Transaction")
                }
              }
            }
          }
        } else {
          items(filtered, key = { it.id }) { tx ->
            TransactionLedgerCard(
              tx = tx,
              onClick = { onSelectTransaction(tx) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TransactionLedgerCard(
  tx: BankTransaction,
  onClick: () -> Unit,
) {
  val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }
  val dateLabel = dateFormatter.format(tx.createdAt?.toDate() ?: Date())

  val (icon, tint, amountPrefix) = when (tx.txTypeEnum) {
    TransactionType.DEPOSIT -> Triple(Icons.Rounded.ArrowDownward, MaterialTheme.colorScheme.tertiary, "+")
    TransactionType.BLOCK_TRANSFER -> Triple(Icons.Rounded.SwapHoriz, MaterialTheme.colorScheme.primary, "")
    TransactionType.PAYOUT, TransactionType.BILLING_SETTLEMENT ->
      Triple(Icons.Rounded.ArrowUpward, MaterialTheme.colorScheme.secondary, "-")
  }

  val statusColor = when (tx.statusEnum) {
    TransactionStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
    TransactionStatus.PENDING -> MaterialTheme.colorScheme.secondary
    TransactionStatus.CANCELLED -> MaterialTheme.colorScheme.error
  }

  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    modifier = Modifier
      .fillMaxWidth()
      .clip(MaterialTheme.shapes.large)
      .clickable(onClick = onClick)
      .testTag("transaction_card_${tx.id}"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier = Modifier
          .size(44.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(icon, contentDescription = null, tint = tint)
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        Text(
          text = tx.title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val routeText = buildString {
          if (!tx.sourceBlockName.isNullOrBlank()) append(tx.sourceBlockName)
          if (!tx.destinationLabel.isNullOrBlank()) {
            if (isNotEmpty()) append(" → ")
            append(tx.destinationLabel)
          }
          if (isEmpty()) append(tx.category)
        }
        Text(
          text = routeText,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val vatCat = VatClassifier.inferVatCategory(tx)
        val vatTag = if (VatClassifier.isManuallyOverridden(tx)) "${vatCat.label} · Manual" else vatCat.label
        Text(
          text = "${tx.referenceCode} • $dateLabel • $vatTag",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "$amountPrefix${formatCents(tx.amountCents, tx.currencyEnum)}",
          style = MaterialTheme.typography.titleMedium,
          color = tint,
          fontWeight = FontWeight.Bold,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (!tx.receiptAttachmentId.isNullOrBlank()) {
            Icon(
              imageVector = Icons.Rounded.Receipt,
              contentDescription = "Receipt attached",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier
                .size(14.dp)
                .testTag("tx_receipt_badge_${tx.id}"),
            )
          }
          if (!tx.reconciledIngTxId.isNullOrBlank()) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = "Matched with ING",
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier
                .size(14.dp)
                .testTag("tx_ing_matched_badge_${tx.id}"),
            )
          }
          Surface(
            shape = CircleShape,
            color = statusColor.copy(alpha = 0.16f),
          ) {
            Text(
              text = tx.statusEnum.label,
              style = MaterialTheme.typography.labelSmall,
              color = statusColor,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun QuarterlyVatSummaryCard(
  availableQuarters: List<QuarterKey>,
  selectedQuarter: QuarterKey,
  summary: QuarterlyVatSummary,
  defaultCurrency: CurrencyCode,
  activeVatFilter: VatCategory?,
  onSelectQuarter: (QuarterKey) -> Unit,
  onSelectVatCategory: (VatCategory) -> Unit,
  onExportPack: () -> Unit = {},
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("quarterly_vat_summary_card"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Quarterly VAT Summary (${selectedQuarter.label})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "${summary.totalTransactions} entries • ${summary.overrideCount} manual override(s)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "Est. VAT",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = formatCents(summary.totalEstimatedVatCents, defaultCurrency),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      if (availableQuarters.size > 1) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          availableQuarters.take(6).forEach { q ->
            FilterChip(
              selected = q == selectedQuarter,
              onClick = { onSelectQuarter(q) },
              label = { Text(q.label) },
              modifier = Modifier
                .height(48.dp)
                .testTag("vat_quarter_${q.year}_q${q.quarter}"),
            )
          }
        }
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        summary.breakdowns.filter { it.transactionCount > 0 }.forEach { item ->
          val isSelected = activeVatFilter == item.category
          FilterChip(
            selected = isSelected,
            onClick = { onSelectVatCategory(item.category) },
            label = {
              Text("${item.category.label}: ${formatCents(item.estimatedVatCents, defaultCurrency)} (${item.transactionCount})")
            },
            modifier = Modifier
              .height(48.dp)
              .testTag("vat_summary_chip_${item.category.name.lowercase(Locale.US)}"),
          )
        }
      }
      if (summary.totalTransactions == 0) {
        Text(
          text = "No transactions recorded in ${selectedQuarter.label}.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          text = "Gross volume: ${formatCents(summary.totalGrossCents, defaultCurrency)} — tap any transaction to override its VAT rate.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      FilledTonalButton(
        onClick = onExportPack,
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("export_accountant_pack_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.FolderZip,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("Export ${selectedQuarter.label} Accountant Pack (VAT + CSV + Receipts)")
      }
    }
  }
}
