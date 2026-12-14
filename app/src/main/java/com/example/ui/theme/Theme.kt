package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
  primary = ElectricCyan,
  onPrimary = OnElectricCyan,
  primaryContainer = ElectricCyanContainer,
  onPrimaryContainer = ElectricCyan,
  secondary = VaultGold,
  onSecondary = OnVaultGold,
  secondaryContainer = VaultGoldContainer,
  onSecondaryContainer = VaultGold,
  tertiary = EmeraldYield,
  onTertiary = Color(0xFF002116),
  tertiaryContainer = EmeraldContainer,
  onTertiaryContainer = EmeraldYield,
  error = CoralAlert,
  onError = Color(0xFF2B050F),
  errorContainer = CoralContainer,
  onErrorContainer = CoralAlert,
  background = ObsidianVoid,
  onBackground = TextPrimaryDark,
  surface = ObsidianSurface,
  onSurface = TextPrimaryDark,
  surfaceVariant = ObsidianContainer,
  onSurfaceVariant = TextSecondaryDark,
  surfaceContainerLow = ObsidianSurface,
  surfaceContainer = ObsidianContainer,
  surfaceContainerHigh = ObsidianContainerHigh,
  outline = ObsidianOutline,
)

private val LightColorScheme = lightColorScheme(
  primary = DeepAzurePrimary,
  onPrimary = Color.White,
  primaryContainer = DeepAzureContainer,
  onPrimaryContainer = DeepAzurePrimary,
  secondary = AmberGoldDark,
  onSecondary = Color.White,
  secondaryContainer = AmberGoldContainer,
  onSecondaryContainer = AmberGoldDark,
  tertiary = EmeraldYield,
  onTertiary = Color.White,
  error = Color(0xFFDC2626),
  onError = Color.White,
  background = DaylightBackground,
  onBackground = TextPrimaryLight,
  surface = DaylightSurface,
  onSurface = TextPrimaryLight,
  surfaceVariant = DaylightContainer,
  onSurfaceVariant = TextSecondaryLight,
  surfaceContainerLow = DaylightSurface,
  surfaceContainer = DaylightContainer,
  surfaceContainerHigh = DaylightContainerHigh,
  outline = DaylightOutline,
)

val OistarsShapes = Shapes(
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(20.dp),
  large = RoundedCornerShape(28.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun OistarsXrTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  MaterialTheme(
    colorScheme = colorScheme,
    typography = OistarsTypography,
    shapes = OistarsShapes,
    content = content,
  )
}
