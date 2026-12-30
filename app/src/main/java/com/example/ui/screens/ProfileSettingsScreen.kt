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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.audio.SpatialAudioPreferences
import com.example.auth.AutoLockTimeout
import com.example.auth.BiometricAuthManager
import com.example.auth.PinCredentialManager
import com.example.auth.SessionSecurityManager
import com.example.data.local.AvatarStorageManager
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.CurrencyCode
import com.example.data.model.SpatialModePreference
import com.example.data.model.UserProfile
import com.example.data.model.formatCents
import com.example.security.AegisDecision
import com.example.security.AegisPosture
import com.example.security.AegisPostureLevel
import com.example.security.AegisSecurityEvent
import com.example.security.EncryptedPdfStatementGenerator
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
  transactions: List<BankTransaction> = emptyList(),
  blocks: List<BankingBlock> = emptyList(),
  onSyncRemoteBalance: () -> Unit = {},
  onAvatarStatusMessage: (String) -> Unit = {},
  onAuthorizeStatementExport: (onAuthorized: () -> Unit) -> Unit = { it() },
  onStatementExportResult: (success: Boolean, message: String, monthLabel: String, txCount: Int) -> Unit = { _, msg, _, _ ->
    onAvatarStatusMessage(msg)
  },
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
  onLockSensitiveAccess: () -> Unit = {},
  autoLockTimeout: AutoLockTimeout = AutoLockTimeout.DEFAULT,
  sessionCountdownLabel: String? = null,
  onSelectAutoLockTimeout: (AutoLockTimeout) -> Unit = {},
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
    mutableStateOf(profile?.businessEntity ?: "Oistars Webshopbrands Inc.")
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
  var spatialAudioEnabled by remember(userId) {
    mutableStateOf(SpatialAudioPreferences.isEnabled(context, userId))
  }
  var spatialHapticsEnabled by remember(userId) {
    mutableStateOf(SpatialAudioPreferences.isHapticsEnabled(context, userId))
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

  val monthOptions = remember(transactions) {
    EncryptedPdfStatementGenerator.availableMonths(transactions)
  }
  var selectedMonth by remember(monthOptions) { mutableStateOf(monthOptions.first()) }
  val statementSummary = remember(
    selectedMonth,
    transactions,
    blocks,
    displayName,
    businessEntity,
    currency,
    firebaseUser,
    profile,
  ) {
    EncryptedPdfStatementGenerator.buildMonthlySummary(
      monthOption = selectedMonth,
      accountHolder = displayName,
      businessEntity = businessEntity,
      accountEmail = firebaseUser?.email ?: profile?.email,
      currency = currency,
      transactions = transactions,
      blocks = blocks,
    )
  }

  var showStatementPasswordDialog by remember { mutableStateOf(false) }
  var pendingExportPassword by remember { mutableStateOf<String?>(null) }
  var isExportingStatement by remember { mutableStateOf(false) }
  var showManagePinDialog by remember { mutableStateOf(false) }
  var hasVaultPin by remember(context, userId) {
    mutableStateOf(PinCredentialManager.hasPinEnrolled(context, userId))
  }

  val createStatementPdfLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri: Uri? ->
    val passphrase = pendingExportPassword
    pendingExportPassword = null
    if (uri != null && !passphrase.isNullOrEmpty()) {
      isExportingStatement = true
      scope.launch {
        try {
          withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri)
              ?: throw IllegalStateException("Could not open destination PDF stream.")
            stream.use { out ->
              EncryptedPdfStatementGenerator.writeEncryptedStatementPdf(
                summary = statementSummary,
                userPassword = passphrase,
                output = out,
              )
            }
          }
          onStatementExportResult(
            true,
            "Encrypted PDF saved for ${selectedMonth.label}",
            selectedMonth.label,
            statementSummary.transactions.size,
          )
        } catch (err: Exception) {
          onStatementExportResult(
            false,
            err.localizedMessage ?: "Failed to export encrypted PDF statement",
            selectedMonth.label,
            statementSummary.transactions.size,
          )
        } finally {
          isExportingStatement = false
        }
      }
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("profile_settings_list"),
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
            title = "Spatial Audio Feedback",
            subtitle = "Subtle stereo-panned cues for XR cards and transaction confirmations",
            checked = spatialAudioEnabled,
            onCheckedChange = { enabled ->
              spatialAudioEnabled = enabled
              SpatialAudioPreferences.setEnabled(context, userId, enabled)
              SpatialAudioFeedback.setEnabled(enabled)
              if (enabled) {
                SpatialAudioFeedback.play(SpatialAudioCue.LAYER_TOGGLE)
              }
            },
            switchTestTag = "spatial_audio_switch",
          )
          SettingToggleRow(
            title = "Synchronized Haptics",
            subtitle = "Tactile pulse confirmation matched to spatial audio and XR card taps",
            checked = spatialHapticsEnabled,
            onCheckedChange = { enabled ->
              spatialHapticsEnabled = enabled
              SpatialAudioPreferences.setHapticsEnabled(context, userId, enabled)
              SpatialAudioFeedback.setHapticsEnabled(enabled)
              if (enabled) {
                SpatialAudioFeedback.play(SpatialAudioCue.LAYER_TOGGLE)
              }
            },
            switchTestTag = "spatial_haptics_switch",
          )
          OutlinedButton(
            onClick = {
              SpatialAudioFeedback.play(
                cue = SpatialAudioCue.TX_CONFIRM,
                azimuthPan = 0f,
                forcePlay = true,
              )
            },
            modifier = Modifier
              .height(48.dp)
              .testTag("spatial_audio_preview_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Preview Spatial Cue")
          }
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
          Text(
            text = "Vault PIN: ${if (hasVaultPin) "Enrolled (PBKDF2-SHA256)" else "Not Set (Create on Vault Gate)"}",
            style = MaterialTheme.typography.labelMedium,
            color = if (hasVaultPin) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
          )
          Text(
            text = sessionCountdownLabel?.let { "Session Auto-Lock • $it" } ?: "Session Auto-Lock Timeout",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.testTag("profile_autolock_status"),
          )
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            AutoLockTimeout.entries.forEach { option ->
              FilterChip(
                selected = autoLockTimeout == option,
                onClick = { onSelectAutoLockTimeout(option) },
                label = { Text(option.label) },
                modifier = Modifier
                  .height(48.dp)
                  .testTag("autolock_option_${option.name.lowercase()}"),
              )
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { showManagePinDialog = true },
              modifier = Modifier.weight(1f).height(48.dp).testTag("manage_pin_button"),
            ) {
              Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (hasVaultPin) "Change PIN" else "Set Vault PIN")
            }
            OutlinedButton(
              onClick = onLockSensitiveAccess,
              modifier = Modifier.weight(1f).height(48.dp).testTag("lock_sensitive_access_button"),
            ) {
              Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Lock Session")
            }
          }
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

    // Monthly Encrypted PDF Transaction Statements
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("monthly_statements_card"),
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
              Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("Monthly PDF Statements", style = MaterialTheme.typography.titleLarge)
            }
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = "AES-128 PDF",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
              )
            }
          }

          Text(
            text = "Export a password-encrypted ISO PDF ledger with AEGIS SHA-256 verification.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            monthOptions.forEach { option ->
              FilterChip(
                selected = selectedMonth.fileSlug == option.fileSlug,
                onClick = { selectedMonth = option },
                label = { Text("${option.label} (${option.txCount})") },
                modifier = Modifier.testTag("statement_month_${option.fileSlug}"),
              )
            }
          }

          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "${selectedMonth.label} · ${statementSummary.transactions.size} ledger movements",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "Inflows ${formatCents(statementSummary.totalInflowCents, currency)} · Outflows ${formatCents(statementSummary.totalOutflowCents, currency)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          Button(
            onClick = { showStatementPasswordDialog = true },
            enabled = !isExportingStatement,
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("download_statement_button"),
          ) {
            if (isExportingStatement) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text("Encrypting Statement...")
            } else {
              Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Generate & Download Encrypted PDF")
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

  if (showStatementPasswordDialog) {
    EncryptedStatementPasswordDialog(
      monthLabel = selectedMonth.label,
      onDismiss = { showStatementPasswordDialog = false },
      onConfirmPassword = { passphrase ->
        showStatementPasswordDialog = false
        onAuthorizeStatementExport {
          pendingExportPassword = passphrase
          createStatementPdfLauncher.launch("oistars-xr-statement-${selectedMonth.fileSlug}.pdf")
        }
      },
    )
  }

  if (showManagePinDialog) {
    ManageVaultPinDialog(
      hasExistingPin = hasVaultPin,
      onDismiss = { showManagePinDialog = false },
      onSaveNewPin = { newPin ->
        val enrolled = PinCredentialManager.enrollPin(context, userId, newPin.toCharArray())
        if (enrolled) {
          hasVaultPin = true
          showManagePinDialog = false
          onAvatarStatusMessage("Vault PIN encrypted and saved securely.")
        }
      },
    )
  }
}

