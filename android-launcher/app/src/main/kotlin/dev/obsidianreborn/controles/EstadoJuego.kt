package dev.obsidianreborn.controles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Algo elegido para colocar: una ranura de la hotbar o una casilla de una rueda. */
data class Fuente(val tipo: String, val radial: String?, val idx: Int)

/** Un objeto en una ranura de la hotbar del juego: id del icono (sin "minecraft:") y cantidad. */
data class ObjetoHotbar(val icono: String, val cantidad: Int = 1)

/**
 * La hotbar del prototipo es un ESPEJO de la del juego: pinta lo que el juego dice que hay en las 9 ranuras y cuál está elegida,
 * y al tocar una ranura manda "elegir ranura N" al juego. Hoy los datos son de ejemplo (`Simulado`); el enchufe real es el canal de
 * control del juego: `inventory` (hotbar + ranura elegida) para leer y `select N` para elegir (ver LEEME.md).
 */
object EstadoJuego {
    var seleccionada by mutableIntStateOf(0)
    /** Qué hace tocar una casilla del inventario (ver MODOS_INV). Cada vez que se abre un inventario vuelve a "tomar". */
    var modoInv by mutableStateOf("tomar")
    /** Lo pone la pantalla de juego: ¿se está mostrando el inventario? (para saber cuándo un toque a una casilla gasta un modo de "una vez"). */
    var enInventario = false
    /** Rueda donde se están guardando objetos (toca la rueda y luego tus objetos). */
    var destino by mutableStateOf<String?>(null)
    /** Objeto o casilla elegidos para colocar (toca el objeto y luego una casilla de la rueda). */
    var pendiente by mutableStateOf<Fuente?>(null)
    var objetos by mutableStateOf<List<ObjetoHotbar?>>(
        listOf(ObjetoHotbar("diamond_sword"), ObjetoHotbar("diamond_pickaxe"), ObjetoHotbar("golden_apple", 5), ObjetoHotbar("b_cobblestone", 64),
            ObjetoHotbar("bow"), ObjetoHotbar("arrow", 32), null, ObjetoHotbar("water_bucket"), ObjetoHotbar("cooked_beef", 12)))
    /** Lo llama el control al tocar la ranura i (0..8): refleja la elección y la envía al juego. */
    fun elegir(i: Int) { seleccionada = i.coerceIn(0, 8) }
}
