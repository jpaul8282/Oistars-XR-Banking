package com.example.auth

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class BiometricCapability(val label: String, val isAvailable: Boolean) {
  READY("Biometric & Device Lock Active", true),
  NONE_ENROLLED("No Biometrics or Screen Lock Enrolled", false),
  NO_HARDWARE("Biometric Hardware Unavailable", false),
  UNAVAILABLE("Biometric Service Unavailable", false),
}

object BiometricAuthManager {

  fun allowedAuthenticators(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      BIOMETRIC_STRONG or DEVICE_CREDENTIAL
    } else {
      BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    }

  fun checkCapability(context: Context): BiometricCapability {
    val manager = BiometricManager.from(context)
    return when (manager.canAuthenticate(allowedAuthenticators())) {
      BiometricManager.BIOMETRIC_SUCCESS -> BiometricCapability.READY
      BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricCapability.NONE_ENROLLED
      BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
      BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricCapability.NO_HARDWARE
      else -> BiometricCapability.UNAVAILABLE
    }
  }

  fun authenticate(
    context: Context,
    title: String,
    subtitle: String,
    confirmationRequired: Boolean = true,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
    onCancelled: () -> Unit = {},
  ) {
    val activity = context.findActivity() as? FragmentActivity
    if (activity == null) {
      onError("Biometric authentication requires an active FragmentActivity window.")
      return
    }

    val capability = checkCapability(context)
    if (!capability.isAvailable) {
      onError(capability.label)
      return
    }

    val executor = ContextCompat.getMainExecutor(activity)
    val callback = object : BiometricPrompt.AuthenticationCallback() {
      override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
        super.onAuthenticationSucceeded(result)
        onSuccess()
      }

      override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
        super.onAuthenticationError(errorCode, errString)
        if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
          errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
          errorCode == BiometricPrompt.ERROR_CANCELED
        ) {
          onCancelled()
        } else {
          onError(errString.toString().ifBlank { "Biometric verification failed ($errorCode)." })
        }
      }

      override fun onAuthenticationFailed() {
        super.onAuthenticationFailed()
        // BiometricPrompt stays open for retry; no destructive state transition needed here.
      }
    }

    val prompt = BiometricPrompt(activity, executor, callback)
    val promptInfo = BiometricPrompt.PromptInfo.Builder()
      .setTitle(title)
      .setSubtitle(subtitle)
      .setAllowedAuthenticators(allowedAuthenticators())
      .setConfirmationRequired(confirmationRequired)
      .build()

    prompt.authenticate(promptInfo)
  }
}
