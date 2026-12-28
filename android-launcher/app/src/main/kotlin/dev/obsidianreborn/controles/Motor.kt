package dev.obsidianreborn.controles

import android.os.SystemClock
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

class Toque(val c: Control, val inicio: Offset) {
    var pos = inicio
    var centro = inicio
    var ultimo = inicio
    val teclas = mutableSetOf<String>()
    var sector = -1
    var corria = false
    var bloquea = false   // joystick: el dedo está sobre la marca de correr automático
}

/** Estado visual de un control mientras se toca. */
data class Vivo(val activo: Boolean = false, val centro: Offset = Offset.Zero, val pos: Offset = Offset.Zero, val sector: Int = -1)

/** Geometría de la hotbar: (esquina superior-izquierda, ancho, alto, lado de cada ranura). */
/** El botón es inteligente: saltar, agacharse, correr, golpear, usar y una tecla suelta se mantienen mientras se toca el botón (un toque es una pulsación corta; mantener sigue: volar o nadar hacia arriba, minar, colocar sin parar). Inventario, chat, pausa, perspectiva, la hotbar, un mensaje o una combinación son un solo pulso. Igual que en el juego (`es_sostenida`). */
fun esSostenida(accion: String?): Boolean {
    if (accion == null || '+' in accion || accion.startsWith("msg:") || accion.startsWith("hotbar_")) return false
    return accion !in setOf("inventario", "chat", "comando", "perspectiva", "pausa", "ocultar_hud", "f3", "mano2", "soltar", "clic_central")
}

fun geoHotbar(c: Control, w: Float, h: Float): List<Float> {
    val s = c.tam * h
    val largo = s * 9
    val ancho = if (c.vertical) s else largo
    val alto = if (c.vertical) largo else s
    return listOf(c.x * w - ancho / 2, c.y * h - alto / 2, ancho, alto, s)
}
/** Ranura (0..8) bajo el punto, o -1. */
fun slotDe(c: Control, o: Offset, w: Float, h: Float): Int {
    val (x0, y0, an, al, s) = geoHotbar(c, w, h)
    if (o.x < x0 || o.x > x0 + an || o.y < y0 || o.y > y0 + al) return -1
    return (((if (c.vertical) o.y - y0 else o.x - x0) / s).toInt()).coerceIn(0, 8)
}
private operator fun List<Float>.component5() = this[4]

/** Geometría del selector de modos: izquierda los que se quedan, derecha los de "una vez" (cada grupo en su columna). */
fun geoModos(c: Control, w: Float, h: Float): List<androidx.compose.ui.geometry.Rect> {
    val l = c.tam * h; val gap = l * 0.12f
    val izq = MODOS_INV.filter { !it.unaVez }; val der = MODOS_INV.filter { it.unaVez }
    val filas = maxOf(izq.size, der.size)
    val ancho = 2 * l + gap; val total = filas * l + (filas - 1) * gap
    val x0 = c.x * w - ancho / 2; val y0 = c.y * h - total / 2
    return MODOS_INV.map { m -> val col = if (m.unaVez) 1 else 0; val fila = (if (m.unaVez) der else izq).indexOf(m)
        androidx.compose.ui.geometry.Rect(x0 + col * (l + gap), y0 + fila * (l + gap), x0 + col * (l + gap) + l, y0 + fila * (l + gap) + l) }
}
fun modoDe(c: Control, o: Offset, w: Float, h: Float): Int = geoModos(c, w, h).indexOfFirst { it.contains(o) }

fun hit(p: Perfil, o: Offset, w: Float, h: Float, jugar: Boolean = false): Control? {
    var cam: Control? = null
    for (c in p.controles.asReversed()) {
        if (c.tipo == "hotbar") { if (slotDe(c, o, w, h) >= 0) return c }
        else if (c.tipo == "modos") { if (modoDe(c, o, w, h) >= 0) return c }
        else if (c.tipo == "camara") {
            if (cam == null && abs(o.x - c.x * w) <= c.ancho * w / 2 && abs(o.y - c.y * h) <= c.alto * h / 2) cam = c
        } else {
            val r = c.tam * h / 2 * (if (jugar && c.tipo == "joystick" && c.flotante) 1.2f else 1f)
            val dx = abs(o.x - c.x * w); val dy = abs(o.y - c.y * h)
            // los botones son cuadrados: se tocan en todo su cuadro (esquinas incluidas) y con un margen pequeño, para que la cámara nunca les gane
            val dentro = if (c.tipo == "joystick") hypot(dx, dy) <= r else (dx <= r * 1.05f && dy <= r * 1.05f)
            if (dentro) return c
        }
    }
    return cam
}