@Composable
private fun SettingToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  switchTestTag: String? = null,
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
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
    )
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

@Composable
private fun EncryptedStatementPasswordDialog(
  monthLabel: String,
  onDismiss: () -> Unit,
  onConfirmPassword: (String) -> Unit,
) {
  var password by remember { mutableStateOf("") }
  var confirmPassword by remember { mutableStateOf("") }
  var showPassword by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Encrypt $monthLabel Statement", style = MaterialTheme.typography.headlineSmall) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Set a PDF opening password (minimum 6 characters). The file is encrypted with AES-128 before saving and the password is never stored.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = password,
          onValueChange = { password = it.take(64); errorText = null },
          label = { Text("Statement Password") },
          singleLine = true,
          visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
              Icon(
                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (showPassword) "Hide password" else "Show password",
              )
            }
          },
          modifier = Modifier.fillMaxWidth().testTag("statement_password_input"),
        )
        OutlinedTextField(
          value = confirmPassword,
          onValueChange = { confirmPassword = it.take(64); errorText = null },
          label = { Text("Confirm Password") },
          singleLine = true,
          visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier = Modifier.fillMaxWidth().testTag("statement_password_confirm_input"),
        )
        if (errorText != null) {
          Text(
            text = errorText.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          when {
            password.length < 6 -> errorText = "Password must be at least 6 characters."
            password != confirmPassword -> errorText = "Passwords do not match."
            else -> onConfirmPassword(password)
          }
        },
        modifier = Modifier.testTag("confirm_statement_export_button"),
      ) {
        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Encrypt & Save PDF")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun ManageVaultPinDialog(
  hasExistingPin: Boolean,
  onDismiss: () -> Unit,
  onSaveNewPin: (String) -> Unit,
) {
  var newPin by remember { mutableStateOf("") }
  var confirmPin by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = if (hasExistingPin) "Update Vault PIN" else "Set Vault PIN",
        style = MaterialTheme.typography.headlineSmall,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Choose a 4 to 6 digit numeric PIN. Stored as a salted PBKDF2-SHA256 digest in private vault preferences.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = newPin,
          onValueChange = {
            if (it.length <= PinCredentialManager.MAX_PIN_LENGTH && it.all { ch -> ch.isDigit() }) {
              newPin = it
              errorText = null
            }
          },
          label = { Text("New PIN (4–6 digits)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier.fillMaxWidth().testTag("manage_pin_input"),
        )
        OutlinedTextField(
          value = confirmPin,
          onValueChange = {
            if (it.length <= PinCredentialManager.MAX_PIN_LENGTH && it.all { ch -> ch.isDigit() }) {
              confirmPin = it
              errorText = null
            }
          },
          label = { Text("Confirm PIN") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier.fillMaxWidth().testTag("manage_pin_confirm_input"),
        )
        if (errorText != null) {
          Text(
            text = errorText.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          when {
            !PinCredentialManager.isValidPinFormat(newPin) -> errorText = "PIN must be 4 to 6 digits."
            newPin != confirmPin -> errorText = "PIN entries do not match."
            else -> onSaveNewPin(newPin)
          }
        },
        modifier = Modifier.testTag("save_vault_pin_button"),
      ) {
        Text("Save PIN")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

