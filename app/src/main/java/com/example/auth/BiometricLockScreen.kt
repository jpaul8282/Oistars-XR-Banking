package com.example.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.security.AegisDecision
import com.example.security.AegisSecurityLayer
import com.example.security.AegisVerdict
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VaultAuthTab(val label: String) {
  PIN("Vault PIN"),
  BIOMETRIC("Biometric Scan"),
}

private enum class PinStage {
  CREATE_ENTER,
  CREATE_CONFIRM,
  VERIFY,
}

@Composable
fun BiometricLockScreen(
  userId: String = "local",
  userDisplayName: String,
  onUnlocked: () -> Unit,
  onSignOut: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.surfaceContainer,
            MaterialTheme.colorScheme.background,
          ),
        ),
      )
      .systemBarsPadding()
      .verticalScroll(rememberScrollState()),
    contentAlignment = Alignment.Center,
  ) {
    SecureVaultAuthCard(
      userId = userId,
      userDisplayName = userDisplayName,
      title = "Oistars XR Vault Authentication",
      subtitle = "Signed in as $userDisplayName. Enter your Vault PIN or complete biometric verification to unlock your spatial treasury.",
      badgeLabel = "VAULT GATE",
      autoLaunchHardwareBiometric = true,
      showSignOut = true,
      onUnlocked = onUnlocked,
      onSignOut = onSignOut,
      modifier = Modifier
        .widthIn(max = 480.dp)
        .fillMaxWidth()
        .padding(20.dp)
        .testTag("vault_lock_screen"),
    )
  }
}

@Composable
fun SensitiveAccessAuthGate(
  userId: String,
  userDisplayName: String,
  protectedResourceLabel: String,
  onVerified: () -> Unit,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  Box(
    modifier = modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(if (compact) 12.dp else 20.dp),
    contentAlignment = Alignment.Center,
  ) {
    SecureVaultAuthCard(
      userId = userId,
      userDisplayName = userDisplayName,
      title = "Verify Identity for $protectedResourceLabel",
      subtitle = "Confirm your Vault PIN or simulated/hardware biometric identity before viewing sensitive payout destinations or profile controls.",
      badgeLabel = "PROTECTED ACCESS",
      autoLaunchHardwareBiometric = false,
      showSignOut = false,
      compact = compact,
      onUnlocked = onVerified,
      onSignOut = {},
      modifier = Modifier
        .widthIn(max = 480.dp)
        .fillMaxWidth()
        .testTag("sensitive_access_auth_gate"),
    )
  }
}

