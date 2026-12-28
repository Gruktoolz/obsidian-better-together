package dev.obsidianreborn.controles

import androidx.compose.ui.unit.dp

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/** Arte propio de Obsidian (la carpeta assets/hud, el mismo que usa el HUD táctil del juego). Se pinta píxel a píxel, sin suavizar. */
object Sprites {
    private val mapa = HashMap<String, ImageBitmap?>()
    private var assets: AssetManager? = null
    fun iniciar(a: AssetManager) { assets = a }
    private val hudNombres: Set<String> by lazy { (assets?.list("hud") ?: emptyArray()).map { it.substringBeforeLast('.') }.toSet() }
    /** Ficha completa del HUD (22x22 o 18x18, ya con su marco negro y sombra): se pinta tal cual, sin placa debajo. */
    fun esFicha(n: String): Boolean {
        if (n == "perspective" || n == "chat" || n == "pause") return true
        if (n !in hudNombres) return false
        val i = get(n) ?: return false
        return i.width == i.height && i.width in 18..22
    }
    /** Cuadrado y de tamaño de icono: lo que tiene sentido ofrecer en el selector (sin fondos, bandas ni arte panorámico). */
    fun esIcono(n: String): Boolean { val i = get(n) ?: return false; return i.width in 8..64 && i.width.toFloat() / i.height in 0.8f..1.25f }
    /** Todos los iconos que el jugador puede elegir (assets/iconos y los del HUD), ordenados. */
    val catalogo: List<String> by lazy {
        val a = assets ?: return@lazy emptyList()
        (listOf("perspective", "chat", "pause") + listOf("hud", "iconos", "items").flatMap { d -> (a.list(d) ?: emptyArray()).map { it.substringBeforeLast('.') } }).distinct()
            .filter { esIcono(it) && !it.startsWith("juego_") && !it.endsWith("_pressed") && !it.startsWith("emote_wheel") && it != "frame" && it != "large_button" }.sorted()
    }
    /** Fichas completas de 18x18 recortadas de gui.png de Bedrock, con las mismas coordenadas que usa el HUD del juego. */
    private val recortes = mapOf("perspective" to (236 to 46), "chat" to (200 to 82), "pause" to (200 to 64))
    /**
     * Bedrock trae cada botón del HUD ya compuesto (marco + glifo). Aquí se DESCOMPONE: la placa vacía (marco con contorno negro y sombra,
     * idéntica en todos) es el valor que más se repite en cada píxel de las fichas 22x22; el glifo es lo que cambia sobre esa placa.
     * Así un botón nuevo usa la misma placa que los del HUD, sin marcos duplicados ni estirados.
     */
    private fun placa(pulsada: Boolean): android.graphics.Bitmap? {
        val a = assets ?: return null
        val nombres = (a.list("hud") ?: emptyArray()).map { it.substringBeforeLast('.') }.filter { it.endsWith("_pressed") == pulsada }
        val fichas = nombres.mapNotNull { n -> runCatching { a.open("hud/$n.png").use { BitmapFactory.decodeStream(it) } }.getOrNull() }.filter { it.width == 22 && it.height == 22 }
        if (fichas.size < 3) return null
        val out = android.graphics.Bitmap.createBitmap(22, 22, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 22) for (x in 0 until 22) {
            val c = fichas.map { it.getPixel(x, y) }.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
            out.setPixel(x, y, c)
        }
        // el centro puede conservar restos de un glifo que se repite (las flechas): se rellena con el color liso de la cara
        val cara = (4..17).flatMap { y -> (4..17).map { x -> fichas.map { it.getPixel(x, y) } } }.flatten().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        for (y in 5..16) for (x in 5..16) out.setPixel(x, y, cara)
        return out
    }
    /** Glifo suelto de una ficha: solo los píxeles que difieren de la placa (el resto, transparente). */
    private fun glifo(nombre: String): android.graphics.Bitmap? {
        val p = placa(nombre.endsWith("_pressed")) ?: return null
        val f = runCatching { assets!!.open("hud/$nombre.png").use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
        if (f.width != 22) return null
        val out = android.graphics.Bitmap.createBitmap(22, 22, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 22) for (x in 0 until 22) if (f.getPixel(x, y) != p.getPixel(x, y)) out.setPixel(x, y, f.getPixel(x, y))
        return out
    }

    fun get(nombre: String): ImageBitmap? = mapa.getOrPut(nombre) {
        if (nombre == "placa") return@getOrPut placa(false)?.asImageBitmap()
        if (nombre == "placa_pressed") return@getOrPut placa(true)?.asImageBitmap()
        if (nombre.startsWith("glifo:")) return@getOrPut glifo(nombre.removePrefix("glifo:"))?.asImageBitmap()
        recortes[nombre]?.let { (sx, sy) ->
            return@getOrPut runCatching {
                val gui = assets!!.open("ui/gui.png").use { BitmapFactory.decodeStream(it) }
                android.graphics.Bitmap.createBitmap(gui, sx, sy, 18, 18).asImageBitmap() }.getOrNull() }
        listOf("hud", "ui", "fondos", "iconos", "items").firstNotNullOfOrNull { dir -> listOf("png", "webp").firstNotNullOfOrNull { ext ->
            runCatching { assets!!.open("$dir/$nombre.$ext").use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull() } }
    }
    /** Acción → sprite del juego (si no hay, el botón usa la placa `frame` con texto). */
    /** Iconos sueltos (sin marco propio): se dibujan sobre la placa. */
    val iconos = emptySet<String>()
    val porAccion = mapOf(
        "saltar" to "jump", "agachar" to "sneak", "atacar" to "attack", "usar" to "interact", "correr" to "sprint",
        "adelante" to "up", "atras" to "down", "izq" to "left", "der" to "right", "chat" to "chat", "pausa" to "pause", "perspectiva" to "icon_steve", "tecla:f" to "swap", "tecla:f2" to "camera-small",

    )
}

fun DrawScope.sprite(nombre: String, centro: Offset, mitad: Float, alpha: Float = 1f, brillo: Float = 1f): Boolean {
    val img = Sprites.get(nombre) ?: return false
    // se conserva la proporción: nunca se estira un icono para llenar el cuadro
    val esc = (mitad * 2) / maxOf(img.width, img.height)
    val dw = img.width * esc; val dh = img.height * esc
    drawImage(img, IntOffset.Zero, IntSize(img.width, img.height),
        IntOffset((centro.x - dw / 2).toInt(), (centro.y - dh / 2).toInt()), IntSize(dw.toInt(), dh.toInt()),
        alpha, colorFilter = if (brillo == 1f) null else androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToScale(brillo, brillo, brillo, 1f) }),
        filterQuality = FilterQuality.None)
    return true
}

