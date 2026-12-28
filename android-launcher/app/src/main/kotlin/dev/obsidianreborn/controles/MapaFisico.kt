package dev.obsidianreborn.controles

import android.content.Context
import android.view.KeyEvent

/**
 * Obsidian (entrada-fisica): qué tecla o botón physical activa cada acción del editor del HUD.
 * Las preferencias son del lanzador, así que el editor y el juego leen el mismo mapa. Lo que no sea
 * movement se puede reasignar; el movimiento sigue siendo flechas, cruceta o stick del mando.
 */
object MapaFisico {
    data class Accion(val id: String, val etiqueta: String, val codigo: Int, val meta: Int = 0)
    data class Asignacion(val codigo: Int, val meta: Int)

    val acciones = listOf(
        Accion("siguiente", "Siguiente control", KeyEvent.KEYCODE_BUTTON_R1),
        Accion("anterior", "Control anterior", KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON),
        Accion("opciones", "Opciones del control", KeyEvent.KEYCODE_BUTTON_A),
        Accion("deshacer", "Deshacer", KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON),
        Accion("rapido", "Más rápido", KeyEvent.KEYCODE_SHIFT_LEFT),
        Accion("tamano_mas", "Aumentar tamaño", KeyEvent.KEYCODE_BUTTON_R2),
        Accion("tamano_menos", "Reducir tamaño", KeyEvent.KEYCODE_BUTTON_L2),
        Accion("salir", "Salir", KeyEvent.KEYCODE_BUTTON_B),
    )

    private const val PREFS = "controles"
    private const val CLAVE = "mapa_fisico"
    private var ctx: Context? = null
    private val asignaciones = LinkedHashMap<String, Asignacion>()

    fun instalar(contexto: Context) {
        ctx = contexto.applicationContext
        cargar()
    }

    private fun valor(a: Accion) = asignaciones[a.id] ?: Asignacion(a.codigo, a.meta)

    private fun codigoTexto(codigo: Int, meta: Int) = "$codigo:$meta"

    private fun cargar() {
        asignaciones.clear()
        val guardado = ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString(CLAVE, null).orEmpty()
        for (parte in guardado.split(',')) {
            val campos = parte.split(':')
            if (campos.size == 3) {
                val id = campos[0]
                val codigo = campos[1].toIntOrNull()
                val meta = campos[2].toIntOrNull()
                if (acciones.any { it.id == id } && codigo != null && meta != null) asignaciones[id] = Asignacion(codigo, meta)
            }
        }
    }

    private fun guardar() {
        val texto = acciones.joinToString(",") { a ->
            val v = valor(a)
            codigoTexto(v.codigo, v.meta).let { "${a.id}:$it" }
        }
        ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString(CLAVE, texto)?.apply()
    }

    fun capturar(id: String, codigo: Int, meta: Int) {
        val a = acciones.firstOrNull { it.id == id } ?: return
        asignaciones[a.id] = Asignacion(codigo, meta and (KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or
            KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON))
        guardar()
    }

    fun restablecer() {
        asignaciones.clear()
        guardar()
    }

    fun codigo(id: String): Int = acciones.firstOrNull { it.id == id }?.let { valor(it).codigo } ?: -1

    fun meta(id: String): Int = acciones.firstOrNull { it.id == id }?.let { valor(it).meta } ?: 0

    /** Nombre corto del botón asignado, ya traducido al idioma del editor. */
    fun nombre(id: String): String {
        val v = acciones.firstOrNull { it.id == id }?.let { valor(it) } ?: return Traduccion.t("Ninguna")
        val base = when (v.codigo) {
            KeyEvent.KEYCODE_TAB -> "Tab"
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> Traduccion.t("Mayús")
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> "Ctrl"
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "Enter"
            KeyEvent.KEYCODE_ESCAPE -> "Esc"
            KeyEvent.KEYCODE_DPAD_LEFT -> Traduccion.t("Izquierda")
            KeyEvent.KEYCODE_DPAD_RIGHT -> Traduccion.t("Derecha")
            KeyEvent.KEYCODE_DPAD_UP -> Traduccion.t("Arriba")
            KeyEvent.KEYCODE_DPAD_DOWN -> Traduccion.t("Abajo")
            KeyEvent.KEYCODE_BUTTON_A -> "A"
            KeyEvent.KEYCODE_BUTTON_B -> "B"
            KeyEvent.KEYCODE_BUTTON_X -> "X"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y"
            KeyEvent.KEYCODE_BUTTON_L1 -> "LB"
            KeyEvent.KEYCODE_BUTTON_R1 -> "RB"
            KeyEvent.KEYCODE_BUTTON_L2 -> "LT"
            KeyEvent.KEYCODE_BUTTON_R2 -> "RT"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
            KeyEvent.KEYCODE_BUTTON_START -> "Start"
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> "+"
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> "−"
            else -> KeyEvent.keyCodeToString(v.codigo).removePrefix("KEYCODE_").replace('_', ' ')
        }
        // Un botón del mando no lleva modificador: el Mayús/Ctrl solo existe en la traducción a
        // teclas de Compose. Mostrarlo en el botón confundiría al jugador.
        val esBotonMando = v.codigo in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE
        val modificador = if (esBotonMando) "" else when {
            v.meta and KeyEvent.META_CTRL_ON != 0 -> "Ctrl+"
            v.meta and KeyEvent.META_SHIFT_ON != 0 -> Traduccion.t("Mayús") + "+"
            else -> ""
        }
        return modificador + base
    }

    /**
     * El mando llega como teclado a Compose. Lo que el jugador asignó a cada acción se convierte
     * en la tecla que Compose ya entiende: Tab, Shift+Tab, Enter, Esc, Z... Así el mapa es real
     * también en el launcher, no solo en la barra de ayuda.
     */
    fun traducir(e: KeyEvent): KeyEvent {
        var codigo = e.keyCode
        var modificadores = e.metaState
        when (codigo) {
            codigo("siguiente") -> { codigo = KeyEvent.KEYCODE_TAB; modificadores = meta(id = "siguiente") }
            codigo("anterior") -> { codigo = KeyEvent.KEYCODE_TAB; modificadores = meta(id = "anterior") }
            codigo("opciones") -> { codigo = KeyEvent.KEYCODE_DPAD_CENTER; modificadores = 0 }
            codigo("salir") -> { codigo = KeyEvent.KEYCODE_BACK; modificadores = 0 }
            codigo("deshacer") -> { codigo = KeyEvent.KEYCODE_Z; modificadores = meta(id = "deshacer") }
            KeyEvent.KEYCODE_BUTTON_START -> { codigo = KeyEvent.KEYCODE_DPAD_CENTER; modificadores = 0 }
            else -> return e
        }
        if (codigo == e.keyCode && modificadores == e.metaState) return e
        return KeyEvent(e.downTime, e.eventTime, e.action, codigo, e.repeatCount, modificadores,
            e.deviceId, e.scanCode, e.flags, e.source)
    }
}
