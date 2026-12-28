package dev.obsidian.uikit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Tema oficial Obsidian (Better Together) - Green x Purple (Solo Tema Oscuro)
 * Verde (#63C94B) para interacción, acción primaria, botones y controles activos.
 * Morado (#8549E8) para identidad, acentos secundarios, marca e ilustraciones.
 */
private val DarkColors = darkColorScheme(
  primary = ObsidianColors.Action,
  onPrimary = ObsidianColors.ActionText,
  primaryContainer = ObsidianColors.Raised,
  onPrimaryContainer = ObsidianColors.Text,
  secondary = ObsidianColors.Brand,
  onSecondary = ObsidianColors.ActionText,
  background = ObsidianColors.Background,
  onBackground = ObsidianColors.Text,
  surface = ObsidianColors.Panel,
  onSurface = ObsidianColors.Text,
  surfaceVariant = ObsidianColors.Raised,
  onSurfaceVariant = ObsidianColors.Muted,
  outline = ObsidianColors.Outline,
  error = ObsidianColors.Danger,
  onError = Color.White,
)

/**
 * Tipografía limpia para móvil: Bricolage Grotesque en títulos y Geist en lectura y controles.
 */
val ObsidianTypography = Typography(
  displayLarge = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Normal, fontSize = 57.sp, lineHeight = 64.sp),
  displayMedium = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Normal, fontSize = 45.sp, lineHeight = 52.sp),
  displaySmall = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Normal, fontSize = 36.sp, lineHeight = 44.sp),
  headlineLarge = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp),
  headlineMedium = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp),
  headlineSmall = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
  titleLarge = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
  titleMedium = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
  titleSmall = TextStyle(fontFamily = ObsidianType.Display, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
  bodyLarge = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
  bodyMedium = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
  bodySmall = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
  labelLarge = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
  labelMedium = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
  labelSmall = TextStyle(fontFamily = ObsidianType.Ui, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
)

@Composable
fun ObsidianTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = DarkColors,
    typography = ObsidianTypography,
    content = content,
  )
}

@Composable
fun ObsidianTheme(@Suppress("UNUSED_PARAMETER") darkTheme: Boolean, content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = DarkColors,
    typography = ObsidianTypography,
    content = content,
  )
}