class Motor(val salida: SalidaControles, val vivo: SnapshotStateMap<String, Vivo>, val cambiarPerfil: (String) -> Unit) {
    var w = 1f
    var h = 1f
    /** Dedos que están tocando ahora mismo (los lee la pantalla de juego). */
    val toques = HashMap<androidx.compose.ui.input.pointer.PointerId, Toque>()
    private val toggles = mutableSetOf<String>()
    private val ultimoTap = HashMap<String, Long>()
    private val acc = mutableMapOf<String, Accion?>()

    private fun enviar(id: String?, e: Estado) {
        val t = (AccionRegistro.get(id) ?: return).tecla.split("+")
        if (t.size == 1) { salida.tecla(t[0], e); return }
        when (e) {   // combinación: se pulsan en orden y se sueltan al revés
            Estado.Down -> t.forEach { salida.tecla(it, Estado.Down) }
            Estado.Up -> t.reversed().forEach { salida.tecla(it, Estado.Up) }
            Estado.Tap -> { t.forEach { salida.tecla(it, Estado.Down) }; t.reversed().forEach { salida.tecla(it, Estado.Up) } }
        }
    }

    /** Cambia el modo de toque del inventario. "Rápido" mantiene Shift pulsada (así un toque = Shift + clic, instantáneo); al salir del modo se suelta. */
    fun elegirModo(id0: String) {
        val antes = EstadoJuego.modoInv
        val id = if (antes == id0 && MODOS_INV.firstOrNull { it.id == id0 }?.unaVez == true) "tomar" else id0   // tocar otra vez uno de "una vez" lo cancela
        if (antes == id) return
        if (antes == "rapido") salida.tecla("key.keyboard.left.shift", Estado.Up)
        if (id == "rapido") salida.tecla("key.keyboard.left.shift", Estado.Down)
        EstadoJuego.modoInv = id
        salida.nota("inventario: tocar = $id")
        Haptica.tic(); Sonidos.click()
    }

    /** Un toque a una casilla del inventario (llega como toque a la zona libre): gasta el modo de "una vez" y vuelve a "Tomar". */
    private fun usarUnaVez() {
        val m = MODOS_INV.firstOrNull { it.id == EstadoJuego.modoInv }?.takeIf { it.unaVez } ?: return
        when (m.id) {
            "tirar" -> enviar("soltar", Estado.Tap)
            "tirarpila" -> { salida.tecla("key.keyboard.left.control", Estado.Down); enviar("soltar", Estado.Tap); salida.tecla("key.keyboard.left.control", Estado.Up) }
            "mano2" -> enviar("tecla:f", Estado.Tap)
            "iguales" -> enviar("atacar", Estado.Tap)   // el toque ya fue un clic; este es el segundo del doble clic
        }
        salida.nota("inventario: ${m.nombre} (una vez) hecho")
        elegirModo("tomar"); Haptica.fuerte()
    }

