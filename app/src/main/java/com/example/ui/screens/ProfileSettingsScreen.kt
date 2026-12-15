package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.auth.BiometricAuthManager
import com.example.data.local.AvatarStorageManager
import com.example.data.model.CurrencyCode
import com.example.data.model.SpatialModePreference
import com.example.data.model.UserProfile
import com.example.data.model.formatCents
import com.example.security.AegisDecision
import com.example.security.AegisPosture
import com.example.security.AegisPostureLevel
import com.example.security.AegisSecurityEvent
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

@Composable
fun ProfileSettingsScreen(
  firebaseUser: FirebaseUser?,
  profile: UserProfile?,
  isSpatialUiEnabled: Boolean,
  isContent3dEnabled: Boolean,
  isBackendConfigured: Boolean = false,
  isCertificatePinningActive: Boolean = false,
  aegisPosture: AegisPosture? = null,
  aegisEvents: List<AegisSecurityEvent> = emptyList(),
  onSyncRemoteBalance: () -> Unit = {},
  onAvatarStatusMessage: (String) -> Unit = {},
  onSaveProfile: (
    displayName: String,
    email: String?,
    businessEntity: String?,
    currency: CurrencyCode,
    spatialMode: SpatialModePreference,
    spatialGrid: Boolean,
    biometricGate: Boolean,
    payoutAlerts: Boolean,
    autoApprove: Boolean,
    dailyLimitCents: Long,
  ) -> Unit,
  onSignOut: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val userId = firebaseUser?.uid ?: "local"
  val biometricCapability = remember(context) { BiometricAuthManager.checkCapability(context) }

  var avatarVersion by remember(userId) { mutableIntStateOf(0) }
  val customAvatarFile = remember(userId, avatarVersion) {
    AvatarStorageManager.existingAvatarFile(context, userId)
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        AvatarStorageManager.saveAvatarFromUri(context, userId, uri)
          .onSuccess {
            avatarVersion += 1
            onAvatarStatusMessage("Profile avatar updated in private encrypted storage")
          }
          .onFailure { err ->
            onAvatarStatusMessage(err.localizedMessage ?: "Could not update profile avatar")
          }
      }
    }
  }

  var displayName by remember(profile, firebaseUser) {
    mutableStateOf(profile?.displayName ?: firebaseUser?.displayName ?: "Oistars Member")
  }
  var businessEntity by remember(profile) {
    mutableStateOf(profile?.businessEntity ?: "Oistars Workspace")
  }
  var currency by remember(profile) {
    mutableStateOf(profile?.currencyEnum ?: CurrencyCode.USD)
  }
  var spatialMode by remember(profile) {
    mutableStateOf(profile?.spatialModeEnum ?: SpatialModePreference.FULL_SPACE)
  }
  var spatialGrid by remember(profile) {
    mutableStateOf(profile?.spatialGridEnabled ?: true)
  }
  var biometricGate by remember(profile) {
    mutableStateOf(profile?.biometricGateEnabled ?: true)
  }
  var payoutAlerts by remember(profile) {
    mutableStateOf(profile?.payoutAlertsEnabled ?: true)
  }
  var autoApprove by remember(profile) {
    mutableStateOf(profile?.autoApproveSmallPayouts ?: false)
  }
  var dailyLimitDollars by remember(profile) {
    mutableFloatStateOf(((profile?.dailyPayoutLimitCents ?: 2_500_000L) / 100f).coerceIn(100f, 100000f))
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Identity Header Card + Zero-Permission Avatar Upload + SF Badges
    item {
      Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            Box(contentAlignment = Alignment.BottomEnd) {
              val photoUrl = firebaseUser?.photoUrl?.toString()
              if (customAvatarFile != null) {
                AsyncImage(
                  model = ImageRequest.Builder(context)
                    .data(customAvatarFile)
                    .memoryCacheKey("avatar_${userId}_$avatarVersion")
                    .diskCacheKey("avatar_${userId}_$avatarVersion")
                    .build(),
                  contentDescription = "Custom profile avatar",
                  placeholder = painterResource(R.drawable.img_avatar_default_1796979181506),
                  error = painterResource(R.drawable.img_avatar_default_1796979181506),
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.size(72.dp).clip(CircleShape),
                )
              } else if (!photoUrl.isNullOrBlank()) {
                AsyncImage(
                  model = photoUrl,
                  contentDescription = "Google profile avatar",
                  placeholder = painterResource(R.drawable.img_avatar_default_1796979181506),
                  error = painterResource(R.drawable.img_avatar_default_1796979181506),
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.size(72.dp).clip(CircleShape),
                )
              } else {
                Image(
                  painter = painterResource(R.drawable.img_avatar_default_1796979181506),
                  contentDescription = "Default user avatar",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.size(72.dp).clip(CircleShape),
                )
              }
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = "SF Verified Identity",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                  )
                }
              }
            }

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = displayName.ifBlank { "Oistars Member" },
                style = MaterialTheme.typography.headlineSmall,
              )
              Text(
                text = firebaseUser?.email ?: profile?.email ?: "Verified Google Identity",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Shield,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.size(15.dp),
                )
                Text(
                  text = "Credential Manager Authenticated",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.tertiary,
                )
              }
            }
          }

          // Zero-Permission Photo Picker Avatar Upload Controls
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = {
                photoPickerLauncher.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
              },
              modifier = Modifier.height(48.dp).testTag("upload_avatar_button"),
            ) {
              Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (customAvatarFile != null) "Change Avatar" else "Upload Avatar")
            }
            if (customAvatarFile != null) {
              TextButton(
                onClick = {
                  scope.launch {
                    AvatarStorageManager.clearAvatar(context, userId)
                    avatarVersion += 1
                    onAvatarStatusMessage("Reverted to default identity avatar")
                  }
                },
                modifier = Modifier.height(48.dp).testTag("reset_avatar_button"),
              ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reset")
              }
            }
          }

          // Spatial Finance (SF) Trust & Capability Badges
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .testTag("sf_badges_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            SfStatusBadge(
              code = "SF-XR",
              label = if (isSpatialUiEnabled) "OpenXR Full" else "XR Ready",
              icon = Icons.Rounded.ViewInAr,
              accent = MaterialTheme.colorScheme.primary,
            )
            SfStatusBadge(
              code = "SF-BIO",
              label = if (biometricCapability.isAvailable && biometricGate) "Bio Active" else "Device Lock",
              icon = Icons.Rounded.Fingerprint,
              accent = MaterialTheme.colorScheme.tertiary,
            )
            SfStatusBadge(
              code = "SF-AES",
              label = "AES-256-GCM",
              icon = Icons.Rounded.Lock,
              accent = MaterialTheme.colorScheme.secondary,
            )
            SfStatusBadge(
              code = "SF-TLS",
              label = if (isCertificatePinningActive) "Pinned TLS" else "HTTPS 1.3",
              icon = Icons.Rounded.Shield,
              accent = MaterialTheme.colorScheme.primary,
            )
            SfStatusBadge(
              code = "SF-AEGIS",
              label = if (aegisPosture != null) "${aegisPosture.score}/100" else "Shield Active",
              icon = Icons.Rounded.VerifiedUser,
              accent = when (aegisPosture?.level) {
                AegisPostureLevel.ELEVATED_RISK -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.tertiary
              },
            )
          }
        }
      }
    }

    // Account & Billing Profile Form
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text("Account & Treasury Identity", style = MaterialTheme.typography.titleLarge)

          OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it.take(60) },
            label = { Text("Display Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("profile_name_input"),
          )

          OutlinedTextField(
            value = businessEntity,
            onValueChange = { businessEntity = it.take(80) },
            label = { Text("Billing Entity / Organization") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("profile_entity_input"),
          )

          Text("Reporting Currency", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CurrencyCode.entries.forEach { code ->
              FilterChip(
                selected = currency == code,
                onClick = { currency = code },
                label = { Text(code.name) },
              )
            }
          }

          val limitCents = (dailyLimitDollars.roundToLong() * 100L).coerceIn(1000L, 10_000_000_00L)
          Text(
            text = "Daily Payout Authorization Limit: ${formatCents(limitCents, currency)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
          Slider(
            value = dailyLimitDollars,
            onValueChange = { dailyLimitDollars = it },
            valueRange = 100f..100000f,
          )
        }
      }
    }

    // OpenXR & Spatial Environment Settings
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("OpenXR & Spatial Workspace", style = MaterialTheme.typography.titleLarge)
          }

          Text(
            text = "Runtime Status: Spatial UI=${if (isSpatialUiEnabled) "Active" else "2D Adaptive"} • 3D Content=${if (isContent3dEnabled) "Ready" else "Simulated"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            SpatialModePreference.entries.forEach { mode ->
              FilterChip(
                selected = spatialMode == mode,
                onClick = { spatialMode = mode },
                leadingIcon = if (spatialMode == mode) {
                  { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                  null
                },
                label = { Text(mode.label) },
              )
            }
          }

          SettingToggleRow(
            title = "Spatial Floor Grid",
            subtitle = "Render OpenXR depth reference grid under banking blocks",
            checked = spatialGrid,
            onCheckedChange = { spatialGrid = it },
          )
          SettingToggleRow(
            title = "Biometric Payout Gate",
            subtitle = "Require device verification before settling large payouts",
            checked = biometricGate,
            onCheckedChange = { biometricGate = it },
          )
          SettingToggleRow(
            title = "Real-Time Settlement Alerts",
            subtitle = "Notify when payouts clear or blocks cross thresholds",
            checked = payoutAlerts,
            onCheckedChange = { payoutAlerts = it },
          )
          SettingToggleRow(
            title = "Auto-Approve Micro Payouts",
            subtitle = "Instant settlement for verified rails under $500",
            checked = autoApprove,
            onCheckedChange = { autoApprove = it },
          )
        }
      }
    }

    // Security & Billing Gateway Status
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("security_gateway_card"),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Text("Biometric & Vault Hardening", style = MaterialTheme.typography.titleLarge)
          }
          Text(
            text = "Biometric Sensor: ${biometricCapability.label}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (biometricCapability.isAvailable) {
              MaterialTheme.colorScheme.tertiary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
          Text(
            text = "Local Storage: Android Keystore AES-256-GCM • Cloud Backup Disabled",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = if (isBackendConfigured) {
              "Billing Backend: Authenticated HTTPS (${if (isCertificatePinningActive) "Certificate Pinning Active" else "System TLS"})"
            } else {
              "Billing Backend: Local Firestore Ledger Mode"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (isBackendConfigured) {
            OutlinedButton(
              onClick = onSyncRemoteBalance,
              modifier = Modifier.fillMaxWidth().testTag("sync_remote_balance_button"),
            ) {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Sync Gateway Balance")
            }
          }
        }
      }
    }

    // AEGIS Runtime Security Shield & Audit Chain
    if (aegisPosture != null) {
      item {
        val postureAccent = when (aegisPosture.level) {
          AegisPostureLevel.FORTRESS -> MaterialTheme.colorScheme.tertiary
          AegisPostureLevel.GUARDED -> MaterialTheme.colorScheme.primary
          AegisPostureLevel.ELEVATED_RISK -> MaterialTheme.colorScheme.error
        }
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, postureAccent.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth().testTag("aegis_security_card"),
        ) {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = postureAccent)
                Text("AEGIS Security Shield", style = MaterialTheme.typography.titleLarge)
              }
              Surface(
                shape = CircleShape,
                color = postureAccent.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, postureAccent.copy(alpha = 0.45f)),
              ) {
                Text(
                  text = "${aegisPosture.level.label} · ${aegisPosture.score}/100",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = postureAccent,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }

            aegisPosture.checks.forEach { check ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = if (check.passed) Icons.Rounded.Check else Icons.Rounded.WarningAmber,
                  contentDescription = if (check.passed) "Passed" else "Attention required",
                  tint = if (check.passed) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(16.dp).padding(top = 2.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(check.name, style = MaterialTheme.typography.labelLarge)
                  Text(
                    text = check.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            if (aegisEvents.isNotEmpty()) {
              Text(
                text = "Tamper-Evident Audit Chain (Latest ${aegisEvents.take(3).size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
              )
              aegisEvents.take(3).forEach { event ->
                val eventColor = when (event.decision) {
                  AegisDecision.ALLOW -> MaterialTheme.colorScheme.tertiary
                  AegisDecision.CHALLENGE -> MaterialTheme.colorScheme.secondary
                  AegisDecision.BLOCK -> MaterialTheme.colorScheme.error
                }
                Surface(
                  shape = MaterialTheme.shapes.medium,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = "${event.actionType} · ${event.decision.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = eventColor,
                        fontWeight = FontWeight.SemiBold,
                      )
                      Text(
                        text = "Risk ${event.riskScore}/100",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    Text(
                      text = event.summary,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "Chain SHA-256: ${event.chainHash.take(12)}...",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    // Save & Sign Out Actions
    item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
          onClick = {
            val limitCents = (dailyLimitDollars.roundToLong() * 100L).coerceIn(1000L, 10_000_000_00L)
            onSaveProfile(
              displayName.trim().ifBlank { "Oistars Member" },
              firebaseUser?.email ?: profile?.email,
              businessEntity.trim().takeIf { it.isNotEmpty() },
              currency,
              spatialMode,
              spatialGrid,
              biometricGate,
              payoutAlerts,
              autoApprove,
              limitCents,
            )
          },
          modifier = Modifier.fillMaxWidth().height(54.dp).testTag("save_profile_button"),
        ) {
          Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Save Account Settings")
        }

        OutlinedButton(
          onClick = onSignOut,
          colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sign_out_button"),
        ) {
          Icon(
            Icons.AutoMirrored.Rounded.Logout,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(stringResource(R.string.sign_out))
        }
      }
    }
  }
}

@Composable
private fun SettingToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Composable
private fun SfStatusBadge(
  code: String,
  label: String,
  icon: ImageVector,
  accent: Color,
) {
  Surface(
    shape = CircleShape,
    color = accent.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = "$code · $label",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = accent,
      )
    }
  }
}
