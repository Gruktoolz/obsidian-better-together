package dev.obsidianreborn.controles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Identidad Obsidian (la del launcher): obsidiana violeta, cristal, acento verde XP y oro Minecraft. */
object Obs {
    val Fondo = Color(0xFF110C1A)
    val Panel = Color(0xFF1B1428)
    val PanelAlto = Color(0xFF2A2140)
    val Violeta = Color(0xFF9B6BFF)
    val Lila = Color(0xFFD9C8FF)
    val Verde = Color(0xFF9EE53B)
    val Oro = Color(0xFFFFD54F)
    val Texto = Color(0xFFF4EEFF)
    val TextoSuave = Color(0xFFB9AAD6)
    val Escena = Brush.verticalGradient(listOf(Color(0xFF0B0812), Color(0xFF1C1431)))
}

val EsquemaObs = darkColorScheme(
    primary = Obs.Violeta, onPrimary = Color.White,
    secondary = Obs.Verde, onSecondary = Color.Black,
    background = Obs.Fondo, onBackground = Obs.Texto,
    surface = Obs.Panel, onSurface = Obs.Texto,
    surfaceVariant = Obs.PanelAlto, onSurfaceVariant = Obs.Lila,
    outline = Obs.Lila,
)
val FormasObs = Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(3.dp), large = RoundedCornerShape(4.dp),
)

/** Gris de las pistas y descripciones: neutro, como el texto secundario de Minecraft (el violeta desentonaba con los paneles grises). */
val TxSuave = Color(0xFFB4B4B4)

/** Accesibilidad global: texto grande y alto contraste (se guardan luego con los ajustes). */
object Acc {
    var sonidos = true                 // ¿suenan los controles? (se guarda en el archivo `sin_sonidos` de la carpeta de controles)
    var guardarSonidos: (Boolean) -> Unit = {}
    var superposicion = false          // abierto sobre el juego: la ventana es translúcida y no se pinta captura de fondo
    var inventarioInicial = false      // abrir viendo los controles del inventario
    var textoGrande by androidx.compose.runtime.mutableStateOf(false)
    var altoContraste by androidx.compose.runtime.mutableStateOf(false)
    var ranuraElegida by androidx.compose.runtime.mutableStateOf(-1)   // ranura de hotbar en edición
    var abrirTeclado = false   // solo depuración
    var editando by androidx.compose.runtime.mutableStateOf(false)
    val escala get() = if (textoGrande) 1.35f else 1f
}

/** Fuentes de Minecraft Bedrock (extraídas de la instalación del dueño): Mojangles para todo y Seven Pixel Perfect Bold para el negrita. */
val FuenteObs = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(idFuente("mojangles"), androidx.compose.ui.text.font.FontWeight.Normal),
    androidx.compose.ui.text.font.Font(idFuente("minecraft_seven_bold"), androidx.compose.ui.text.font.FontWeight.Bold),
)

/**
 * La misma fuente sirve en la app de pruebas (su R) y dentro del lanzador (el R del lanzador): se busca por nombre en el R que exista.
 * Los nombres van escritos tal cual para que el compresor de recursos del lanzador no los quite.
 */
private fun idFuente(nombre: String): Int =
    listOf("dev.obsidianreborn.controles.R", "dev.obsidianreborn.android.R").firstNotNullOfOrNull { r ->
        runCatching { Class.forName("$r\$font").getField(nombre).getInt(null) }.getOrNull()
    } ?: 0