    fun down(t: Toque) {
        val c = t.c
        when (c.tipo) {
            "boton", "item" -> when (c.modo) {
                "mantener", "tap" -> { enviar(c.accion, if (esSostenida(c.accion)) Estado.Down else Estado.Tap); vivo[c.id] = Vivo(true) }
                "toggle" -> if (c.id in toggles) { toggles -= c.id; enviar(c.accion, Estado.Up); vivo[c.id] = Vivo(false) }
                else { toggles += c.id; enviar(c.accion, Estado.Down); vivo[c.id] = Vivo(true) }
                "doble" -> {
                    val ahora = SystemClock.uptimeMillis()
                    if (ahora - (ultimoTap[c.id] ?: 0L) < 350) { enviar(c.accion, Estado.Tap); ultimoTap.remove(c.id) }
                    else ultimoTap[c.id] = ahora
                    vivo[c.id] = Vivo(true)
                }
                else -> { enviar(c.accion, Estado.Tap); vivo[c.id] = Vivo(true) }
            }
            "deslizar" -> vivo[c.id] = Vivo(true, t.inicio, t.inicio)
            "joystick" -> {
                if (c.id in bloqueado) { bloqueado -= c.id; enviar("correr", Estado.Up); enviar("adelante", Estado.Up); vivo[c.id] = Vivo(false) }   // un toque nuevo para el correr automático
                t.centro = if (c.flotante) t.inicio else Offset(c.x * w, c.y * h)
                mover(t, t.inicio)
            }
            "radial" -> { t.centro = Offset(c.x * w, c.y * h); vivo[c.id] = Vivo(true, t.centro, t.inicio, -1); Sonidos.radialAbre() }
            "camara" -> vivo[c.id] = Vivo(true)
            "modos" -> { val i = modoDe(c, t.inicio, w, h); if (i >= 0) { elegirModo(MODOS_INV[i].id); vivo[c.id] = Vivo(true, sector = i) } }
            "hotbar" -> { val i = slotDe(c, t.inicio, w, h); if (i >= 0) { enviar("hotbar_${i + 1}", Estado.Tap); EstadoJuego.elegir(i); vivo[c.id] = Vivo(true, sector = i) } }
        }
    }

    fun mover(t: Toque, p: Offset) {
        val c = t.c
        t.pos = p
        when (c.tipo) {
            "joystick" -> {
                val r = c.tam * h / 2
                val d = p - t.centro
                val dx = d.x / r; val dy = d.y / r
                val zm = c.zonaMuerta
                val nuevo = mutableSetOf<String>()
                if (dy < -zm) nuevo += "adelante"; if (dy > zm) nuevo += "atras"
                if (dx < -zm) nuevo += "izq"; if (dx > zm) nuevo += "der"
                if (c.correr && hypot(dx, dy) >= c.zonaCorrer && "adelante" in nuevo) nuevo += "correr"
                // zona generosa de bloqueo: basta con llegar a la altura de la perilla congelada, dentro de un carril vertical del ancho del joystick
                val antesBloq = t.bloquea
                t.bloquea = c.correr && c.correrAuto && (t.centro.y - p.y) >= c.alturaAuto * r * 0.92f && abs(p.x - t.centro.x) <= r
                if (t.bloquea && !antesBloq) Haptica.fuerte()
                val corre = "correr" in nuevo
                if (corre && !t.corria) Haptica.tic()
                t.corria = corre
                for (k in t.teclas - nuevo) enviar(k, Estado.Up)
                for (k in nuevo - t.teclas) enviar(k, Estado.Down)
                t.teclas.clear(); t.teclas.addAll(nuevo)
                val len = hypot(d.x, d.y)
                val vis = if (t.bloquea) t.centro + Offset(0f, -c.alturaAuto * r) else if (len > r) t.centro + d * (r / len) else p
                vivo[c.id] = Vivo(true, t.centro, vis)
            }
            "radial" -> {
                val d = p - t.centro
                val r = c.tam * h / 2
                val n = c.sectores.size
                val antes = t.sector
                val nuevo = if (n > 0 && hypot(d.x, d.y) > r * 0.6f) {
                    var ang = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat() + 90f
                    ang = ((ang % 360f) + 360f) % 360f
                    (ang / (360f / n)).roundToInt() % n
                } else -1
                // volver al centro después de haber estado sobre una opción = CANCELAR (-2): al soltar no pasa nada
                t.sector = if (nuevo >= 0) nuevo else if (antes != -1) -2 else -1
                if (t.sector != antes && t.sector >= 0) Sonidos.radialCambia()
                if (t.sector == -2 && antes != -2) Haptica.tic()
                vivo[c.id] = Vivo(true, t.centro, p, t.sector)
            }
            "camara" -> {
                val d = p - t.ultimo
                t.ultimo = p
                if (d.x != 0f || d.y != 0f) salida.mirar(d.x * c.sensibilidad, d.y * c.sensibilidad)
            }
            "deslizar" -> vivo[c.id] = Vivo(true, t.inicio, p)
        }
        // «Permitir rotación de cámara»: el dedo que sostiene cualquier control (botón, objeto, gestos, rueda, hotbar) también gira la cámara,
        // por su cuenta y sin quitarle el dedo a la cámara libre (golpear, saltar y mirar a la vez).
        if (c.girar && permiteGirar(c.tipo)) {
            val d = p - t.ultimo
            t.ultimo = p
            if (d.x != 0f || d.y != 0f) salida.mirar(d.x, d.y)
        }
    }