@Composable
fun SecureVaultAuthCard(
  userId: String,
  userDisplayName: String,
  title: String,
  subtitle: String,
  badgeLabel: String,
  autoLaunchHardwareBiometric: Boolean,
  showSignOut: Boolean,
  compact: Boolean = false,
  onUnlocked: () -> Unit,
  onSignOut: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val capability = remember(context) { BiometricAuthManager.checkCapability(context) }

  var isPinEnrolled by remember(context, userId) {
    mutableStateOf(PinCredentialManager.hasPinEnrolled(context, userId))
  }
  var activeTab by remember(userId) {
    mutableStateOf(if (capability.isAvailable && isPinEnrolled) VaultAuthTab.BIOMETRIC else VaultAuthTab.PIN)
  }
  var pinStage by remember(isPinEnrolled) {
    mutableStateOf(if (isPinEnrolled) PinStage.VERIFY else PinStage.CREATE_ENTER)
  }
  var pinBuffer by remember { mutableStateOf("") }
  var firstEntryBuffer by remember { mutableStateOf("") }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var statusMessage by remember { mutableStateOf<String?>(null) }

  var lockoutSeconds by remember(userId) {
    mutableLongStateOf(PinCredentialManager.lockoutStatus(context, userId).remainingSeconds)
  }

  // Tick down active lockout timer
  LaunchedEffect(lockoutSeconds) {
    if (lockoutSeconds > 0L) {
      delay(1000L)
      lockoutSeconds = PinCredentialManager.lockoutStatus(context, userId).remainingSeconds
      if (lockoutSeconds == 0L) {
        errorMessage = null
      }
    }
  }

  var useSimulatedBiometric by remember(capability) {
    mutableStateOf(!capability.isAvailable)
  }
  var isSimulatingScan by remember { mutableStateOf(false) }
  var simulatedScanResult by remember { mutableStateOf<String?>(null) }

  fun recordAuthAudit(method: String, allowed: Boolean, detail: String) {
    AegisSecurityLayer.recordVerdict(
      actionType = "VAULT_AUTH_$method",
      verdict = AegisVerdict(
        decision = if (allowed) AegisDecision.ALLOW else AegisDecision.CHALLENGE,
        riskScore = if (allowed) 5 else 48,
        reasons = listOf(detail),
      ),
      summary = "$userDisplayName -> $method ($detail)",
    )
  }

  fun launchHardwareBiometricPrompt() {
    errorMessage = null
    if (!capability.isAvailable) {
      useSimulatedBiometric = true
      return
    }
    BiometricAuthManager.authenticate(
      context = context,
      title = title,
      subtitle = "Verify biometric or device credential",
      confirmationRequired = true,
      onSuccess = {
        recordAuthAudit("HARDWARE_BIOMETRIC", true, "Hardware biometric verified")
        onUnlocked()
      },
      onError = { msg -> errorMessage = msg },
      onCancelled = { errorMessage = "Biometric prompt cancelled. Retry or switch to Vault PIN." },
    )
  }

  LaunchedEffect(autoLaunchHardwareBiometric, capability) {
    if (autoLaunchHardwareBiometric && capability.isAvailable && activeTab == VaultAuthTab.BIOMETRIC) {
      launchHardwareBiometricPrompt()
    }
  }

  fun handlePinSubmit() {
    if (lockoutSeconds > 0L) {
      errorMessage = "PIN entry temporarily locked. Wait ${lockoutSeconds}s or use biometric verification."
      return
    }
    when (pinStage) {
      PinStage.CREATE_ENTER -> {
        if (!PinCredentialManager.isValidPinFormat(pinBuffer)) {
          errorMessage = "Enter a 4 to 6 digit numeric PIN."
          return
        }
        firstEntryBuffer = pinBuffer
        pinBuffer = ""
        errorMessage = null
        statusMessage = "Re-enter your PIN to confirm enrollment."
        pinStage = PinStage.CREATE_CONFIRM
      }

      PinStage.CREATE_CONFIRM -> {
        if (pinBuffer != firstEntryBuffer) {
          errorMessage = "PINs did not match. Start PIN setup again."
          pinBuffer = ""
          firstEntryBuffer = ""
          pinStage = PinStage.CREATE_ENTER
          return
        }
        val chars = pinBuffer.toCharArray()
        val enrolled = PinCredentialManager.enrollPin(context, userId, chars)
        firstEntryBuffer = ""
        pinBuffer = ""
        if (enrolled) {
          isPinEnrolled = true
          pinStage = PinStage.VERIFY
          errorMessage = null
          statusMessage = "Vault PIN encrypted with PBKDF2-SHA256."
          recordAuthAudit("PIN_ENROLL", true, "User enrolled and verified new vault PIN")
          onUnlocked()
        } else {
          errorMessage = "Could not store PIN. Enter 4 to 6 digits."
          pinStage = PinStage.CREATE_ENTER
        }
      }

      PinStage.VERIFY -> {
        if (!PinCredentialManager.isValidPinFormat(pinBuffer)) {
          errorMessage = "Enter your 4 to 6 digit Vault PIN."
          return
        }
        val candidate = pinBuffer.toCharArray()
        val result = PinCredentialManager.verifyPin(context, userId, candidate)
        pinBuffer = ""
        when (result) {
          is PinVerifyResult.Success -> {
            errorMessage = null
            recordAuthAudit("PIN", true, "Salted PBKDF2 PIN verified")
            onUnlocked()
          }
          is PinVerifyResult.InvalidPin -> {
            errorMessage = "Incorrect PIN. ${result.attemptsRemainingBeforeLockout} attempt(s) remaining before cooldown."
            recordAuthAudit("PIN", false, "Incorrect PIN attempt (${result.failedAttempts})")
          }
          is PinVerifyResult.LockedOut -> {
            lockoutSeconds = result.remainingSeconds
            errorMessage = "Too many incorrect PIN attempts. Locked for ${result.remainingSeconds}s."
            recordAuthAudit("PIN", false, "PIN rate-limit lockout triggered")
          }
          PinVerifyResult.NotEnrolled -> {
            isPinEnrolled = false
            pinStage = PinStage.CREATE_ENTER
            errorMessage = "No PIN enrolled yet. Create a 4 to 6 digit PIN."
          }
        }
      }
    }
  }

  Surface(
    shape = MaterialTheme.shapes.extraLarge,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(if (compact) 16.dp else 22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = badgeLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }

        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Shield,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = if (isPinEnrolled) "PIN + Bio Ready" else "Setup PIN / Bio",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
      }

      Text(
        text = title,
        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("auth_gate_title"),
      )

      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      // Authentication Mode Switcher: Vault PIN vs Biometric Verification
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
      ) {
        FilterChip(
          selected = activeTab == VaultAuthTab.PIN,
          onClick = {
            activeTab = VaultAuthTab.PIN
            errorMessage = null
          },
          leadingIcon = {
            Icon(Icons.Rounded.Dialpad, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          label = { Text(VaultAuthTab.PIN.label) },
          modifier = Modifier.height(48.dp).testTag("auth_tab_pin"),
        )
        FilterChip(
          selected = activeTab == VaultAuthTab.BIOMETRIC,
          onClick = {
            activeTab = VaultAuthTab.BIOMETRIC
            errorMessage = null
          },
          leadingIcon = {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          label = { Text(VaultAuthTab.BIOMETRIC.label) },
          modifier = Modifier.height(48.dp).testTag("auth_tab_biometric"),
        )
      }

      AnimatedVisibility(visible = statusMessage != null && errorMessage == null) {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.tertiaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = statusMessage.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(10.dp),
            textAlign = TextAlign.Center,
          )
        }
      }

      AnimatedVisibility(visible = errorMessage != null) {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.errorContainer,
          modifier = Modifier.fillMaxWidth().testTag("auth_error_banner"),
        ) {
          Text(
            text = errorMessage.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(10.dp),
            textAlign = TextAlign.Center,
          )
        }
      }

      when (activeTab) {
        VaultAuthTab.PIN -> {
          val heading = when (pinStage) {
            PinStage.CREATE_ENTER -> "Create Vault PIN (4–6 digits)"
            PinStage.CREATE_CONFIRM -> "Confirm Vault PIN"
            PinStage.VERIFY -> if (lockoutSeconds > 0L) "Locked (${lockoutSeconds}s cooldown)" else "Enter Vault PIN"
          }
          Text(
            text = heading,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("pin_stage_label"),
          )

          // Masked PIN Progress Dots
          Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp).testTag("pin_dots_indicator"),
          ) {
            val totalSlots = PinCredentialManager.MAX_PIN_LENGTH
            repeat(totalSlots) { index ->
              val filled = index < pinBuffer.length
              val requiredSlot = index < PinCredentialManager.MIN_PIN_LENGTH
              Surface(
                shape = CircleShape,
                color = when {
                  filled -> MaterialTheme.colorScheme.primary
                  requiredSlot -> MaterialTheme.colorScheme.surfaceContainerHigh
                  else -> MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                  1.5.dp,
                  if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
                modifier = Modifier.size(if (compact) 14.dp else 16.dp),
              ) {}
            }
          }

          PinKeypadGrid(
            compact = compact,
            enabled = lockoutSeconds == 0L,
            onDigit = { digit ->
              if (pinBuffer.length < PinCredentialManager.MAX_PIN_LENGTH) {
                pinBuffer += digit
                errorMessage = null
              }
            },
            onBackspace = {
              if (pinBuffer.isNotEmpty()) {
                pinBuffer = pinBuffer.dropLast(1)
              }
            },
            onClear = {
              pinBuffer = ""
              errorMessage = null
            },
          )

          Button(
            onClick = { handlePinSubmit() },
            enabled = lockoutSeconds == 0L && pinBuffer.length >= PinCredentialManager.MIN_PIN_LENGTH,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("pin_submit_button"),
          ) {
            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = when (pinStage) {
                PinStage.CREATE_ENTER -> "Continue PIN Setup"
                PinStage.CREATE_CONFIRM -> "Save & Unlock Vault"
                PinStage.VERIFY -> "Verify PIN"
              },
              fontWeight = FontWeight.SemiBold,
            )
          }

          if (pinStage == PinStage.CREATE_CONFIRM) {
            TextButton(
              onClick = {
                pinBuffer = ""
                firstEntryBuffer = ""
                pinStage = PinStage.CREATE_ENTER
                statusMessage = null
              },
              modifier = Modifier.height(48.dp),
            ) {
              Text("Start Over")
            }
          }
        }

        VaultAuthTab.BIOMETRIC -> {
          Surface(
            shape = CircleShape,
            color = if (useSimulatedBiometric) {
              MaterialTheme.colorScheme.secondaryContainer
            } else {
              MaterialTheme.colorScheme.tertiaryContainer
            },
            border = BorderStroke(
              1.dp,
              if (useSimulatedBiometric) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
              } else {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
              },
            ),
            modifier = Modifier.testTag("biometric_mode_badge"),
          ) {
            Text(
              text = if (useSimulatedBiometric) {
                "SIMULATED BIOMETRIC VERIFICATION"
              } else {
                capability.label.uppercase()
              },
              style = MaterialTheme.typography.labelSmall,
              color = if (useSimulatedBiometric) {
                MaterialTheme.colorScheme.onSecondaryContainer
              } else {
                MaterialTheme.colorScheme.tertiary
              },
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
          }

          // Animated XR Biometric Iris / Fingerprint Sensor Ring
          SimulatedBiometricScannerVisual(
            isScanning = isSimulatingScan,
            isSimulatedMode = useSimulatedBiometric,
            compact = compact,
          )

          if (isSimulatingScan) {
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            )
            Text(
              text = "Sampling spatial iris & biometric ridge signature...",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          if (simulatedScanResult != null) {
            Text(
              text = simulatedScanResult.orEmpty(),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }

          if (!useSimulatedBiometric && capability.isAvailable) {
            Button(
              onClick = { launchHardwareBiometricPrompt() },
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("biometric_unlock_button"),
            ) {
              Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Verify with Device Biometrics", fontWeight = FontWeight.Bold)
            }
          } else {
            Button(
              onClick = {
                if (isSimulatingScan) return@Button
                errorMessage = null
                simulatedScanResult = null
                isSimulatingScan = true
                scope.launch {
                  delay(550L)
                  isSimulatingScan = false
                  simulatedScanResult = "Simulated biometric match confirmed"
                  recordAuthAudit("SIMULATED_BIOMETRIC", true, "Simulated XR biometric verification passed")
                  onUnlocked()
                }
              },
              enabled = !isSimulatingScan,
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("simulate_biometric_verify_button"),
            ) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = if (isSimulatingScan) "Verifying Biometric..." else "Verify Biometric Scan (Simulated)",
                fontWeight = FontWeight.Bold,
              )
            }

            OutlinedButton(
              onClick = {
                if (isSimulatingScan) return@OutlinedButton
                simulatedScanResult = null
                isSimulatingScan = true
                scope.launch {
                  delay(350L)
                  isSimulatingScan = false
                  errorMessage = "Simulated biometric mismatch. Retry scan or enter your Vault PIN."
                  recordAuthAudit("SIMULATED_BIOMETRIC", false, "Simulated biometric mismatch tested")
                }
              },
              enabled = !isSimulatingScan,
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("simulate_biometric_fail_button"),
            ) {
              Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Test Biometric Mismatch")
            }
          }

          if (capability.isAvailable) {
            TextButton(
              onClick = { useSimulatedBiometric = !useSimulatedBiometric },
              modifier = Modifier.height(48.dp).testTag("toggle_simulated_biometric_mode"),
            ) {
              Text(
                if (useSimulatedBiometric) "Use Hardware BiometricPrompt" else "Switch to Simulated XR Scanner",
              )
            }
          }
        }
      }

      if (showSignOut) {
        OutlinedButton(
          onClick = onSignOut,
          shape = RoundedCornerShape(16.dp),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("biometric_sign_out_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Logout,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("Sign Out")
        }
      }
    }
  }
}

