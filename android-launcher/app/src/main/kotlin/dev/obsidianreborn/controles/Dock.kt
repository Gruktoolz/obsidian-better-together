package dev.obsidianreborn.controles

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/** Casilla de una rueda desplegada en el inventario. idx = -1: la cabecera (nombre); idx = nº de casillas: el "+" para añadir otra. */
class CasillaDock(val radial: String, val idx: Int, val rect: Rect)

/** Ruedas que sirven como ampliación del inventario rápido: las independientes que guardan objetos o ranuras. */
fun radialesDock(p: Perfil) = p.controles.filter { r -> r.tipo == "radial" && !r.vinculada && r.sectores.any { it.accion == "equipar" || it.accion?.startsWith("hotbar_") == true } }

/** Colocación de las ruedas desplegadas: a la derecha, de derecha a izquierda; en dos columnas si tienen muchas casillas. */
fun geoDock(p: Perfil, w: Float, h: Float): List<CasillaDock> {
    val l = 0.08f * h; val gap = l * 0.12f
    val out = mutableListOf<CasillaDock>()
    var xDer = w * 0.97f
    for (r in radialesDock(p).take(3)) {
        val n = r.sectores.size; val total = n + (if (n < 9) 1 else 0)
        val cols = if (total > 6) 2 else 1
        val bloque = cols * (l + gap) - gap
        val ancho = maxOf(bloque, l * 2.2f)
        val xIzq = xDer - ancho; val y0 = 0.30f * h
        out += CasillaDock(r.id, -1, Rect(xIzq, y0, xDer, y0 + l * 0.55f))
        val gx0 = xIzq + (ancho - bloque) / 2
        for (i in 0 until total) {
            val x = gx0 + (i % cols) * (l + gap); val y = y0 + l * 0.55f + gap * 2 + (i / cols) * (l + gap)
            out += CasillaDock(r.id, i, Rect(x, y, x + l, y + l))
        }
        xDer = xIzq - l * 0.7f
    }
    return out
}
fun hitDock(p: Perfil, o: Offset, w: Float, h: Float): CasillaDock? = geoDock(p, w, h).firstOrNull { it.rect.contains(o) }
