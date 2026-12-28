package dev.obsidianreborn.controles

import org.json.JSONArray
import org.json.JSONObject

fun nombreTipo(t: String) = when (t) {
    "boton" -> "Botón"; "item" -> "Objeto"; "hotbar" -> "Hotbar"; "deslizar" -> "Botón de gestos"
    "radial" -> "Rueda"; "modos" -> "Modos de inventario"; "joystick" -> "Joystick"; "camara" -> "Cámara"; else -> t }
fun descTipo(t: String) = when (t) {
    "boton" -> "Hace una acción al tocarlo."
    "item" -> "Una ranura de la hotbar, con tu objeto."
    "hotbar" -> "Tu hotbar del juego: muestra tus objetos."
    "deslizar" -> "Toca para una acción; desliza arriba, abajo, izq. o der. para otras."
    "radial" -> "Mantén y desliza hacia una opción; suelta para elegirla."
    "modos" -> "Elige qué hace tocar una casilla: tomar, mitad, mover rápido o tirar."
    else -> "" }
val DIR_NOMBRE = mapOf("arriba" to "↑ Arriba", "abajo" to "↓ Abajo", "izq" to "← Izquierda", "der" to "→ Derecha")

/** El marco de la mano secundaria (un objeto que usa o cambia la mano 2). */
fun esMano2(c: Control) = c.tipo == "item" && (c.accion == "usar_mano2" || c.accion == "mano2")
/** «Permitir rotación de cámara» lo tiene todo lo que se toca menos el joystick (que ya mueve) y el selector de modos del inventario. */
fun permiteGirar(tipo: String) = tipo != "joystick" && tipo != "modos" && tipo != "camara"

val TIPOS = listOf("boton", "item", "hotbar", "deslizar", "joystick", "radial", "camara", "modos")

/** Modos de toque del inventario (iguales para todos los perfiles). Los de "una vez" se usan en el SIGUIENTE toque a una casilla y luego el modo vuelve a "Tomar" solo. */
data class Modo(val id: String, val nombre: String, val nota: String, val unaVez: Boolean = false)
val MODOS_INV = listOf(
    Modo("tomar", "Tomar", "Tocar una casilla coge la pila o la suelta (clic izquierdo)."),
    Modo("mitad", "Mitad", "Coge la mitad de la pila o suelta una sola unidad (clic derecho)."),
    Modo("rapido", "Rápido", "Un toque manda la pila al otro lado al instante (Shift + clic)."),
    Modo("tirar", "Tirar 1", "Una vez: tira UN objeto de la casilla que toques (Q). En una casilla de rueda, la vacía.", true),
    Modo("tirarpila", "Tirar pila", "Una vez: tira toda la pila de la casilla que toques (Ctrl + Q).", true),
    Modo("mano2", "Mano 2", "Una vez: cambia la casilla que toques con la mano secundaria (F).", true),
    Modo("iguales", "Iguales", "Una vez: recoge todos los objetos iguales a la casilla que toques (doble clic).", true))

val MODOS = listOf("tap", "mantener", "toggle", "doble")
val DIRS = listOf("arriba", "abajo", "izq", "der")

data class Sector(val etiqueta: String = "", val accion: String? = null, val perfil: String? = null, val icono: String? = null)

data class Control(
    val id: String,
    val tipo: String,
    val etiqueta: String = "",
    val contexto: String = "juego",   // dónde se muestra: "juego", "inventario" o "ambos"
    val vertical: Boolean = false,   // solo hotbar: en columna en vez de fila
    val icono: String? = null,       // icono elegido por el jugador (nombre de assets/iconos o hud); null = texto
    val x: Float,
    val y: Float,
    val tam: Float = 0.15f,          // diametro relativo al alto de pantalla
    val ancho: Float = 0.4f,         // solo camara: relativo al ancho
    val alto: Float = 1f,            // solo camara: relativo al alto
    val opacidad: Float = 0.6f,
    val accion: String? = null,
    val modo: String = "tap",
    val usoRapido: Boolean = false,   // objeto: al tocarlo elige la ranura y usa el objeto según lo que sea (arco: tensar y disparar; comida: comer; cubo o bloque: colocar; espada: solo elegir)
    val girar: Boolean = false,       // botón: «Deslizar» = mientras se mantiene, arrastrar el dedo gira la cámara (golpear y mirar a la vez); false = «Fijo»
    val dirs: Map<String, String> = emptyMap(),
    val zonaMuerta: Float = 0.2f,
    val zonaCorrer: Float = 0.8f,   // joystick: fracción del radio a partir de la cual corre
    val alturaAuto: Float = 1.6f,    // joystick: altura de la marca de correr automático (en radios sobre el centro)
    val correrAuto: Boolean = true,  // joystick: subir hasta la marca deja fijado el correr. Siempre activo (no es una opción)
    val flotante: Boolean = false,
    val vinculada: Boolean = false,  // rueda: true = espejo de las 9 ranuras de la hotbar; false = opciones propias
    val correr: Boolean = true,
    val sectores: List<Sector> = emptyList(),
    val sensibilidad: Float = 1f,
)