    fun soltar(t: Toque) {
        val c = t.c
        when (c.tipo) {
            "hotbar" -> vivo[c.id] = Vivo(false, sector = vivo[c.id]?.sector ?: 0)
            "boton", "item" -> {
                if ((c.modo == "mantener" || c.modo == "tap") && esSostenida(c.accion)) enviar(c.accion, Estado.Up)
                vivo[c.id] = Vivo(c.id in toggles)
            }
            "deslizar" -> {
                val d = t.pos - t.inicio
                if (hypot(d.x, d.y) < 0.35f * c.tam * h) enviar(c.accion, Estado.Tap)
                else {
                    val dir = if (abs(d.x) > abs(d.y)) (if (d.x > 0) "der" else "izq") else (if (d.y > 0) "abajo" else "arriba")
                    enviar(c.dirs[dir], Estado.Tap)
                }
                vivo[c.id] = Vivo(false)
            }
            "joystick" -> {
                if (t.bloquea && c.correrAuto) {   // soltó sobre la marca: se queda corriendo hasta el siguiente toque
                    for (k in t.teclas - setOf("adelante", "correr")) enviar(k, Estado.Up)
                    for (k in setOf("adelante", "correr") - t.teclas) enviar(k, Estado.Down)
                    t.teclas.clear(); bloqueado += c.id; vivo[c.id] = Vivo(false, sector = 1)
                } else { for (k in t.teclas) enviar(k, Estado.Up); t.teclas.clear(); vivo[c.id] = Vivo(false) }
            }
            "radial" -> {
                c.sectores.getOrNull(t.sector)?.let { s ->
                    Sonidos.radialElige()
                    if (s.perfil != null) { salida.nota("perfil -> ${s.perfil}"); cambiarPerfil(s.perfil) }
                    else if (s.accion == "equipar") { if (s.icono != null) salida.nota("equipar objeto ${s.icono}") }
                    else if (s.accion?.startsWith("msg:") == true) { val m = s.accion.drop(4); if (m.isNotBlank()) salida.chat(m) }
                    else enviar(s.accion, Estado.Tap)
                }
                vivo[c.id] = Vivo(false)
            }
            "camara" -> { if (EstadoJuego.enInventario) usarUnaVez(); vivo[c.id] = Vivo(false) }
            else -> vivo[c.id] = Vivo(false)
        }
    }

    /** Suelta TODO de golpe: dedos en curso (joystick, "mantener"), interruptores y correr fijado. Se usa al abrir el inventario, al cambiar de perfil o de pantalla y al perder el foco: nunca debe quedar una tecla pulsada. Una rueda abierta se cancela, no elige. */
    fun cancelarTodo(perfil: Perfil) {
        for (t in toques.values.toList()) { if (t.c.tipo == "radial") t.sector = -1; soltar(t) }
        toques.clear(); liberarTodo(perfil); vivo.clear()
    }

    /** Suelta teclas retenidas (toggles) al salir o cambiar de perfil. */
    val bloqueado = mutableSetOf<String>()   // joysticks con el correr automático fijado
    fun liberarTodo(perfil: Perfil) {
        if (EstadoJuego.modoInv == "rapido") salida.tecla("key.keyboard.left.shift", Estado.Up)
        EstadoJuego.modoInv = "tomar"   // cada inventario nuevo empieza en "tomar"
        if (bloqueado.isNotEmpty()) { enviar("correr", Estado.Up); enviar("adelante", Estado.Up); bloqueado.clear() }
        for (c in perfil.controles) if (c.id in toggles) enviar(c.accion, Estado.Up)
        toggles.clear()
    }
}