@Composable
private fun PinKeypadGrid(
  compact: Boolean,
  enabled: Boolean,
  onDigit: (String) -> Unit,
  onBackspace: () -> Unit,
  onClear: () -> Unit,
) {
  val rows = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
  )
  val buttonHeight = if (compact) 48.dp else 52.dp

  Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    rows.forEach { rowDigits ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        rowDigits.forEach { digit ->
          FilledTonalButton(
            onClick = { onDigit(digit) },
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
              .weight(1f)
              .height(buttonHeight)
              .testTag("pin_key_$digit"),
          ) {
            Text(
              text = digit,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedButton(
        onClick = onClear,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
          .weight(1f)
          .height(buttonHeight)
          .testTag("pin_key_clear"),
      ) {
        Text("Clear", style = MaterialTheme.typography.labelLarge)
      }
      FilledTonalButton(
        onClick = { onDigit("0") },
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
          .weight(1f)
          .height(buttonHeight)
          .testTag("pin_key_0"),
      ) {
        Text("0", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }
      OutlinedButton(
        onClick = onBackspace,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
          .weight(1f)
          .height(buttonHeight)
          .testTag("pin_key_backspace"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.Backspace,
          contentDescription = "Delete PIN digit",
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
private fun SimulatedBiometricScannerVisual(
  isScanning: Boolean,
  isSimulatedMode: Boolean,
  compact: Boolean,
) {
  val transition = rememberInfiniteTransition(label = "bio_scanner_pulse")
  val pulse by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = if (isScanning) 700 else 2200, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "bio_ring_pulse",
  )

  val ringColor = if (isSimulatedMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
  val containerSize = if (compact) 84.dp else 104.dp

  Box(
    modifier = Modifier.size(containerSize),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val maxR = size.minDimension / 2f
      drawCircle(
        color = ringColor.copy(alpha = 0.25f),
        radius = maxR * 0.9f,
        center = center,
        style = Stroke(width = 2.dp.toPx()),
      )
      drawCircle(
        color = ringColor.copy(alpha = (1f - pulse) * 0.65f),
        radius = maxR * (0.45f + pulse * 0.50f),
        center = center,
        style = Stroke(width = 2.5.dp.toPx()),
      )
    }
    Surface(
      shape = CircleShape,
      color = ringColor.copy(alpha = 0.16f),
      modifier = Modifier.size(if (compact) 54.dp else 64.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = Icons.Rounded.Fingerprint,
          contentDescription = "Biometric scanner",
          tint = ringColor,
          modifier = Modifier.size(if (compact) 30.dp else 36.dp),
        )
      }
    }
  }
}