/** El inventario es UNO para todos los perfiles (no cambia de jugador a jugador): se guarda aparte y se mezcla con el perfil solo al jugar y al editar. */
fun mezclar(p: Perfil, inv: Perfil) = p.copy(controles = p.controles.filter { it.tipo == "camara" } +
    p.controles.filter { it.tipo != "camara" && it.contexto != "inventario" }.map { it.copy(contexto = "juego") } +
    inv.controles.filter { it.tipo != "camara" }.map { it.copy(contexto = "inventario") })
fun soloJuego(p: Perfil) = p.copy(controles = p.controles.filter { it.contexto != "inventario" })
fun soloInventario(p: Perfil, base: Perfil) = base.copy(controles = p.controles.filter { it.contexto == "inventario" })

/** La cámara ya no es un control que se edite: todo lo que no es un botón sirve para mirar. Va siempre al fondo y sin dibujo. */
val CAMARA_TOTAL = Control("camara", "camara", x = 0.5f, y = 0.5f, ancho = 1f, alto = 1f, opacidad = 0f)

/** Hasta dónde puede subir la marca de correr sin sujetar (en radios del joystick): casi hasta el borde de arriba de la pantalla, como en PUBG Mobile. */
fun alturaMaxAuto(c: Control): Float = ((c.y - 0.04f) / (c.tam / 2f)).coerceAtLeast(1.3f)

data class Perfil(
    val version: Int = 1,
    val nombre: String,
    val estilo: String = "",
    val controles: List<Control>,
)

object Json {
    fun perfilAJson(p: Perfil): JSONObject = JSONObject().apply {
        put("version", p.version); put("nombre", p.nombre); put("estilo", p.estilo)
        // La hotbar del juego y el marco de la mano 2 se pueden borrar: se anota para que no se vuelvan a poner al leer el perfil.
        if (p.controles.none { it.tipo == "hotbar" && it.contexto == "juego" }) put("sin_hotbar", true)
        if (p.controles.none { esMano2(it) && it.contexto == "juego" }) put("sin_mano2", true)
        put("controles", JSONArray().also { a -> p.controles.filter { it.tipo != "camara" }.forEach { a.put(controlAJson(it)) } })
    }

    fun controlAJson(c: Control) = JSONObject().apply {
        put("id", c.id); put("tipo", c.tipo); put("contexto", c.contexto); put("etiqueta", c.etiqueta); c.icono?.let { put("icono", it) }
        put("x", c.x.toDouble()); put("y", c.y.toDouble()); put("tam", c.tam.toDouble())
        put("opacidad", c.opacidad.toDouble())
        if (c.girar && permiteGirar(c.tipo)) put("girar", true)
        when (c.tipo) {
            "boton", "item" -> { put("accion", c.accion ?: ""); put("modo", c.modo); if (c.usoRapido) put("usoRapido", true) }
            "deslizar" -> {
                put("accion", c.accion ?: "")
                put("dirs", JSONObject().also { o -> c.dirs.forEach { (k, v) -> o.put(k, v) } })
            }
            "joystick" -> {
                put("zonaMuerta", c.zonaMuerta.toDouble()); put("flotante", c.flotante); put("correr", c.correr); put("zonaCorrer", c.zonaCorrer.toDouble()); put("correrAuto", c.correrAuto); put("alturaAuto", c.alturaAuto.toDouble())
            }
            "radial", "hotbar" -> { if (c.tipo == "hotbar") put("vertical", c.vertical) else put("vinculada", c.vinculada); put("sectores", JSONArray().also { a ->
                c.sectores.forEach { s ->
                    a.put(JSONObject().apply {
                        put("etiqueta", s.etiqueta)
                        s.accion?.let { put("accion", it) }; s.perfil?.let { put("perfil", it) }; s.icono?.let { put("icono", it) }
                    })
                }
            }) }
            "camara" -> {
                put("ancho", c.ancho.toDouble()); put("alto", c.alto.toDouble())
                put("sensibilidad", c.sensibilidad.toDouble())
            }
        }
    }

    fun perfilDeJson(texto: String): Perfil {
        val o = JSONObject(texto)
        val arr = o.getJSONArray("controles")
        val lista = (0 until arr.length()).map { controlDeJson(arr.getJSONObject(it)) }.filter { it.tipo != "camara" }.toMutableList()
        // La hotbar del juego y el marco de la mano secundaria vienen por defecto, pero se pueden borrar (el perfil lo anota y no se vuelven a poner).
        val sinHotbar = o.optBoolean("sin_hotbar", false); val sinMano2 = o.optBoolean("sin_mano2", false)
        if (!sinHotbar && lista.none { it.tipo == "hotbar" && it.contexto == "juego" }) lista += controlPorDefecto("hotbar")
        if (!sinMano2 && lista.none { esMano2(it) && it.contexto == "juego" }) lista += Control("mano2", "item", x = 0.3045f, y = 0.955f, tam = 0.082f, opacidad = 0.95f, accion = "usar_mano2")
        return Perfil(
            version = o.optInt("version", 1), nombre = o.getString("nombre"), estilo = o.optString("estilo", ""),
            controles = listOf(CAMARA_TOTAL) + lista,
        )
    }

