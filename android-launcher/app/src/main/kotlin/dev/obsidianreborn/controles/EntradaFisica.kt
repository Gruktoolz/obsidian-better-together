package dev.obsidianreborn.controles

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Obsidian (entrada-fisica): el lanzador y el editor del HUD personalizado con mando y teclado.
 * Compose mueve el foco con la cruceta, las flechas, el stick (Android lo convierte en cruceta) y
 * Tab, y pulsa con Enter o el centro de la cruceta. El mando se traduce a eso, igual en todas las
 * pantallas: A pulsa, B vuelve, LB y RB van al elemento anterior y al siguiente, Start pulsa.
 */
object EntradaFisica {
    fun traducir(e: KeyEvent): KeyEvent = MapaFisico.traducir(e)

    /** Dispositivos físicos que Android ve ahora mismo: el menú y la barra lo muestran con etiquetas. */
    data class Dispositivos(val mando: Boolean, val teclado: Boolean, val raton: Boolean) {
        val hayAlguno: Boolean get() = mando || teclado || raton

        @Composable
        fun etiquetas() {
            if (mando) Chip(Traduccion.t("Mando"), Obs.Verde)
            if (teclado) Chip(Traduccion.t("Teclado"), Obs.Lila)
            if (raton) Chip(Traduccion.t("Ratón"), Color(0xFF6CA6FF))
            if (!hayAlguno) Chip(Traduccion.t("Solo táctil"), TxSuave)
        }
    }

    /** Lo que hay conectado ahora mismo, contado una sola vez (el juego, el precalentamiento y este editor usan lo mismo). */
    data class Escaneo(val mando: Boolean, val teclado: Boolean, val raton: Boolean, val detalle: String)

    /**
     * Un dispositivo que el jugador conectó. No cuentan los virtuales (el teclado en pantalla) ni los apagados, y
     * desde Android 10 solo los externos (USB, Bluetooth): la pantalla táctil, el lector de huellas, los botones y
     * los gatillos de juego del propio teléfono son internos y se anotaban como teclado, ratón o mando, de modo que
     * aparecían las teclas de PC o los botones del mando sin tener nada conectado.
     */
    private fun conectado(d: InputDevice): Boolean {
        if (d.isVirtual) return false
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1 && !d.isEnabled) return false
        return android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q || d.isExternal
    }

    fun escanear(): Escaneo {
        var mando = false
        var teclado = false
        var raton = false
        val detalle = StringBuilder()
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            if (!conectado(d)) continue
            val fuentes = d.sources
            fun tiene(mascara: Int) = fuentes and mascara == mascara
            val esTeclado = tiene(InputDevice.SOURCE_KEYBOARD) && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            val esRaton = tiene(InputDevice.SOURCE_MOUSE) || tiene(InputDevice.SOURCE_MOUSE_RELATIVE)
            val esMando = tiene(InputDevice.SOURCE_GAMEPAD) || tiene(InputDevice.SOURCE_JOYSTICK)
            if (!esTeclado && !esRaton && !esMando) continue
            if (esTeclado) teclado = true
            if (esRaton) raton = true
            if (esMando) mando = true
            // Sin nombres (pueden ser personales): solo qué cuenta y los códigos del fabricante.
            detalle.append(if (esMando) "pad" else if (esRaton) "mouse" else "kbd")
                .append("(v=").append(Integer.toHexString(d.vendorId)).append(" p=").append(Integer.toHexString(d.productId)).append(") ")
        }
        return Escaneo(mando, teclado, raton, detalle.toString().trim())
    }

    fun dispositivos(@Suppress("UNUSED_PARAMETER") ctx: Context): Dispositivos =
        escanear().let { Dispositivos(it.mando, it.teclado, it.raton) }
}

/**
 * El marco de selección del editor: verde (#9EE53B), 3 dp, con un velo tenue; sin foco no dibuja
 * nada. Va ANTES del `clickable` del elemento y lo usan todos los botones, pestañas, interruptores y
 * tarjetas del editor y del launcher: donde estés con mando o teclado, siempre se ve igual.
 */
@Composable
fun androidx.compose.ui.Modifier.focoVerde(radio: androidx.compose.ui.unit.Dp = 3.dp): androidx.compose.ui.Modifier {
    var enfocado by remember { mutableStateOf(false) }
    return this.onFocusChanged { enfocado = it.isFocused }
        .drawWithContent {
            drawContent()
            if (enfocado) {
                val verde = androidx.compose.ui.graphics.Color(0xFF9EE53B)
                drawRect(verde.copy(alpha = 0.14f))
                drawRoundRect(verde, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radio.toPx()))
            }
        }
}
