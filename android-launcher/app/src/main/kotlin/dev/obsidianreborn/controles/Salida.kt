package dev.obsidianreborn.controles

import androidx.compose.runtime.mutableStateListOf

enum class Estado(val texto: String) { Tap("tap"), Down("down"), Up("up") }

/** Destino de los controles. Hoy: Registro. Luego: socket de control del juego (`key <nombre> tap|down|up`). */
interface SalidaControles {
    fun tecla(nombre: String, estado: Estado)
    fun mirar(dx: Float, dy: Float)
    fun nota(texto: String) {}
    /** Manda un mensaje al chat del juego SIN abrirlo; si empieza con "/" es un comando. (Luego: canal de control `chat <texto>`.) */
    fun chat(texto: String) { nota("chat: $texto") }
}

class Registro : SalidaControles {
    val lineas = mutableStateListOf<String>()
    private var n = 0
    private fun add(s: String) { lineas.add("${++n} $s"); while (lineas.size > 60) lineas.removeAt(0) }
    override fun tecla(nombre: String, estado: Estado) = add("tecla $nombre ${estado.texto}")
    override fun mirar(dx: Float, dy: Float) {
        val i = lineas.size - 1
        if (i >= 0 && lineas[i].contains(" mirar ")) lineas.removeAt(i)
        add("mirar %.1f %.1f".format(dx, dy))
    }
    override fun nota(texto: String) = add("# $texto")
    override fun chat(texto: String) = add("chat ${if (texto.startsWith("/")) "(comando) " else ""}$texto")
}
