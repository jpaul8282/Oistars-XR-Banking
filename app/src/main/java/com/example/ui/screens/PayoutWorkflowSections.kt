package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.BankTransaction
import com.example.data.model.Beneficiary
import com.example.data.model.CurrencyCode
import com.example.data.model.ScheduleStatus
import com.example.data.model.ScheduledTransfer
import com.example.data.model.formatCents
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VaultGold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BeneficiariesCardList(
  beneficiaries: List<Beneficiary>,
  onAddBeneficiary: () -> Unit,
  onToggleTrusted: (Beneficiary) -> Unit,
  onDeleteBeneficiary: (Beneficiary) -> Unit,
  onPayBeneficiary: (Beneficiary) -> Unit,
  onScheduleBeneficiary: (Beneficiary) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Saved Beneficiaries", style = MaterialTheme.typography.headlineSmall)
        Text(
          "Reuse verified payees across one-tap payouts & schedules",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FilledTonalButton(
        onClick = onAddBeneficiary,
        modifier = Modifier
          .height(48.dp)
          .testTag("add_beneficiary_button"),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Add")
      }
    }

    if (beneficiaries.isEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PersonOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(36.dp),
          )
          Text("No saved beneficiaries yet", style = MaterialTheme.typography.titleMedium)
          Text(
            "Save vendors, contractors, or personal accounts for instant payouts.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      beneficiaries.forEach { ben ->
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(
            width = 1.dp,
            color = if (ben.trusted) {
              MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
            } else {
              MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            },
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("beneficiary_card_${ben.id}"),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
              ) {
                Box(
                  modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                      if (ben.trusted) {
                        MaterialTheme.colorScheme.tertiaryContainer
                      } else {
                        MaterialTheme.colorScheme.primaryContainer
                      },
                    ),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(
                    text = ben.name.take(2).uppercase(Locale.US),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (ben.trusted) {
                      MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    },
                  )
                }
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = ben.name,
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (ben.trusted) {
                      Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = "Trusted beneficiary",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                      )
                    }
                  }
                  Text(
                    text = "${ben.relationshipEnum.label} • ${ben.bankName} • ${ben.railEnum.name} •••• ${ben.accountLast4}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  ben.routingHint?.let { hint ->
                    Text(
                      text = hint,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                      fontFamily = JetBrainsMonoFontFamily,
                    )
                  }
                }
              }

              Row {
                IconButton(
                  onClick = { onToggleTrusted(ben) },
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("toggle_trust_beneficiary_${ben.id}"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = if (ben.trusted) "Remove trusted status" else "Mark trusted",
                    tint = if (ben.trusted) {
                      MaterialTheme.colorScheme.tertiary
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                }
                IconButton(
                  onClick = { onDeleteBeneficiary(ben) },
                  modifier = Modifier.size(48.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete ${ben.name}",
                    tint = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                onClick = { onPayBeneficiary(ben) },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("pay_beneficiary_${ben.id}"),
              ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = ben.defaultAmountCents?.let {
                    "Pay ${formatCents(it, ben.currencyEnum)}"
                  } ?: "Pay Now",
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              OutlinedButton(
                onClick = { onScheduleBeneficiary(ben) },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                  .height(48.dp)
                  .testTag("schedule_beneficiary_${ben.id}"),
              ) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Schedule")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun PayoutApprovalQueueSection(
  pendingPayouts: List<BankTransaction>,
  defaultCurrency: CurrencyCode,
  onApprove: (BankTransaction) -> Unit,
  onReject: (BankTransaction) -> Unit,
  onApproveAll: (List<BankTransaction>) -> Unit,
  onInspect: (BankTransaction) -> Unit,
) {
  val totalPendingCents = pendingPayouts.sumOf { it.amountCents }
  val dateFmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.US) }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Approval Queue", style = MaterialTheme.typography.headlineSmall)
        Text(
          text = if (pendingPayouts.isEmpty()) {
            "All outgoing payouts are cleared"
          } else {
            "${pendingPayouts.size} awaiting review • ${formatCents(totalPendingCents, defaultCurrency)}"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (pendingPayouts.size > 1) {
        Button(
          onClick = { onApproveAll(pendingPayouts) },
          modifier = Modifier
            .height(48.dp)
            .testTag("approve_all_payouts_button"),
        ) {
          Text("Approve All")
        }
      }
    }

    if (pendingPayouts.isEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(36.dp),
          )
          Text("Queue Clear", style = MaterialTheme.typography.titleMedium)
          Text(
            "Scheduled payouts and items marked Pending appear here for your approval.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      pendingPayouts.forEach { tx ->
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(1.2.dp, VaultGold.copy(alpha = 0.5f)),
          onClick = { onInspect(tx) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("approval_queue_item_${tx.id}"),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "PENDING APPROVAL • ${tx.referenceCode}",
                  style = MaterialTheme.typography.labelSmall,
                  color = VaultGold,
                  fontFamily = JetBrainsMonoFontFamily,
                )
                Text(
                  text = tx.title,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = buildString {
                    tx.destinationLabel?.let { append("To: $it • ") }
                    append(dateFmt.format(tx.createdAt?.toDate() ?: Date()))
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(
                text = formatCents(tx.amountCents, tx.currencyEnum),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { onApprove(tx) },
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("approve_payout_${tx.id}"),
              ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Approve")
              }
              OutlinedButton(
                onClick = { onReject(tx) },
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("reject_payout_${tx.id}"),
              ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reject")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun ScheduledTransfersSection(
  schedules: List<ScheduledTransfer>,
  onCreateSchedule: () -> Unit,
  onToggleStatus: (ScheduledTransfer) -> Unit,
  onRunNow: (ScheduledTransfer) -> Unit,
  onDelete: (ScheduledTransfer) -> Unit,
  onEdit: (ScheduledTransfer) -> Unit = {},
  onSkipNext: (ScheduledTransfer) -> Unit = {},
) {
  val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Recurring Schedules", style = MaterialTheme.typography.headlineSmall)
        Text(
          "Automated transfers & scheduled payouts",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FilledTonalButton(
        onClick = onCreateSchedule,
        modifier = Modifier
          .height(48.dp)
          .testTag("add_schedule_button"),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("New")
      }
    }

    if (schedules.isEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(36.dp),
          )
          Text("No recurring schedules", style = MaterialTheme.typography.titleMedium)
          Text(
            "Schedule daily, weekly, bi-weekly, or monthly payouts and block transfers.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      schedules.forEach { sched ->
        val isActive = sched.statusEnum == ScheduleStatus.ACTIVE
        val nextRunLabel = if (sched.nextRunEpochMs > 0L) dateFmt.format(Date(sched.nextRunEpochMs)) else "Pending"
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(
            width = 1.dp,
            color = if (isActive) {
              MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
              MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            },
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_card_${sched.id}"),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = buildString {
                    append("${sched.frequencyEnum.label.uppercase()} • ${sched.statusEnum.label.uppercase()}")
                    if (sched.autoExecuteEnabled) append(" • AUTO")
                    if (sched.requiresApproval) append(" • QUEUED")
                    if (sched.skippedCount > 0L) append(" • ${sched.skippedCount} SKIPPED")
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = sched.title,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = buildString {
                    append(sched.txTypeEnum.label)
                    sched.beneficiaryName?.let { append(" to $it") }
                    sched.destinationLabel?.let { if (sched.beneficiaryName == null) append(" -> $it") }
                    append(" • Next: $nextRunLabel")
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(
                text = formatCents(sched.amountCents, sched.currencyEnum),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              FilledTonalButton(
                onClick = { onRunNow(sched) },
                enabled = isActive,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("run_schedule_now_${sched.id}"),
              ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (sched.requiresApproval) "Queue" else "Run Now", maxLines = 1)
              }
              IconButton(
                onClick = { onSkipNext(sched) },
                enabled = isActive,
                modifier = Modifier
                  .size(48.dp)
                  .testTag("skip_schedule_${sched.id}"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.SkipNext,
                  contentDescription = "Skip next run for ${sched.title}",
                  tint = MaterialTheme.colorScheme.secondary,
                )
              }
              IconButton(
                onClick = { onEdit(sched) },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("edit_schedule_${sched.id}"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Edit,
                  contentDescription = "Edit schedule ${sched.title}",
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
              IconButton(
                onClick = { onToggleStatus(sched) },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("toggle_schedule_${sched.id}"),
              ) {
                Icon(
                  imageVector = if (isActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                  contentDescription = if (isActive) "Pause schedule" else "Resume schedule",
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
              IconButton(
                onClick = { onDelete(sched) },
                modifier = Modifier.size(48.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = "Delete schedule ${sched.title}",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }
  }
}
