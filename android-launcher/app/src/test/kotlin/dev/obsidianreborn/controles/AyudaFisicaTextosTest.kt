package dev.obsidianreborn.controles

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** La barra de ayuda del editor se ve igual en español y en inglés, sin palabras sueltas sin traducir. */
class AyudaFisicaTextosTest {
    private val teclas = listOf("Tab · LB/RB", "Flechas · WASD", "Joystick · Cruceta", "Mayús", "+/− · LT/RT", "Enter · A", "Ctrl+Z · Y", "Esc · B")
    private val acciones = listOf("Seleccionar", "Mover con teclado", "Mover con mando", "Más rápido", "Tamaño", "Opciones", "Deshacer", "Salir")
    private val visuales = listOf("Mando", "Teclado", "Ratón", "Solo táctil", "Movimiento (siempre disponible)", "Asignaciones", "Capturar", "Pulsa...", "Restablecer", "Listo")

    @After
    fun restaurar() {
        Traduccion.espanol = true
    }

    @Test
    fun enEspanolSeVenLosTextosDelCodigo() {
        Traduccion.espanol = true
        (teclas + acciones + visuales).forEach { assertEquals(it, Traduccion.t(it)) }
    }

    @Test
    fun enInglesTodoEstaTraducido() {
        Traduccion.espanol = false
        val esperado = mapOf(
            "Seleccionar" to "Select", "Mover con teclado" to "Move with keyboard", "Mover con mando" to "Move with gamepad",
            "Mayús" to "Shift", "Más rápido" to "Faster", "Tamaño" to "Size", "Opciones" to "Options",
            "Deshacer" to "Undo", "Salir" to "Exit",
            "Flechas · WASD" to "Arrows · WASD", "Joystick · Cruceta" to "Joystick · D-pad",
            "Mando" to "Gamepad", "Teclado" to "Keyboard", "Ratón" to "Mouse", "Solo táctil" to "Touch only",
            "Movimiento (siempre disponible)" to "Movement (always available)", "Asignaciones" to "Assignments",
            "Capturar" to "Capture", "Pulsa..." to "Press...", "Restablecer" to "Reset", "Listo" to "Done",
        )
        esperado.forEach { (es, en) -> assertEquals(en, Traduccion.t(es)) }
        // Las teclas y sus combinaciones son iguales en los dos idiomas.
        listOf("Tab · LB/RB", "+/− · LT/RT", "Enter · A", "Ctrl+Z · Y", "Esc · B").forEach { assertEquals(it, Traduccion.t(it)) }
        // «Mayús+LB» se traduce pieza a pieza, no como cadena desconocida.
        assertEquals("Shift+LB · RT", Traduccion.tClave("Mayús+LB · RT"))
    }

    @Test
    fun laBarraNoMuestraPalabrasEnEspanolCuandoElIdiomaEsIngles() {
        Traduccion.espanol = false
        val barra = (teclas + acciones).joinToString(" ") { Traduccion.t(it) }
        acciones.forEach { assertFalse("Falta traducir «$it»", barra.contains(it, ignoreCase = true)) }
        assertFalse(barra.contains("rápido", ignoreCase = true))
    }
}
