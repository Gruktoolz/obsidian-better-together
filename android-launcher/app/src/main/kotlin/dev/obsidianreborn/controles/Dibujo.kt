package dev.obsidianreborn.controles

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.FilterQuality
import kotlin.math.cos
import kotlin.math.sin

fun etiqueta(c: Control): String = c.etiqueta.ifEmpty { AccionRegistro.get(c.accion)?.corto ?: "" }
fun etiquetaSector(s: Sector): String =
    s.etiqueta.ifEmpty { s.perfil ?: if (s.accion == "equipar") "Objeto" else if (s.accion?.startsWith("msg:") == true) s.accion.drop(4).take(8) else AccionRegistro.get(s.accion)?.corto ?: "?" }

private fun DrawScope.texto(tm: TextMeasurer, s0: String, centro: Offset, tam0: Float = 13f, color: Color = Color.White, maxW: Float = 0f) {
    val s = Traduccion.t(s0)
    if (s.isEmpty()) return
    var tam = tam0 * Acc.escala
    if (maxW > 0f) { val w0 = tm.measure(s, TextStyle(fontFamily = FuenteObs, fontSize = (tam + 2f).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)).size.width; if (w0 > maxW) tam = (tam * maxW / w0).coerceAtLeast(7f) }
    val l = tm.measure(s, TextStyle(color = color, fontFamily = FuenteObs, fontSize = (tam + 2f).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
    val sombra = tm.measure(s, TextStyle(color = if (color.luminance() < 0.3f) Color(0x88FFFFFF) else Color(0xCC000000), fontFamily = FuenteObs, fontSize = (tam + 2f).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
    val tl = centro - Offset(l.size.width / 2f, l.size.height / 2f)
    drawText(sombra, topLeft = tl + Offset(2f, 2f))
    drawText(l, topLeft = tl)
}

/** Ficha de objeto: el marco de ranura de la barra (hotbar_0), el icono del objeto y su número; al activarse se resalta con selected_hotbar_slot. */
private fun DrawScope.ficha(ctr: Offset, r: Float, icono: String?, accion: String?, activa: Boolean, alpha: Float, tm: TextMeasurer) {
    val m = r * 0.9f
    drawRect(Color.Black.copy(alpha = 0.45f), Offset(ctr.x - m, ctr.y - m + 6f), Size(m * 2, m * 2))
    if (!sprite("hotbar_0", ctr, m, alpha)) drawRect(Color(0xFF8B8B8B), Offset(ctr.x - m, ctr.y - m), Size(m * 2, m * 2))
    // El objeto lo pone el jugador: se ve el que tenga en esa ranura del juego (espejo); aquí no se elige textura.
    val n = accion?.removePrefix("hotbar_")?.toIntOrNull()
    val obj = if (accion == "hotbar_sel") EstadoJuego.objetos.getOrNull(EstadoJuego.seleccionada) else n?.let { EstadoJuego.objetos.getOrNull(it - 1) }
    if (obj != null && Sprites.get(obj.icono) != null) {
        sprite(obj.icono, ctr, m * 0.62f)
        if (obj.cantidad > 1) texto(tm, "${obj.cantidad}", ctr + Offset(m * 0.5f, m * 0.5f), 9f, Color.White)
    } else if (accion == "equipar" && icono != null && Sprites.get(icono) != null) sprite(icono, ctr, m * 0.62f)
    else if (n != null) texto(tm, "$n", ctr, 13f, Color.White.copy(alpha = 0.55f))
    if (activa) sprite("selected_hotbar_slot", ctr, m * 1.12f)
}

/** Botón con texto: el `large_button` de Bedrock (nueve trozos), contorno negro y sombra, como en Minecraft. */
private fun DrawScope.bloqueTexto(ctr: Offset, r: Float, pulsado: Boolean, alpha: Float) {
    val m = r * 0.9f
    if (!sprite(if (pulsado) "placa_pressed" else "placa", ctr, m, alpha))
        drawRect(Color(0xFF8B8B8B), Offset(ctr.x - m, ctr.y - m), Size(m * 2, m * 2))
}
/** Placa del HUD (marco, contorno negro y sombra ya incluidos): la misma de todos los botones. Al activarse se tiñe más claro. */
private fun DrawScope.bloque(ctr: Offset, r: Float, relleno0: Color, alpha0: Float, borde0: Color = Obs.Lila) {
    val m = r * 0.9f
    val activo = relleno0 == Obs.Verde
    if (!sprite(if (activo) "placa_pressed" else "placa", ctr, m, if (Acc.altoContraste) 1f else alpha0))
        drawRect(Color(0xFF8B8B8B), Offset(ctr.x - m, ctr.y - m), Size(m * 2, m * 2))
}

fun DrawScope.dibujarControl(c: Control, v: Vivo?, tm: TextMeasurer, sel: Boolean) {
    val w = size.width; val h = size.height
    val cx = c.x * w; val cy = c.y * h; val r = c.tam * h / 2
    val a = c.opacidad
    val act = v?.activo == true
    val ctr = Offset(cx, cy)
    when (c.tipo) {
        "modos" -> {   // selector de modos del inventario: izquierda los que se quedan, derecha los de "una vez"; el activo, hundido y con borde verde
            val g = geoModos(c, w, h)
            for ((i, m) in MODOS_INV.withIndex()) {
                val rc = g[i]; val centro = rc.center; val mitad = rc.width / 2
                val on = EstadoJuego.modoInv == m.id
                bloqueTexto(centro, mitad, on, a)
                texto(tm, m.nombre, centro, 13f, if (on) Obs.Verde else Color.White, mitad * 1.4f)
                if (m.unaVez) texto(tm, "1x", Offset(rc.right - mitad * 0.28f, rc.top + mitad * 0.3f), 9f, Obs.Oro)
                if (on) drawRect(Obs.Verde, Offset(centro.x - mitad * 0.9f, centro.y - mitad * 0.9f), Size(mitad * 1.8f, mitad * 1.8f), style = Stroke(4f))
            }
            val col0 = MODOS_INV.indices.filter { !MODOS_INV[it].unaVez }.map { g[it] }; val col1 = MODOS_INV.indices.filter { MODOS_INV[it].unaVez }.map { g[it] }
            texto(tm, "Modo", Offset(col0.first().center.x, col0.first().top - 16f), 11f, Color.White.copy(alpha = 0.9f), col0.first().width * 1.3f)
            texto(tm, "Una vez", Offset(col1.first().center.x, col1.first().top - 16f), 11f, Obs.Oro, col1.first().width * 1.3f)
            if (sel) drawRect(Obs.Oro.copy(alpha = 0.8f), Offset(g.minOf { it.left } - 6f, g.minOf { it.top } - 6f), Size(g.maxOf { it.right } - g.minOf { it.left } + 12f, g.maxOf { it.bottom } - g.minOf { it.top } + 12f), style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
        }
        "hotbar" -> {   // espejo de la hotbar del juego, con su arte exacto (hud/hotbar.png y hotbar_selection.png)
            val (x0, y0, an, al, s) = geoHotbar(c, size.width, size.height)
            val k = s / 20f                              // píxeles de pantalla por píxel de textura
            val barra = Sprites.get("juego_hotbar"); val marca = Sprites.get("juego_hotbar_selection")
            if (barra != null) {
                if (!c.vertical) drawImage(barra, IntOffset.Zero, IntSize(barra.width, barra.height), IntOffset((x0 - k).toInt(), (y0 - k).toInt()),
                    IntSize((barra.width * k).toInt(), (barra.height * k).toInt()), a, filterQuality = FilterQuality.None)
                else for (i in 0 until 9) drawImage(barra, IntOffset(i * 20, 0), IntSize(22, 22), IntOffset((x0 - k).toInt(), (y0 + s * i - k).toInt()),
                    IntSize((22 * k).toInt(), (22 * k).toInt()), a, filterQuality = FilterQuality.None)
            } else drawRect(Color(0xCC000000), Offset(x0, y0), Size(an, al))
            for (i in 0 until 9) {
                val centro = if (c.vertical) Offset(x0 + s / 2, y0 + s * i + s / 2) else Offset(x0 + s * i + s / 2, y0 + s / 2)
                EstadoJuego.objetos.getOrNull(i)?.let { o ->
                    if (Sprites.get(o.icono) != null) sprite(o.icono, centro, 8f * k, a)
                    if (o.cantidad > 1) texto(tm, "${o.cantidad}", centro + Offset(s * 0.28f, s * 0.3f), 9f, Color.White)
                }
                if (i == EstadoJuego.seleccionada && marca != null) sprite("juego_hotbar_selection", centro, 12f * k, 1f)
                if (EstadoJuego.enInventario && EstadoJuego.pendiente?.let { it.tipo == "hotbar" && it.idx == i } == true)   // objeto elegido para colocarlo en una rueda
                    drawRect(Obs.Oro, centro - Offset(s * 0.46f, s * 0.46f), Size(s * 0.92f, s * 0.92f), style = Stroke(5f))
            }
            if (sel) drawRect(Obs.Oro.copy(alpha = 0.8f), Offset(x0 - 6f, y0 - 6f), Size(an + 12f, al + 12f), style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
        }
        "item" -> {
            val on = act
            ficha(ctr, r, c.icono, c.accion, on, a, tm)
            if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
        }
        "camara" -> {
            val tl = Offset(cx - c.ancho * w / 2, cy - c.alto * h / 2)
            val sz = Size(c.ancho * w, c.alto * h)
            // la zona de cámara solo se ve cuando se está tocando (en juego) o editando (elegida); si no, no estorba
            if (sel || act) {
                drawRect(Obs.Violeta.copy(alpha = 0.06f), tl, sz)
                drawRect(Obs.Lila.copy(alpha = 0.6f), tl, sz, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                texto(tm, "ZONA DE CÁMARA", Offset(cx, tl.y + 28f), 12f, Color.White.copy(alpha = 0.85f))
            }
            if (sel) drawRect(Obs.Oro, tl, sz, style = Stroke(4f))
        }
        "joystick" -> {
            val base = if (act) v!!.centro else ctr
            val auto = c.correr
            val tope = base + Offset(0f, -r * c.alturaAuto)          // donde la perilla se congela al fijar el correr automático
            val fijado = !act && v?.sector == 1
            // perilla: normal; congelada arriba si está fijado; y en el editor se muestra arriba para poder elegir la altura
            val pos = when {
                act -> v!!.pos
                fijado -> tope
                sel && auto && Acc.editando -> tope
                else -> base
            }
            if (!sprite("joystick_frame", base, r, a)) drawCircle(Obs.Panel.copy(alpha = a * 0.8f), r, base)
            if (c.correr && (act || sel || Acc.editando)) // anillo: hasta aquí se camina; al pasarlo corre
                drawCircle(Color.White.copy(alpha = 0.75f), r * c.zonaCorrer, base, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))))
            if (auto && act) drawCircle(Color.White.copy(alpha = 0.5f), r * 0.42f, tope, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))   // guía: hasta aquí se sube para fijar
            if ((pos - base).getDistance() > r * 1.02f)                    // línea del centro a la perilla cuando sale del joystick
                drawLine(Color.White.copy(alpha = 0.85f), base, pos, 5f)
            if (!sprite("joystick_knob", pos, r * 0.42f, a)) drawCircle(Obs.Lila, r * 0.42f, pos)
            if (fijado || (act && (pos - tope).getDistance() < r * 0.05f))   // bloqueado: un tono más claro, como los botones activados
                drawRect(Color.White.copy(alpha = 0.3f), pos - Offset(r * 0.38f, r * 0.38f), Size(r * 0.76f, r * 0.76f))
            if (c.flotante && !act && !fijado) texto(tm, "flotante", base + Offset(0f, r * 0.7f), 11f, Obs.Lila)
            if (sel && auto && Acc.editando) {   // la altura de "correr sin sujetar": se ve la zona, el carril, la marca y cómo moverla
                val x = base.x
                drawRect(Obs.Verde.copy(alpha = 0.16f), Offset(x - r, 0f), Size(r * 2f, tope.y.coerceAtLeast(0f)))              // zona: de la marca hacia arriba se fija el correr
                drawLine(Color.White.copy(alpha = 0.55f), Offset(x, base.y - r * 1.05f), Offset(x, base.y - r * alturaMaxAuto(c)), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))   // carril: todo el recorrido posible
                var k = 1.05f; while (k <= alturaMaxAuto(c) + 0.001f) { drawLine(Color.White.copy(alpha = 0.55f), Offset(x - 12f, base.y - r * k), Offset(x + 12f, base.y - r * k), 3f); k += 0.45f }
                drawLine(Obs.Verde, Offset(x - r, tope.y), Offset(x + r, tope.y), 5f)                                              // borde de la zona
                val g = 8f   // chevrones arriba y abajo de la perilla: se mueve en vertical
                for ((dy, s) in listOf(-r * 0.62f to 1f, r * 0.62f to -1f)) { val yy = tope.y + dy
                    drawLine(Obs.Oro, Offset(x - 2 * g, yy + s * g), Offset(x, yy), 5f); drawLine(Obs.Oro, Offset(x + 2 * g, yy + s * g), Offset(x, yy), 5f) }
                drawCircle(Obs.Oro, r * 0.5f, pos, style = Stroke(5f))
                texto(tm, "Correr sin sujetar", pos + Offset(r * 2.05f, -r * 0.2f), 13f, Obs.Oro, r * 2.2f)
                texto(tm, "Arrastra la perilla", pos + Offset(r * 2.05f, r * 0.08f), 11f, Color.White, r * 2.2f)
                texto(tm, "arriba o abajo", pos + Offset(r * 2.05f, r * 0.3f), 11f, Color.White, r * 2.2f)
            }
            if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
        }
        "radial" -> {
            if (!act) {
                if (c.icono != null && Sprites.get(c.icono) != null) {   // el icono elegido: ficha completa sola, o cualquier otro sobre la placa (igual que un botón)
                    if (Sprites.esFicha(c.icono)) sprite(c.icono, ctr, r, a)
                    else { bloque(ctr, r, Obs.PanelAlto, a, Obs.Lila); sprite(c.icono, ctr, r * 0.5f, a) }
                } else { bloqueTexto(ctr, r, false, a); texto(tm, c.etiqueta.ifEmpty { "◎" }, ctr, 13f, Color.White, r * 1.7f) }
            }
            if (act && v != null) rueda(c, v, r, tm)
            if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
        }
        else -> { // boton, deslizar
            val base = if (c.tipo == "deslizar") Color(0xFF1F4D3A) else Obs.PanelAlto
            val on = act || (c.tipo == "boton" && c.modo == "toggle" && v?.activo == true)
            val spr = Sprites.porAccion[c.accion]
            if (c.icono == null && c.accion == "inventario" && Sprites.get("hotbar_0") != null) {   // ficha del inventario del HUD: hotbar_0 + puntos suspensivos
                sprite("hotbar_0", ctr, r, a); sprite("elipses", ctr, r * 0.62f, 1f)
                if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
                return
            }
            if (c.icono == null && spr != null && spr in Sprites.iconos) {
                bloque(ctr, r, if (on) Obs.Verde else Obs.PanelAlto, a, if (on) Color.White else Obs.Lila)
                sprite(spr, ctr, r * 0.55f, 1f)
                if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
                return
            }
            if (c.icono != null && Sprites.get(c.icono) != null) {
                if (Sprites.esFicha(c.icono)) {   // ficha del HUD completa: se usa sola, con su versión presionada
                    val pr = if (on && Sprites.get(c.icono + "_pressed") != null) c.icono + "_pressed" else c.icono
                    sprite(pr, ctr, r, a, if (on && pr == c.icono) 0.7f else 1f)
                } else {
                    bloque(ctr, r, if (on) Obs.Verde else Obs.PanelAlto, a, if (on) Color.White else Obs.Lila)
                    sprite(c.icono, ctr, r * 0.5f, a)
                }
                if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
                return
            }
            val spP = if (on && Sprites.get(spr + "_pressed") != null) spr + "_pressed" else spr   // los que no traen versión "presionada" se oscurecen como en el juego
            if (c.tipo == "boton" && c.etiqueta.isEmpty() && spr != null && sprite(spP!!, ctr, r, a, if (on && spP == spr) 0.7f else 1f)) {
                if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
                return
            }
            bloqueTexto(ctr, r, on, a)
            texto(tm, etiqueta(c), ctr, 13f, if (on) Obs.Oro else Color.White, r * 1.7f)
            if (c.tipo == "deslizar") {
                val o = r * 0.78f
                for ((d, p) in listOf("arriba" to Offset(0f, -o), "abajo" to Offset(0f, o), "izq" to Offset(-o, 0f), "der" to Offset(o, 0f)))
                    if (c.dirs[d] != null) drawCircle(Color.White, 5f, ctr + p)
                if (act && v != null) {
                    drawLine(Color.White, v.centro, v.pos, 3f)
                }
            }
            if (c.tipo == "boton" && c.modo != "tap")
                Unit
            if (sel) drawCircle(Obs.Oro, r + 6f, ctr, style = Stroke(4f))
        }
    }
}

/** Rueda radial: cada opción es un marco del HUD (con su icono o número); la elegida crece y su nombre sale al centro. */
private fun DrawScope.rueda(c: Control, v: Vivo, r: Float, tm: TextMeasurer) {
    val n = c.sectores.size
    if (n == 0) return
    val o = v.centro
    val orbita = r * (if (n > 7) 2.9f else 2.5f)
    drawRect(Color.Black.copy(alpha = if (Acc.altoContraste) 0.85f else 0.55f))
    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(
        listOf(Obs.Violeta.copy(alpha = 0.35f), Color.Transparent), o, orbita * 1.9f), orbita * 1.9f, o)
    drawCircle(Color.Black.copy(alpha = 0.45f), orbita + r, o, style = Stroke(r * 0.5f))
    val paso = 360f / n
    var elegido: Offset? = null
    c.sectores.forEachIndexed { i, s ->
        val on = i == v.sector
        val ang = Math.toRadians((-90.0 + i * paso))
        val p = o + Offset(cos(ang).toFloat(), sin(ang).toFloat()) * orbita
        val mitad = r * (if (on) 1.0f else 0.78f)
        if ((s.accion?.startsWith("hotbar_") == true || s.accion == "equipar") && Sprites.get("hotbar_0") != null) {
            ficha(p, mitad, s.icono, s.accion, on, 1f, tm)
            if (on) { elegido = p; drawRect(Obs.Oro, Offset(p.x - mitad * 0.9f, p.y - mitad * 0.9f), Size(mitad * 1.8f, mitad * 1.8f), style = Stroke(5f)) }
            return@forEachIndexed
        }
        val ic = s.icono ?: Sprites.porAccion[s.accion]
        val ficha = ic != null && Sprites.esFicha(ic)
        if (ficha) { val pr = if (on && Sprites.get(ic + "_pressed") != null) ic + "_pressed" else ic; sprite(pr!!, p, mitad * 0.98f, 1f, if (on && pr == ic) 0.7f else 1f) }
        else {
            bloque(p, mitad, if (on) Obs.Verde else Obs.PanelAlto, 1f, if (on) Color.White else Obs.Lila)
            if (ic == null || !sprite(ic, p, mitad * 0.52f)) texto(tm, etiquetaSector(s), p, if (on) 17f else 14f, if (on) Color.Black else Obs.Texto, mitad * 1.6f)
        }
        if (on) { elegido = p; drawRect(Obs.Oro, Offset(p.x - mitad * 0.9f, p.y - mitad * 0.9f), Size(mitad * 1.8f, mitad * 1.8f), style = Stroke(5f)) }
    }
    drawCircle(Obs.Fondo.copy(alpha = 0.9f), r * 1.15f, o)
    drawCircle(Color.Black, r * 1.15f, o, style = Stroke(6f))
    val sel = c.sectores.getOrNull(v.sector)
    if (sel != null) texto(tm, if (sel.accion?.startsWith("msg:") == true) sel.accion.drop(4) else sel.etiqueta.ifEmpty { AccionRegistro.get(sel.accion)?.nombre ?: etiquetaSector(sel) }, o, 15f, Obs.Verde, r * 2.1f)   // en un mensaje se ve el texto que se va a mandar
    else if (v.sector == -2) texto(tm, "Cancelar", o, 14f, Color(0xFFFF7B7B), r * 2.1f)
    else texto(tm, "Desliza", o, 13f, Obs.TextoSuave, r * 2.1f)
}

/** Geometría de la rueda en el editor: posiciones de las opciones (más una casilla "+" si caben más) y tamaño de cada ficha. */
fun geoRueda(c: Control, w: Float, h: Float): Triple<List<Offset>, Float, Offset> {
    val r = c.tam * h / 2
    val o = Offset(c.x * w, c.y * h)
    val n = c.sectores.size
    val total = if (n < 9) n + 1 else n
    val orbita = r * (if (total > 7) 2.9f else 2.5f)
    val pos = (0 until total).map { i ->
        val ang = Math.toRadians(-90.0 + i * 360.0 / total)
        o + Offset(cos(ang).toFloat(), sin(ang).toFloat()) * orbita
    }
    return Triple(pos, r * 0.8f, o)
}

/** Índice de la opción tocada (o n si es la casilla "+"), o null. */
fun hitRueda(c: Control, p: Offset, w: Float, h: Float): Int? {
    val (pos, mitad, _) = geoRueda(c, w, h)
    return pos.indices.firstOrNull { (p - pos[it]).getDistance() <= mitad * 1.05f }
}

/** Vista previa de la rueda elegida, siempre visible en el editor: opciones numeradas, la elegida resaltada y una casilla "+" para añadir. */
fun DrawScope.ruedaEdicion(c: Control, elegida: Int?, tm: TextMeasurer) {
    val (pos, mitad, o) = geoRueda(c, size.width, size.height)
    drawRect(Color.Black.copy(alpha = 0.35f))
    drawCircle(Color.Black.copy(alpha = 0.4f), (pos.first() - o).getDistance() + mitad * 1.25f, o, style = Stroke(mitad * 0.6f))
    c.sectores.forEachIndexed { i, s ->
        val p = pos[i]
        val on = i == elegida
        if ((s.accion?.startsWith("hotbar_") == true || s.accion == "equipar") && Sprites.get("hotbar_0") != null) ficha(p, mitad, s.icono, s.accion, false, 1f, tm)
        else {
            val nombre = s.icono ?: Sprites.porAccion[s.accion]
            if (nombre != null && Sprites.get(nombre) != null) {
                if (Sprites.esFicha(nombre)) sprite(nombre, p, mitad * 0.98f) else { bloque(p, mitad, Obs.PanelAlto, 1f); sprite(nombre, p, mitad * 0.52f) }
            } else { bloqueTexto(p, mitad, false, 1f); texto(tm, etiquetaSector(s), p, 13f, Color.White, mitad * 1.7f) }
        }
        // numerito de la opción
        drawCircle(Color.Black, mitad * 0.3f, p + Offset(-mitad * 0.75f, -mitad * 0.75f))
        texto(tm, "${i + 1}", p + Offset(-mitad * 0.75f, -mitad * 0.75f), 10f, Color.White)
        if (on) drawRect(Obs.Oro, Offset(p.x - mitad * 0.95f, p.y - mitad * 0.95f), Size(mitad * 1.9f, mitad * 1.9f), style = Stroke(6f))
    }
    if (c.sectores.size < 9) {   // casilla "+" para añadir
        val p = pos.last()
        drawRect(Obs.Verde.copy(alpha = 0.25f), Offset(p.x - mitad * 0.9f, p.y - mitad * 0.9f), Size(mitad * 1.8f, mitad * 1.8f))
        drawRect(Obs.Verde, Offset(p.x - mitad * 0.9f, p.y - mitad * 0.9f), Size(mitad * 1.8f, mitad * 1.8f), style = Stroke(4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
        texto(tm, "+", p, 26f, Obs.Verde)
    }
}

/** Las ruedas con objetos, desplegadas en el inventario como ampliación del inventario rápido: cabecera con su nombre y sus casillas. */
fun DrawScope.dibujarDock(p: Perfil, tm: TextMeasurer) {
    val dest = EstadoJuego.destino; val pen = EstadoJuego.pendiente
    for (cd in geoDock(p, size.width, size.height)) {
        val r = p.controles.firstOrNull { it.id == cd.radial } ?: continue
        val rc = cd.rect; val ctr = rc.center; val mitad = rc.width / 2
        if (cd.idx == -1) {
            drawRect(Color.Black.copy(alpha = 0.55f), rc.topLeft, rc.size)
            if (dest == r.id) drawRect(Obs.Verde, rc.topLeft, rc.size, style = Stroke(5f))
            texto(tm, r.etiqueta.ifEmpty { "Rueda" }, ctr, 12f, if (dest == r.id) Obs.Verde else Color.White, rc.width * 0.9f)
        } else if (cd.idx >= r.sectores.size) {
            bloqueTexto(ctr, mitad, false, 0.85f); texto(tm, "+", ctr, 18f, Obs.Verde)
        } else {
            val s = r.sectores[cd.idx]
            val on = pen?.tipo == "radial" && pen.radial == r.id && pen.idx == cd.idx
            if (s.accion == "equipar" || s.accion?.startsWith("hotbar_") == true) {
                ficha(ctr, mitad, s.icono, s.accion, false, 1f, tm)
                if (s.accion == "equipar" && s.icono == null) texto(tm, "+", ctr, 16f, Color.White.copy(alpha = 0.4f))
            } else { bloqueTexto(ctr, mitad, false, 1f); texto(tm, etiquetaSector(s), ctr, 10f, Color.White, rc.width * 0.8f) }
            if (on) drawRect(Obs.Oro, Offset(ctr.x - mitad * 0.95f, ctr.y - mitad * 0.95f), Size(mitad * 1.9f, mitad * 1.9f), style = Stroke(5f))
        }
    }
    val nombre = dest?.let { id -> p.controles.firstOrNull { it.id == id }?.etiqueta?.ifEmpty { "la rueda" } }
    val msg = when { pen != null -> "Toca una casilla de una rueda para colocarlo"; nombre != null -> "Guardando en \"$nombre\": toca un objeto de tu barra"; else -> null }
    if (msg != null) texto(tm, msg, Offset(size.width * 0.5f, size.height * 0.2f), 13f, Obs.Oro, size.width * 0.5f)
}