    private fun JSONObject.str(k: String): String? = optString(k, "").ifEmpty { null }

    fun controlDeJson(o: JSONObject): Control {
        val d = o.optJSONObject("dirs")
        val dirs = d?.keys()?.asSequence()?.associateWith { d.getString(it) } ?: emptyMap()
        val sa = o.optJSONArray("sectores")
        val sectores = if (sa == null) emptyList() else (0 until sa.length()).map {
            val s = sa.getJSONObject(it)
            Sector(s.optString("etiqueta", ""), s.str("accion"), s.str("perfil"), s.optString("icono", "").ifEmpty { null })
        }
        val tipo = o.getString("tipo")
        return Control(
            id = o.optString("id", "c" + System.nanoTime()), tipo = tipo, etiqueta = o.optString("etiqueta", ""), contexto = if (tipo == "joystick") "juego" else o.optString("contexto", "juego"),   // el joystick solo existe en el juego
             vertical = o.optBoolean("vertical", false), icono = o.optString("icono", "").ifEmpty { null },
            x = o.getDouble("x").toFloat(), y = o.getDouble("y").toFloat(),
            tam = o.optDouble("tam", 0.15).toFloat(), ancho = o.optDouble("ancho", 0.4).toFloat(),
            alto = o.optDouble("alto", 1.0).toFloat(), opacidad = o.optDouble("opacidad", 0.6).toFloat(),
            accion = o.str("accion"), modo = o.optString("modo", "tap"), girar = o.optBoolean("girar", false), usoRapido = o.optBoolean("usoRapido", false), dirs = dirs,
            zonaMuerta = o.optDouble("zonaMuerta", 0.2).toFloat(), flotante = o.optBoolean("flotante", false), vinculada = if (o.has("vinculada")) o.getBoolean("vinculada") else (tipo == "radial" && sectores.size == 9 && sectores.withIndex().all { (i, s) -> s.accion == "hotbar_${i + 1}" }),
            correr = o.optBoolean("correr", true), zonaCorrer = o.optDouble("zonaCorrer", 0.8).toFloat(), correrAuto = true, alturaAuto = o.optDouble("alturaAuto", 1.6).toFloat(), sectores = sectores,
            sensibilidad = o.optDouble("sensibilidad", 1.0).toFloat(),
        )
    }
}

/** Rueda de mensajes rápidos: 9 casillas (el chat y 8 mensajes o comandos) que se mandan sin abrir el chat. Cada una se cambia en el editor. */
fun mensajesRapidos(x: Float, y: Float, id: String) = Control(id, "radial", "Mensajes", x = x, y = y, tam = 0.13f, vinculada = false, sectores = listOf(
    Sector("Chat", "chat"), Sector("Hola", "msg:Hola"), Sector("GG", "msg:GG"), Sector("Gracias", "msg:Gracias"), Sector("Ayuda", "msg:Ayuda"),
    Sector("Lobby", "msg:/lobby"), Sector("Spawn", "msg:/spawn"), Sector("Home", "msg:/home"), Sector("Atrás", "msg:/back")))

fun controlPorDefecto(tipo: String, x: Float = 0.5f, y: Float = 0.5f, id: String = "c" + System.currentTimeMillis()) =
    when (tipo) {
        "deslizar" -> Control(id, tipo, x = x, y = y, tam = 0.16f, accion = "saltar",
            dirs = mapOf("arriba" to "hotbar_1", "abajo" to "agachar", "izq" to "hotbar_2", "der" to "hotbar_3"))
        "joystick" -> Control(id, tipo, x = x, y = y, tam = 0.34f, opacidad = 0.5f)
        "radial" -> Control(id, tipo, "Hotbar", x = x, y = y, tam = 0.13f, vinculada = true, sectores = (1..9).map { Sector("", "hotbar_$it") })
        "camara" -> Control(id, tipo, x = 0.65f, y = 0.5f, ancho = 0.7f, alto = 1f, opacidad = 0.3f)
        "modos" -> Control(id, "modos", x = 0.09f, y = 0.5f, tam = 0.12f, opacidad = 0.9f, contexto = "inventario")
        "item" -> Control(id, "item", x = x, y = y, tam = 0.12f, accion = "hotbar_1")
        "hotbar" -> Control(id, "hotbar", x = 0.5f, y = 0.955f, tam = 0.082f, opacidad = 0.95f, sectores = (1..9).map { Sector("", "hotbar_$it") })
        else -> Control(id, "boton", x = x, y = y, tam = 0.15f, accion = "saltar")
    }
