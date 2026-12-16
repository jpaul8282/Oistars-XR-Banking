package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PayoutDestination
import com.example.data.model.SensitiveInputValidator
import com.example.data.model.VerificationStatus
import com.example.ui.state.UiState

@Composable
fun PayoutDestinationsScreen(
  destinationsState: UiState<List<PayoutDestination>>,
  isBackendConfigured: Boolean = false,
  isStripeRedirectConfigured: Boolean = isBackendConfigured,
  defaultStripeEmail: String = "",
  onAddDestination: () -> Unit,
  onLinkStripeDestination: () -> Unit = onAddDestination,
  onSyncStripeDestinations: () -> Unit = {},
  onOpenStripeAccount: (String?) -> Unit = {},
  onEditDestination: (PayoutDestination) -> Unit,
  onSetPrimary: (PayoutDestination) -> Unit,
  onDeleteDestination: (PayoutDestination) -> Unit,
  onInitiatePayout: () -> Unit,
  modifier: Modifier = Modifier,
) {
  when (destinationsState) {
    is UiState.Loading -> {
      Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    }

    is UiState.Error -> {
      Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
          text = destinationsState.message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodyLarge,
        )
      }
    }

    is UiState.Success -> {
      val destinations = destinationsState.data
      val primary = destinations.firstOrNull { it.primaryDefault } ?: destinations.firstOrNull()

      LazyColumn(
        modifier = modifier.fillMaxSize().testTag("destinations_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // Featured Primary Payout Rail Card
        item {
          Card(
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Box(modifier = Modifier.fillMaxWidth()) {
              Image(
                painter = painterResource(id = R.drawable.img_spatial_card_bg_1796979182608),
                contentDescription = "Payout destination metallic texture",
                contentScale = ContentScale.Crop,
                alpha = 0.35f,
                modifier = Modifier.matchParentSize(),
              )
              Box(
                modifier = Modifier
                  .matchParentSize()
                  .background(
                    Brush.verticalGradient(
                      colors = listOf(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                      ),
                    ),
                  ),
              )
              Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "PRIMARY PAYOUT DESTINATION",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                  )
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                  ) {
                    Text(
                      text = "${destinations.size} LINKED",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.tertiary,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                  }
                }

                if (primary != null) {
                  Text(
                    text = primary.label,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "${primary.institutionName} • ${primary.railEnum.label} •••• ${primary.accountLast4}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = "Settlement ETA: ${primary.railEnum.settlementEta}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                } else {
                  Text(
                    text = "No Primary Rail Selected",
                    style = MaterialTheme.typography.headlineSmall,
                  )
                  Text(
                    text = "Link an external account or XR clearing rail to enable one-tap payouts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  Button(
                    onClick = onInitiatePayout,
                    enabled = destinations.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("send_payout_button"),
                  ) {
                    Icon(Icons.Rounded.ArrowOutward, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Payout")
                  }
                  FilledTonalButton(
                    onClick = onAddDestination,
                    modifier = Modifier.height(48.dp).testTag("add_destination_button"),
                  ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Link Rail")
                  }
                }
              }
            }
          }
        }

        // Stripe Connect Payout Rail Banner
        item {
          val stripeLinkedCount = destinations.count { it.isStripeLinked }
          var stripeAccountEmail by rememberSaveable { mutableStateOf(defaultStripeEmail) }
          var hasEditedEmail by rememberSaveable { mutableStateOf(false) }
          var stripeEmailError by rememberSaveable { mutableStateOf<String?>(null) }

          LaunchedEffect(defaultStripeEmail) {
            if (!hasEditedEmail && stripeAccountEmail.isBlank() && defaultStripeEmail.isNotBlank()) {
              stripeAccountEmail = defaultStripeEmail
            }
          }

          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("stripe_payout_rail_banner"),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Stripe Connect Payout Rail",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = if (isBackendConfigured) {
                      "Live Stripe Gateway connected · $stripeLinkedCount linked account(s)"
                    } else if (isStripeRedirectConfigured) {
                      "STRIPE_BACKED_URL configured · Ready to redirect to Stripe Connect"
                    } else {
                      "Ledger Sync Mode · Link a Stripe ba_*/card_* account or configure STRIPE_BACKED_URL"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Surface(
                  shape = CircleShape,
                  color = if (isBackendConfigured || isStripeRedirectConfigured) {
                    MaterialTheme.colorScheme.tertiaryContainer
                  } else {
                    MaterialTheme.colorScheme.secondaryContainer
                  },
                ) {
                  Text(
                    text = if (isBackendConfigured) {
                      "STRIPE LIVE"
                    } else if (isStripeRedirectConfigured) {
                      "STRIPE REDIRECT"
                    } else {
                      "STRIPE READY"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isBackendConfigured || isStripeRedirectConfigured) {
                      MaterialTheme.colorScheme.tertiary
                    } else {
                      MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                  )
                }
              }

              OutlinedTextField(
                value = stripeAccountEmail,
                onValueChange = {
                  hasEditedEmail = true
                  stripeAccountEmail = it.take(120)
                  stripeEmailError = null
                },
                label = { Text("Stripe Account Email (for redirect)") },
                placeholder = { Text("account@example.com") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                isError = stripeEmailError != null,
                supportingText = stripeEmailError?.let { err -> { Text(err) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("stripe_redirect_email_input"),
              )

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                  onClick = onLinkStripeDestination,
                  modifier = Modifier.weight(1f).height(48.dp).testTag("link_stripe_destination_button"),
                ) {
                  Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Link Stripe Account")
                }
                if (isBackendConfigured) {
                  OutlinedButton(
                    onClick = onSyncStripeDestinations,
                    modifier = Modifier.height(48.dp).testTag("sync_stripe_destinations_button"),
                  ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync")
                  }
                }
              }

              Button(
                onClick = {
                  val clean = stripeAccountEmail.trim().takeIf { it.isNotEmpty() }
                  if (clean != null && (!STRIPE_EMAIL_PATTERN.matches(clean) || SensitiveInputValidator.containsDisallowedSensitiveData(clean))) {
                    stripeEmailError = "Enter a valid Stripe account email address."
                  } else {
                    onOpenStripeAccount(clean)
                  }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_stripe_redirect_button"),
              ) {
                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Stripe Account")
              }
            }
          }
        }

        item {
          Text(
            text = "Managed Destinations",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
          )
        }

        if (destinations.isEmpty()) {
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.AccountBalance,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.size(44.dp),
                )
                Text(
                  text = stringResource(R.string.empty_payouts_title),
                  style = MaterialTheme.typography.titleLarge,
                )
                Text(
                  text = stringResource(R.string.empty_payouts_subtitle),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onAddDestination) {
                  Text("Add Payout Destination")
                }
              }
            }
          }
        } else {
          items(destinations, key = { it.id }) { destination ->
            PayoutDestinationCard(
              destination = destination,
              onSetPrimary = { onSetPrimary(destination) },
              onEdit = { onEditDestination(destination) },
              onDelete = { onDeleteDestination(destination) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PayoutDestinationCard(
  destination: PayoutDestination,
  onSetPrimary: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      width = if (destination.primaryDefault) 1.5.dp else 1.dp,
      color = if (destination.primaryDefault) {
        MaterialTheme.colorScheme.secondary
      } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
      },
    ),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("destination_card_${destination.id}"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.AccountBalance,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
            )
          }
          Column {
            Text(
              text = destination.label,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "${destination.institutionName} •••• ${destination.accountLast4}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onSetPrimary, modifier = Modifier.size(48.dp)) {
            Icon(
              imageVector = if (destination.primaryDefault) Icons.Rounded.Star else Icons.Rounded.StarOutline,
              contentDescription = "Set ${destination.label} as primary",
              tint = if (destination.primaryDefault) {
                MaterialTheme.colorScheme.secondary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            )
          }
          IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "Edit ${destination.label}")
          }
          IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
              Icons.Rounded.DeleteOutline,
              contentDescription = "Remove ${destination.label}",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = "${destination.railEnum.name} • ${destination.currencyEnum.name}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
        destination.stripeExternalAccountId?.takeIf { it.isNotBlank() }?.let { extId ->
          val maskedExt = if (extId.length > 8) "${extId.take(4)}••${extId.takeLast(4)}" else extId
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiaryContainer,
          ) {
            Text(
              text = maskedExt,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
        if (destination.verificationEnum == VerificationStatus.VERIFIED) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = "Verified",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
        destination.routingHint?.let { hint ->
          Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

private val STRIPE_EMAIL_PATTERN = Regex("^[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+$")
