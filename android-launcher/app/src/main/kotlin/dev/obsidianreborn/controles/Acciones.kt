package dev.obsidianreborn.controles

import org.json.JSONArray

/** Una accion = un nombre de tecla del juego (`key.keyboard.w`, `key.mouse.left`, ...). */
data class Accion(val id: String, val nombre: String, val tecla: String, val mod: String? = null, val corto: String = nombre)

object AccionRegistro {
    private val mapa = linkedMapOf<String, Accion>()

    fun registrar(a: Accion) { mapa[a.id] = a }
    /** Teclas sueltas del teclado: id "tecla:<nombre>" -> key.keyboard.<nombre>. */
    val teclas: List<Accion> by lazy {
        val l = mutableListOf<Accion>()
        for (c in 'a'..'z') l += Accion("tecla:$c", c.uppercase(), "key.keyboard.$c", null, c.uppercase())
        for (c in '0'..'9') l += Accion("tecla:$c", "$c", "key.keyboard.$c", null, "$c")
        for (i in 1..12) l += Accion("tecla:f$i", "F$i", "key.keyboard.f$i", null, "F$i")
        val otras = listOf("space" to ("Espacio" to "Esp"), "tab" to ("Tabulador" to "Tab"), "enter" to ("Intro" to "Intro"), "escape" to ("Escape" to "Esc"),
            "left.shift" to ("Mayúsculas" to "Shift"), "left.control" to ("Control" to "Ctrl"), "left.alt" to ("Alt" to "Alt"), "backspace" to ("Borrar atrás" to "Borrar"),
            "delete" to ("Suprimir" to "Supr"), "up" to ("Flecha arriba" to "↑"), "down" to ("Flecha abajo" to "↓"), "left" to ("Flecha izquierda" to "←"), "right" to ("Flecha derecha" to "→"),
            "home" to ("Inicio" to "Inicio"), "end" to ("Fin" to "Fin"), "page.up" to ("Re Pág" to "RePág"), "page.down" to ("Av Pág" to "AvPág"),
            "grave.accent" to ("Acento grave" to "`"), "caps.lock" to ("Bloq Mayús" to "Bloq"), "left.bracket" to ("Corchete [" to "["), "right.bracket" to ("Corchete ]" to "]"), "backslash" to ("Barra invertida" to "\\"), "apostrophe" to ("Apóstrofo" to "'"), "right.shift" to ("Mayúsculas der." to "Shift"), "right.alt" to ("Alt der." to "Alt"), "right.control" to ("Control der." to "Ctrl"), "comma" to ("Coma" to ","), "period" to ("Punto" to "."), "slash" to ("Barra /" to "/"), "semicolon" to ("Punto y coma" to ";"), "minus" to ("Guion" to "-"), "equal" to ("Igual" to "="))
        for ((k, v) in otras) l += Accion("tecla:$k", v.first, "key.keyboard.$k", null, v.second)
        l
    }
    fun get(id: String?): Accion? {
        if (id == null) return null
        if (id.contains("+")) {   // combinación: varias teclas a la vez; se guarda como "a+b+c"
            val ps = id.split("+").map { get(it) ?: return null }
            return Accion(id, ps.joinToString(" + ") { it.corto }, ps.joinToString("+") { it.tecla }, null, ps.joinToString("+") { it.corto })
        }
        return getUna(id)
    }
    private fun getUna(id: String): Accion? = mapa[id] ?: if (id.startsWith("tecla:")) teclas.firstOrNull { it.id == id } else null
    fun todas(): List<Accion> = mapa.values.toList()

    /** Lee `acciones_mods.json`: [{id, nombre, tecla, mod, corto?}]. */
    fun cargarMods(json: String) {
        val a = JSONArray(json)
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val nombre = o.getString("nombre")
            registrar(Accion(o.getString("id"), nombre, o.getString("tecla"), o.optString("mod", "").ifEmpty { null },
                o.optString("corto", "").ifEmpty { nombre }))
        }
    }

    init {
        fun k(id: String, n: String, t: String, c: String = n) = registrar(Accion(id, n, t, null, c))
        k("adelante", "Adelante", "key.keyboard.w", "W"); k("atras", "Atrás", "key.keyboard.s", "S")
        k("izq", "Izquierda", "key.keyboard.a", "A"); k("der", "Derecha", "key.keyboard.d", "D")
        k("saltar", "Saltar", "key.keyboard.space", "Saltar"); k("agachar", "Agacharse", "key.keyboard.left.shift", "Agachar")
        k("correr", "Correr", "key.keyboard.left.control", "Correr")
        k("atacar", "Atacar / romper", "key.mouse.left", "Atacar"); k("usar", "Usar / colocar", "key.mouse.right", "Usar"); k("clic_central", "Elegir bloque (clic de rueda)", "key.mouse.middle", "Bloque")
        k("inventario", "Inventario", "key.keyboard.e", "Inv"); k("soltar", "Soltar objeto", "key.keyboard.q", "Soltar"); k("mano2", "Cambiar de mano", "key.keyboard.f", "Cambiar"); k("usar_mano2", "Usar mano secundaria", "key.mouse.right", "Mano 2")
        for (i in 1..9) k("hotbar_$i", "Hotbar $i", "key.keyboard.$i", "$i")
        k("chat", "Chat", "key.keyboard.t", "Chat"); k("emote", "Emote", "key.keyboard.b", "Emote"); k("comando", "Comando (/)", "key.keyboard.slash", "/")
        k("f3", "Depuración F3", "key.keyboard.f3", "F3"); k("perspectiva", "Cambiar cámara (F5)", "key.keyboard.f5", "Cámara"); k("ocultar_hud", "Ocultar HUD (F1)", "key.keyboard.f1", "F1"); k("pausa", "Pausa", "key.keyboard.escape", "Pausa")
    }
}