/** Panel de 9 trozos (esquinas fijas, centro estirado) con una textura pequeña, pintada sin suavizar. */
fun DrawScope.panel9(nombre: String, tl: Offset, tam: Size, borde: Int = 3, escala: Float = 6f) {
    val img = Sprites.get(nombre) ?: return
    val w = img.width; val h = img.height; val b = borde
    val xs = intArrayOf(0, b, w - b, w); val ys = intArrayOf(0, b, h - b, h)
    val e = b * escala
    val dx = floatArrayOf(0f, e, tam.width - e, tam.width); val dy = floatArrayOf(0f, e, tam.height - e, tam.height)
    for (i in 0..2) for (j in 0..2) drawImage(img, IntOffset(xs[i], ys[j]), IntSize(xs[i + 1] - xs[i], ys[j + 1] - ys[j]),
        IntOffset((tl.x + dx[i]).toInt(), (tl.y + dy[j]).toInt()), IntSize((dx[i + 1] - dx[i] + 1).toInt(), (dy[j + 1] - dy[j] + 1).toInt()),
        filterQuality = FilterQuality.None)
}

/** Un píxel del arte de Minecraft mide esto en TODA la interfaz: así los marcos de botones, paneles y cajas tienen siempre el mismo grosor (antes los botones se estiraban y el borde cambiaba con el tamaño). */
val PX_MC = 1.7.dp

/** Botón de Minecraft en nueve trozos: las esquinas y los bordes no se estiran, solo el centro. */
fun DrawScope.placaBoton(pulsado: Boolean) = panel9(if (pulsado) "large_button_pressed" else "large_button", Offset.Zero, size, 3, PX_MC.toPx())
