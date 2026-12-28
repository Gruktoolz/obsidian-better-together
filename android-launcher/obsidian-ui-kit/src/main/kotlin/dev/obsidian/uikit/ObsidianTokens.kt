package dev.obsidian.uikit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.R as ObsidianKitR

/**
 * Tokens oficiales de Obsidian (Better Together) para Jetpack Compose.
 * Paleta Piedra cálida + blanco hueso + verde esmeralda con tipografía limpia móvil.
 */
object ObsidianColors {
    // Fondos y superficies (piedra cálida sin negro puro ni morado)
    val Background = Color(0xFF171412)
    val Panel = Color(0xFF231F1D)
    val Raised = Color(0xFF302B27)
    val Outline = Color(0xFF4A433D)
    val OutlineSubtle = Color(0xFF332D29)
    val Text = Color(0xFFFAF7F2)
    val Muted = Color(0xFFB5ABA2)

    // Verde esmeralda para acción principal (JUGAR) y confirmaciones
    val Action = Color(0xFF34C759)
    val ActionActive = Color(0xFF52D973)
    val ActionDark = Color(0xFF249A42)
    val ActionPressed = Color(0xFF28A748)
    val ActionText = Color(0xFF12100E)
    val Selection = Color(0xFFFFFFFF)

    // Acentos marfil / blanco hueso
    val Brand = Color(0xFFF2ECE4)
    val BrandSecondary = Color(0xFFD6CEC4)
    val BrandGlow = Color(0x28FAF7F2)

    // Semánticos de estado
    val Info = Color(0xFF5FA8D3)
    val Warning = Color(0xFFF0B44C)
    val Danger = Color(0xFFE05A5A)

    // Compatibilidad en catálogo
    val StatusCompatible = Color(0xFF34C759)
    val StatusPending = Color(0xFFF0B44C)
    val StatusExperimental = Color(0xFFD6CEC4)
    val StatusIncompatible = Color(0xFFE05A5A)
}

object ObsidianMeasures {
    val stroke = 2.dp
    val strokeSubtle = 1.dp
    val corner = 8.dp
    val cornerCard = 14.dp
    val cornerButton = 12.dp

    // Escala de espaciado estándar (4 / 8 / 12 / 16 / 24 / 32 dp)
    val space4 = 4.dp
    val space8 = 8.dp
    val space12 = 12.dp
    val space16 = 16.dp
    val space24 = 24.dp
    val space32 = 32.dp

    // Alturas de interacción táctil
    val minTouch = 48.dp
    val preferredTouch = 56.dp
    val gameControl = 64.dp
}

object ObsidianType {
    val caption = 12.sp
    val body = 14.sp
    val main = 16.sp
    val section = 20.sp
    val heading = 24.sp

    val Display = FontFamily(
        Font(ObsidianKitR.font.bricolage_grotesque_regular, FontWeight.Normal),
        Font(ObsidianKitR.font.bricolage_grotesque_medium, FontWeight.Medium),
        Font(ObsidianKitR.font.bricolage_grotesque_semibold, FontWeight.SemiBold),
        Font(ObsidianKitR.font.bricolage_grotesque_bold, FontWeight.Bold),
    )

    val Ui = FontFamily(
        Font(ObsidianKitR.font.geist_regular, FontWeight.Normal),
        Font(ObsidianKitR.font.geist_medium, FontWeight.Medium),
        Font(ObsidianKitR.font.geist_semibold, FontWeight.SemiBold),
    )

    // Alias compatibles para eliminar textos pixelados en toda la interfaz
    val MinecraftThin = Ui
    val Minecraft = Display
}
